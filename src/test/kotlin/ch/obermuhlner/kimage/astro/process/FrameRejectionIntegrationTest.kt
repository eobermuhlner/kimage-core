package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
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
}
