package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.scaling.Scaling
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * The crop step must produce an image that later steps can use like any other image,
 * e.g. scaling and blurring read neighbour pixels beyond the border (which are clamped for normal images).
 */
class CropStepTest {

    @TempDir
    lateinit var tempDir: File

    private fun testImage(): Image =
        MatrixImage(50, 40, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> (row * cols + col).toFloat() / (rows * cols) }
        }

    private fun runSteps(vararg steps: EnhanceStepConfig): Image {
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = tempDir
        val enhanceConfig = EnhanceConfig(
            steps = steps.toMutableList(),
            histogram = HistogramConfig(enabled = false),
            enhancedOutputDirectory = "enhanced",
        )
        return process.processEnhance(testImage(), true, FormatConfig(outputImageExtension = "tif"), enhanceConfig)
    }

    private val crop = EnhanceStepConfig(crop = RectangleConfig(x = 5, y = 3, width = 30, height = 20))

    @ParameterizedTest
    @EnumSource(Scaling::class)
    fun `crop followed by scale`(scaling: Scaling) {
        val result = runSteps(crop, EnhanceStepConfig(scale = ScaleConfig(factor = 2.0, scaling = scaling)))
        assertEquals(60, result.width)
        assertEquals(40, result.height)
    }

    @Test
    fun `crop followed by blur`() {
        val result = runSteps(crop, EnhanceStepConfig(blur = BlurConfig()))
        assertEquals(30, result.width)
        assertEquals(20, result.height)
    }

    @Test
    fun `cropped pixels are taken from the crop region`() {
        val input = testImage()
        val result = runSteps(crop)
        for (y in 0 until 20) {
            for (x in 0 until 30) {
                assertEquals(input[x + 5, y + 3, Channel.Green], result[x, y, Channel.Green], 1e-6)
            }
        }
    }
}
