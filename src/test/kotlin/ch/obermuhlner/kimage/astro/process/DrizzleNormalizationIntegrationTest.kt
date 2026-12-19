package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.DrizzleConfig
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.image.stack.drizzle
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.abs

/**
 * Drizzle must combine the background normalized frames, like all other stacking algorithms.
 */
class DrizzleNormalizationIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun loadTransform(file: File): Matrix {
        val values = file.readLines().filter { it.isNotBlank() }.map { line -> line.trim().split(" ").map { it.toDouble() } }
        return DoubleMatrix(values.size, values[0].size) { row, col -> values[row][col] }
    }

    @Test
    fun `drizzle stacks the normalized frames`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 4, addBiasNoise = false)
        // every frame gets a different sky brightness
        for (index in 1..4) {
            val file = testDir.resolve("light$index.png")
            val image = ImageReader.read(file) as MatrixImage
            image.channels.forEach { channel -> image[channel].applyEach { v -> (v + 0.05 * index).coerceAtMost(1.0) } }
            ImageWriter.write(image, file)
        }

        val drizzleConfig = DrizzleConfig(scale = 1.0, pixfrac = 1.0)
        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            align = AlignConfig(reject = FrameRejectConfig(enabled = false), autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Drizzle, drizzle = drizzleConfig, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val alignedFiles = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!.sorted()
        val expected = drizzle(alignedFiles.map { alignedFile ->
            val normalized = ImageReader.read(testDir.resolve("astro-process/normalized/${alignedFile.name}"))
            normalized to loadTransform(alignedFile.resolveSibling("${alignedFile.nameWithoutExtension}.transform"))
        }, drizzleConfig)
        val stacked = ImageReader.read(
            testDir.resolve("astro-process/stacked").listFiles { f -> f.extension == "tif" && f.name.contains("_stacked_") }!!.single()
        )

        var maxDifference = 0.0
        for (y in 0 until stacked.height) {
            for (x in 0 until stacked.width) {
                for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
                    maxDifference = maxOf(maxDifference, abs(expected[x, y, channel] - stacked[x, y, channel]))
                }
            }
        }
        assertEquals(0.0, maxDifference, 1e-3)
    }
}
