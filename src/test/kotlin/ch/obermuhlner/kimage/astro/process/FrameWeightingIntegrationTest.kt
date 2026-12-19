package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.coverageMask
import ch.obermuhlner.kimage.astro.quality.FrameWeighting
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.math.abs

class FrameWeightingIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun config(algorithm: StackAlgorithm, weighting: FrameWeighting) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false), autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = algorithm, weighting = weighting, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
    )

    private fun createFrames() {
        width = 120
        height = 120
        satelliteTrailProbability = 0.0
        initTestRun()
        createRandomAstroImages(testDir, "light", 4, starWidthForFrame = { index -> if (index == 3) 2.0 else 0.5 })
    }

    private fun run(config: ProcessConfig) {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()
    }

    @Test
    fun `weighting is disabled by default`() {
        assertEquals(FrameWeighting.None, StackConfig().weighting)
    }

    @Test
    fun `stack weights the frames by their FWHM`() {
        createFrames()
        run(config(StackAlgorithm.Average, FrameWeighting.Fwhm))

        val qualityLines = testDir.resolve("astro-process/aligned/frame-quality.tsv").readLines().map { it.split("\t") }
        val fwhmColumn = qualityLines.first().indexOf("fwhm")
        val fwhm = qualityLines.drop(1).associate { it[0] to it[fwhmColumn].toDouble() }
        assertTrue(fwhm.getValue("light3") > fwhm.getValue("light1") * 1.5, "fwhm: $fwhm")

        val frames = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!.sorted().map { file ->
            val image = ImageReader.read(file)
            val values = file.resolveSibling("${file.nameWithoutExtension}.transform").readLines().filter { it.isNotBlank() }
                .map { line -> line.trim().split(" ").map { it.toDouble() } }
            val coverage = coverageMask(image.width, image.height, DoubleMatrix(3, 3) { row, col -> values[row][col] })
            val fileFwhm = fwhm.getValue(file.nameWithoutExtension)
            Triple(image, coverage, 1.0 / (fileFwhm * fileFwhm))
        }
        val stacked = ImageReader.read(
            testDir.resolve("astro-process/stacked").listFiles { f -> f.extension == "tif" && f.name.contains("_stacked_") }!!.single()
        )

        var maxDifference = 0.0
        for (y in 0 until stacked.height) {
            for (x in 0 until stacked.width) {
                val covering = frames.filter { (_, coverage, _) -> coverage[y, x] == 1.0 }
                if (covering.isEmpty()) continue
                for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
                    val expected = covering.sumOf { (image, _, w) -> image[x, y, channel] * w } / covering.sumOf { it.third }
                    maxDifference = maxOf(maxDifference, abs(expected - stacked[x, y, channel]))
                }
            }
        }
        assertEquals(0.0, maxDifference, 1e-3)
    }

    @Test
    fun `weighting with a median algorithm fails before processing`() {
        createFrames()
        assertThrows<IllegalArgumentException> { run(config(StackAlgorithm.Median, FrameWeighting.Fwhm)) }
        assertFalse(testDir.resolve("astro-process/calibrated").exists())
    }
}
