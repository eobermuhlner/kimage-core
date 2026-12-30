package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * Frames with much worse star quality than the rest of the session are not aligned and stacked.
 */
class FrameRejectionIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun initRealisticTestRun() {
        width = 120
        height = 120
        satelliteTrailProbability = 0.0
        initTestRun()
    }

    /** 6 frames, frame [blurredFrame] is badly out of focus. */
    private fun createFramesWithBlurredFrame(blurredFrame: Int = 4) {
        createRandomAstroImages(testDir, "light", 6, starWidthForFrame = { index -> if (index == blurredFrame) 2.5 else 0.5 })
    }

    private fun config(
        reject: FrameRejectConfig = FrameRejectConfig(),
        reference: AlignReference = AlignReference.First,
        referenceFile: String? = null,
    ) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(reference = reference, referenceFile = referenceFile, reject = reject, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "test_{stackedCount}", outputImageExtensions = mutableListOf("tif")),
    )

    private fun run(config: ProcessConfig) {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()
    }

    private fun alignedFrames(): List<String> =
        testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!.map { it.nameWithoutExtension }.sorted()

    private fun outputFiles(): List<String> =
        testDir.resolve("astro-process/output").listFiles()!!.map { it.name }.sorted()

    private fun isIdentityTransform(frameName: String): Boolean {
        val values = testDir.resolve("astro-process/aligned/$frameName.transform").readLines().filter { it.isNotBlank() }
            .map { line -> line.trim().split(" ").map { it.toDouble() } }
        return (0..2).all { row -> (0..2).all { col -> abs(values[row][col] - (if (row == col) 1.0 else 0.0)) < 1e-9 } }
    }

    @Test
    fun `rejection is enabled by default`() {
        val defaults = FrameRejectConfig()
        assertTrue(defaults.enabled)
        assertEquals(1.8, defaults.maxFwhmRatio)
        assertEquals(0.5, defaults.minSnrRatio)
        assertEquals(0.8, defaults.minRoundnessRatio)
        assertEquals(0.5, defaults.minStarCountRatio)
        assertEquals(defaults, AlignConfig().reject)
    }

    @Test
    fun `blurred frame is not aligned and not stacked`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame()

        run(config())

        assertEquals(listOf("light1", "light2", "light3", "light5", "light6"), alignedFrames())
        assertEquals(listOf("test_5.tif"), outputFiles())
    }

    @Test
    fun `all frames are stacked when rejection is disabled`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame()

        run(config(reject = FrameRejectConfig(enabled = false)))

        assertEquals(listOf("light1", "light2", "light3", "light4", "light5", "light6"), alignedFrames())
        assertEquals(listOf("test_6.tif"), outputFiles())
    }

    @Test
    fun `first accepted frame is the reference if the first frame is rejected`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame(blurredFrame = 1)

        run(config())

        assertFalse(alignedFrames().contains("light1"))
        assertTrue(isIdentityTransform("light2"))
    }

    @Test
    fun `reference file is never rejected`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame()

        run(config(referenceFile = "light4"))

        assertEquals(listOf("light1", "light2", "light3", "light4", "light5", "light6"), alignedFrames())
        assertTrue(isIdentityTransform("light4"))
    }

    @Test
    fun `changing the rejection restacks`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame()

        run(config(reject = FrameRejectConfig(enabled = false)))
        assertEquals(listOf("test_6.tif"), outputFiles())

        testDir.resolve("astro-process/output").deleteRecursively()
        run(config())
        assertEquals(listOf("test_5.tif"), outputFiles())
        val stackedFiles = testDir.resolve("astro-process/stacked").listFiles { f -> f.extension == "tif" && f.name.contains("_stacked_") }!!.map { it.name }
        assertTrue(stackedFiles.contains("light1_stacked_5.tif"), "stacked files: $stackedFiles")
    }

    @Test
    fun `frame quality is cached`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame()

        run(config())

        val cacheFile = testDir.resolve("astro-process/aligned/frame-quality.tsv")
        assertTrue(cacheFile.exists(), "$cacheFile should exist")
        val cachedFrames = cacheFile.readLines().drop(1).map { it.split("\t")[0] }.sorted()
        assertEquals(listOf("light1", "light2", "light3", "light4", "light5", "light6"), cachedFrames)
    }

    @Test
    fun `cached frame quality is reused`() {
        initRealisticTestRun()
        createFramesWithBlurredFrame()
        run(config())
        assertTrue(alignedFrames().contains("light2"))

        // pretend light2 was measured with very soft stars: the cached values must be used instead of analyzing again
        val cacheFile = testDir.resolve("astro-process/aligned/frame-quality.tsv")
        val header = cacheFile.readLines().first().split("\t")
        val fwhmColumn = header.indexOf("fwhm")
        cacheFile.writeText(cacheFile.readLines().joinToString("\n") { line ->
            val columns = line.split("\t").toMutableList()
            if (columns[0] == "light2") columns[fwhmColumn] = "99.0"
            columns.joinToString("\t")
        } + "\n")

        run(config())

        assertFalse(alignedFrames().contains("light2"), "aligned frames: ${alignedFrames()}")
    }

    /** [image] averaged over [columns] x [rows] pixels: trailed or soft stars. */
    private fun smeared(image: Image, columns: Int, rows: Int): Image =
        MatrixImage(image.width, image.height, image.channels) { channel, height, width ->
            FloatMatrix(height, width) { row, col ->
                var sum = 0.0
                for (dy in 0 until rows) {
                    for (dx in 0 until columns) {
                        sum += image[channel][(row + dy - rows / 2).coerceIn(0, height - 1), (col + dx - columns / 2).coerceIn(0, width - 1)]
                    }
                }
                (sum / (rows * columns)).toFloat()
            }
        }

    @Test
    fun `a moonlit session is kept but trailed and soft frames of every session are rejected`() {
        initRealisticTestRun()
        val stars = syntheticStars(50, 320, 0.8, 0.7)
        for ((session, sky, noise) in listOf(Triple("clear", 0.05, 0.001), Triple("moon", 0.2, 0.004))) {
            for (index in 1..5) {
                val moved = stars.map { SyntheticStar(it.x + index, it.y - index, it.peak, it.redToGreen, it.blueToGreen) }
                val image = syntheticStarField(moved, sky = listOf(sky, sky, sky), saturatedStar = false, noise = noise)
                val frame = when (index) {
                    4 -> smeared(image, columns = 7, rows = 1)
                    5 -> smeared(image, columns = 9, rows = 9)
                    else -> image
                }
                val file = testDir.resolve("$session/light$index.tif")
                file.parentFile.mkdirs()
                ImageWriter.write(frame, file)
            }
        }
        val config = config().apply {
            format.inputImageExtension = "tif"
            sessions = mutableListOf(SessionConfig("clear", "clear"), SessionConfig("moon", "moon"))
        }

        run(config)

        assertEquals(listOf("clear_light1", "clear_light2", "clear_light3", "moon_light1", "moon_light2", "moon_light3"), alignedFrames())
        val report = testDir.resolve("astro-process/aligned/alignment-report.tsv").readLines()
        for (session in listOf("clear", "moon")) {
            for ((name, measure) in listOf("${session}_light4" to "roundness", "${session}_light5" to "FWHM")) {
                val row = report.single { it.startsWith("$name\t") }
                assertTrue(row.contains("rejected") && row.contains("frame quality: $measure") && row.contains("of all frames"), row)
            }
        }

        // the stars command rates the frames in the same way
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        val rejected = process.imageAnalysis().rejected.keys.map { "${it.parentFile.name}/${it.name}" }.sorted()
        assertEquals(listOf("clear/light4.tif", "clear/light5.tif", "moon/light4.tif", "moon/light5.tif"), rejected)
    }
}
