package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.PixelTransform
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.stack.DrizzleConfig
import ch.obermuhlner.kimage.core.image.stack.DrizzleCropConfig
import ch.obermuhlner.kimage.core.image.stack.drizzle
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.scaling.Scaling
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.exp

/**
 * The pixel transforms used to keep the plate solve (WCS) valid must describe
 * exactly how the geometric enhance steps and drizzle move image content.
 */
class EnhanceStepPixelTransformTest {

    @TempDir
    lateinit var tempDir: File

    private val width = 40
    private val height = 30
    private val starX = 12.0
    private val starY = 7.0

    private fun starImage(w: Int = width, h: Int = height, sx: Double = starX, sy: Double = starY): Image =
        MatrixImage(w, h, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols ->
            FloatMatrix(rows, cols) { row, col ->
                exp(-((col - sx) * (col - sx) + (row - sy) * (row - sy)) / (2 * 1.5 * 1.5)).toFloat()
            }
        }

    /** Intensity weighted centroid of the pixels above half maximum. */
    private fun centroid(image: Image): Pair<Double, Double> {
        var max = 0.0
        for (y in 0 until image.height) for (x in 0 until image.width) max = maxOf(max, image[x, y, Channel.Green])
        var sum = 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val v = image[x, y, Channel.Green]
                if (v > max * 0.5) {
                    sum += v
                    sumX += v * x
                    sumY += v * y
                }
            }
        }
        return Pair(sumX / sum, sumY / sum)
    }

    private fun runStep(step: EnhanceStepConfig, input: Image = starImage()): Image {
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = tempDir
        val enhanceConfig = EnhanceConfig(
            steps = mutableListOf(step),
            histogram = HistogramConfig(enabled = false),
            enhancedOutputDirectory = "enhanced",
        )
        return process.processEnhance(input, true, FormatConfig(outputImageExtension = "tif"), enhanceConfig)
    }

    private fun assertStarMovedLikeTransform(step: EnhanceStepConfig, tolerance: Double) {
        val input = starImage()
        val output = runStep(step, input)
        val transform = enhanceStepPixelTransform(step, input.width, input.height, output.width, output.height)
        assertNotNull(transform, "geometric step must have a pixel transform")
        val (expectedX, expectedY) = transform!!.apply(starX, starY)
        val (actualX, actualY) = centroid(output)
        assertEquals(expectedX, actualX, tolerance, "x")
        assertEquals(expectedY, actualY, tolerance, "y")
    }

    @Test
    fun `crop`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(crop = RectangleConfig(x = 5, y = 3, width = 20, height = 15)), 1e-6)
    }

    @Test
    fun `crop with negative size`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(crop = RectangleConfig(x = 4, y = 2, width = -3, height = -5)), 1e-6)
    }

    @Test
    fun `rotate 90`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(rotate = RotateConfig(angle = 90.0)), 1e-6)
    }

    @Test
    fun `rotate -90`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(rotate = RotateConfig(angle = -90.0)), 1e-6)
    }

    @Test
    fun `rotate 180`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(rotate = RotateConfig(angle = 180.0)), 1e-6)
    }

    @Test
    fun `rotate arbitrary angle`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(rotate = RotateConfig(angle = 30.0)), 0.1)
    }

    @Test
    fun `scale up`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(scale = ScaleConfig(factor = 2.0, scaling = Scaling.Bilinear)), 0.6)
    }

    @Test
    fun `scale down`() {
        assertStarMovedLikeTransform(EnhanceStepConfig(scale = ScaleConfig(factor = 0.5, scaling = Scaling.Bilinear)), 0.6)
    }

    @Test
    fun `non geometric step keeps pixel positions`() {
        val step = EnhanceStepConfig(sigmoid = SigmoidConfig())
        assertEquals(PixelTransform.IDENTITY, enhanceStepPixelTransform(step, width, height, width, height))
    }

    @Test
    fun `non geometric step that changes the size has no known transform`() {
        val step = EnhanceStepConfig(sigmoid = SigmoidConfig())
        assertNull(enhanceStepPixelTransform(step, width, height, width / 2, height / 2))
    }

    private fun assertDrizzleMovedLikeTransform(config: DrizzleConfig) {
        val input = starImage()
        val identity = DoubleMatrix.identity(3)
        val output = drizzle(listOf(input to identity), config)
        val (expectedX, expectedY) = drizzlePixelTransform(config).apply(starX, starY)
        val (actualX, actualY) = centroid(output)
        assertEquals(expectedX, actualX, 0.6, "x")
        assertEquals(expectedY, actualY, 0.6, "y")
    }

    @Test
    fun `drizzle scale`() {
        assertDrizzleMovedLikeTransform(DrizzleConfig(scale = 2.0, pixfrac = 1.0))
        assertDrizzleMovedLikeTransform(DrizzleConfig(scale = 3.0, pixfrac = 1.0))
    }

    @Test
    fun `drizzle scale with crop`() {
        assertDrizzleMovedLikeTransform(DrizzleConfig(scale = 2.0, pixfrac = 1.0, crop = DrizzleCropConfig(enabled = true, x = 4, y = 2, width = 25, height = 20)))
    }
}
