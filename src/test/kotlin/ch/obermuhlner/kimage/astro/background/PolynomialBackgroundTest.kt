package ch.obermuhlner.kimage.astro.background

import ch.obermuhlner.kimage.astro.process.BackgroundMethod
import ch.obermuhlner.kimage.astro.process.EnhanceStepConfig
import ch.obermuhlner.kimage.astro.process.RemoveBackgroundConfig
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.yaml.snakeyaml.Yaml
import java.util.Random
import kotlin.math.exp
import kotlin.math.hypot

class PolynomialBackgroundTest {

    private val width = 200
    private val height = 150

    /** Curved light pollution gradient, different in every channel. */
    private fun sky(channel: Channel, x: Int, y: Int): Double {
        val u = x.toDouble() / width
        val v = y.toDouble() / height
        val strength = when (channel) { Channel.Red -> 1.0; Channel.Green -> 0.7; else -> 0.4 }
        return 0.05 + strength * (0.2 * u + 0.1 * v * v - 0.08 * u * v)
    }

    private fun image(noise: Double = 0.001, signal: (x: Int, y: Int) -> Double): Image {
        val random = Random(5)
        return MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue)) { channel, rows, cols ->
            FloatMatrix(rows, cols) { y, x -> (sky(channel, x, y) + signal(x, y) + noise * random.nextGaussian()).toFloat() }
        }
    }

    /** The fitted background is the difference between input and result: it must be the sky without its noise. */
    private fun assertBackground(offset: Double, input: Image, result: Image, include: (x: Int, y: Int) -> Boolean) {
        for (channel in result.channels) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    if (include(x, y)) {
                        val fitted = input[x, y, channel] - result[x, y, channel] + offset
                        assertEquals(sky(channel, x, y), fitted, 0.001, "$channel at ($x, $y)")
                    }
                }
            }
        }
    }

    @Test
    fun `curved gradient is removed despite stars`() {
        val random = Random(7)
        val stars = List(60) { PointXY(random.nextInt(width), random.nextInt(height)) }
        fun star(x: Int, y: Int) = stars.sumOf { 0.6 * exp(-((x - it.x) * (x - it.x) + (y - it.y) * (y - it.y)) / 4.0) }

        val input = image(signal = ::star)
        val result = input.removePolynomialBackground(degree = 2, sampleGrid = 10, sampleRadius = 5, offset = 0.1)

        assertBackground(0.1, input, result) { x, y -> star(x, y) < 1e-4 }
    }

    @Test
    fun `large object is not part of the background`() {
        fun nebula(x: Int, y: Int) = if (hypot(x - 100.0, y - 75.0) < 35) 0.2 else 0.0

        val input = image(signal = ::nebula)
        val result = input.removePolynomialBackground(degree = 2, sampleGrid = 12, sampleRadius = 4, offset = 0.1)

        assertBackground(0.1, input, result) { x, y -> nebula(x, y) == 0.0 }
        assertEquals(0.3, result[100, 75, Channel.Red], 0.006)
    }

    @Test
    fun `custom sample points are used instead of the grid`() {
        val points = listOf(10, 100, 190).flatMap { x -> listOf(10, 75, 140).map { y -> PointXY(x, y) } }

        val input = image { _, _ -> 0.0 }
        val result = input.removePolynomialBackground(degree = 2, samplePoints = points, sampleRadius = 3, offset = 0.1)

        assertBackground(0.1, input, result) { _, _ -> true }
    }

    @Test
    fun `the input image is not modified`() {
        val input = image { _, _ -> 0.0 }
        val before = input[50, 50, Channel.Red]
        input.removePolynomialBackground()
        assertEquals(before, input[50, 50, Channel.Red])
    }

    @Test
    fun `too few samples or an invalid degree are rejected`() {
        val input = image { _, _ -> 0.0 }
        assertThrows<IllegalArgumentException> { input.removePolynomialBackground(degree = 3, sampleGrid = 3) }
        assertThrows<IllegalArgumentException> { input.removePolynomialBackground(degree = 0) }
    }

    @Test
    fun `interpolation stays the default method`() {
        assertEquals(BackgroundMethod.Interpolate, RemoveBackgroundConfig().method)
        val step = Yaml().loadAs("removeBackground: { method: Polynomial, degree: 3 }", EnhanceStepConfig::class.java)
        assertEquals(BackgroundMethod.Polynomial, step.removeBackground!!.method)
        assertEquals(3, step.removeBackground!!.degree)
    }
}
