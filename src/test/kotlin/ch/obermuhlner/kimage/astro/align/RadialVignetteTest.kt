package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Random

class RadialVignetteTest {

    private val vignette = RadialVignette(centerX = 0.53, centerY = 0.65, quadratic = -0.12, quartic = -0.03)
    private val width = 240
    private val height = 160

    private fun image(vararg channels: Channel = arrayOf(Channel.Gray), value: (channel: Int, x: Int, y: Int) -> Double): Image =
        MatrixImage(width, height, *channels).also { image ->
            channels.forEachIndexed { index, channel -> image[channel].applyEach { row, col, _ -> value(index, col, row) } }
        }

    private fun assertSameCurve(expected: RadialVignette, actual: RadialVignette, tolerance: Double) {
        for ((x, y) in listOf(0 to 0, width - 1 to 0, 0 to height - 1, width - 1 to height - 1, width / 2 to height / 2)) {
            val scale = actual.factor(width / 2, height / 2, width, height) / expected.factor(width / 2, height / 2, width, height)
            assertEquals(expected.factor(x, y, width, height), actual.factor(x, y, width, height) / scale, tolerance, "at $x,$y: $actual")
        }
    }

    @Test
    fun `factor is 1 at the center and uses half the diagonal as radius 1`() {
        val centered = RadialVignette(0.5, 0.5, -0.1, -0.05)

        assertEquals(1.0, centered.factor(100, 100, 201, 201), 1e-9)
        assertEquals(1.0 - 0.1 - 0.05, centered.factor(0, 0, 2001, 2001), 1e-3)
        // the same relative position has the same factor in an image of another size
        assertEquals(vignette.factor(50, 25, 101, 51), vignette.factor(500, 250, 1001, 501), 2e-3)
    }

    @Test
    fun `fit recovers an off-center vignette from a noisy flat`() {
        val random = Random(1)
        val flat = image { _, x, y -> 0.5 * vignette.factor(x, y, width, height) * (1 + 0.01 * random.nextGaussian()) }

        val fit = fitRadialVignette(flat, null, null, bayerMosaic = false)

        assertSameCurve(vignette, fit.vignette, 0.004)
        assertEquals(0.53, fit.vignette.centerX, 0.03)
        assertEquals(0.65, fit.vignette.centerY, 0.03)
        assertTrue(fit.residual < 0.005, "${fit.residual}")
    }

    @Test
    fun `fit is not disturbed by the colors of a bayer mosaic`() {
        val flat = image { _, x, y -> (if ((x + y) % 2 == 0) 0.2 else 0.6) * vignette.factor(x, y, width, height) }

        val fit = fitRadialVignette(flat, null, null, bayerMosaic = true)

        assertSameCurve(vignette, fit.vignette, 0.002)
        // the colors of a mosaic are measured one pixel apart, which is visible in this small image
        assertTrue(fit.colorDifference < 0.005, "${fit.colorDifference}")
    }

    @Test
    fun `fit subtracts the offset of the flat`() {
        val flat = image { _, x, y -> 0.1 + 0.3 * vignette.factor(x, y, width, height) }

        assertSameCurve(vignette, fitRadialVignette(flat, image { _, _, _ -> 0.1 }, null, false).vignette, 0.002)
        assertSameCurve(vignette, fitRadialVignette(flat, null, 0.1, false).vignette, 0.002)
    }

    @Test
    fun `fit reports colors that darken differently and flats that are not radial`() {
        val strong = RadialVignette(0.5, 0.5, -0.2, 0.0)
        val weak = RadialVignette(0.5, 0.5, -0.1, 0.0)
        val colors = image(Channel.Red, Channel.Green, Channel.Blue) { c, x, y -> 0.5 * (if (c == 2) strong else weak).factor(x, y, width, height) }
        assertTrue(fitRadialVignette(colors, null, null, false).colorDifference > 0.05)

        val stripes = image { _, x, _ -> if (x / 40 % 2 == 0) 0.5 else 0.4 }
        assertTrue(fitRadialVignette(stripes, null, null, false).residual > 0.05)
    }

    @Test
    fun `fit refuses a flat without light`() {
        assertThrows<IllegalStateException> { fitRadialVignette(image { _, _, _ -> 0.1 }, null, 0.1, false) }
    }
}
