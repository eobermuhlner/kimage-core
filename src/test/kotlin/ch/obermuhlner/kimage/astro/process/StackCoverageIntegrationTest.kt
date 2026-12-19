package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.coverageMask
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.abs

/**
 * Pixels outside an aligned frame have no data and must not be stacked as black.
 */
class StackCoverageIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun loadTransform(file: File): Matrix {
        val values = file.readLines().filter { it.isNotBlank() }.map { line -> line.trim().split(" ").map { it.toDouble() } }
        return DoubleMatrix(values.size, values[0].size) { row, col -> values[row][col] }
    }

    @Test
    fun `average stack only uses frames that cover each pixel`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 6, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "tif",
                debayer = DebayerConfig(enabled = false),
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val alignedFiles = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!.sorted()
        val frames = alignedFiles.map { file ->
            val image = ImageReader.read(file)
            val transform = loadTransform(file.resolveSibling("${file.nameWithoutExtension}.transform"))
            image to coverageMask(image.width, image.height, transform)
        }
        val stacked = ImageReader.read(
            testDir.resolve("astro-process/stacked").listFiles { f -> f.extension == "tif" && f.name.contains("_stacked_") }!!.single()
        )

        var partiallyCoveredPixels = 0
        var mismatches = 0
        var firstMismatch = ""
        for (y in 0 until stacked.height) {
            for (x in 0 until stacked.width) {
                val covering = frames.filter { (_, coverage) -> coverage[y, x] == 1.0 }
                if (covering.size in 1 until frames.size) partiallyCoveredPixels++
                for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
                    val expected = if (covering.isEmpty()) 0.0 else covering.map { (image, _) -> image[x, y, channel] }.average()
                    val actual = stacked[x, y, channel]
                    if (abs(expected - actual) > 1e-3) {
                        if (mismatches == 0) firstMismatch = "$channel at ($x, $y): expected $expected but was $actual (${covering.size}/${frames.size} frames cover it)"
                        mismatches++
                    }
                }
            }
        }

        assertTrue(partiallyCoveredPixels > 0, "test frames must be shifted so that some pixels are not covered by all frames")
        assertEquals(0, mismatches, "first mismatch: $firstMismatch")
    }
}
