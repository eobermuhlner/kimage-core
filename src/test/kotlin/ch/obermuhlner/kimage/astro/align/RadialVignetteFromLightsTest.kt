package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.exp

/** The vignette is measured from the sky background of the light frames, for cameras without flat frames. */
class RadialVignetteFromLightsTest {

    private val vignette = RadialVignette(centerX = 0.5, centerY = 0.5, quadratic = -0.25, quartic = -0.08)
    private val width = 300
    private val height = 200

    /** Sky with a light pollution gradient, the vignette, noise, stars and optionally a large nebula. */
    private fun light(
        seed: Long,
        gradientX: Double = 0.06,
        gradientY: Double = -0.04,
        sky: Double = 0.1,
        offset: Double = 0.0,
        nebula: Boolean = false,
        vignetting: RadialVignette? = vignette,
        bayer: Boolean = false,
    ): Image {
        val random = Random(seed)
        val stars = List(40) { Triple(random.nextInt(width), random.nextInt(height), 0.3 + random.nextDouble()) }
        val nebulaX = 0.3 + 0.4 * random.nextDouble()
        val nebulaY = 0.3 + 0.4 * random.nextDouble()
        val image = MatrixImage(width, height, Channel.Gray)
        image[Channel.Gray].applyEach { row, col, _ ->
            val u = (col + 0.5) / width
            val v = (row + 0.5) / height
            val plane = 1.0 + gradientX * (u - 0.5) + gradientY * (v - 0.5)
            val factor = vignetting?.factor(col, row, width, height) ?: 1.0
            val color = if (bayer) (if ((col + row) % 2 == 0) 0.6 else 1.4) else 1.0
            var value = sky * plane * factor * color
            if (nebula) {
                val dx = (u - nebulaX) / 0.12
                val dy = (v - nebulaY) / 0.18
                value += 0.4 * sky * exp(-(dx * dx + dy * dy) / 2) * factor * color
            }
            for ((sx, sy, peak) in stars) {
                val dx = (col - sx).toDouble()
                val dy = (row - sy).toDouble()
                value += peak * exp(-(dx * dx + dy * dy) / 2.0)
            }
            offset + value * (1.0 + 0.01 * random.nextGaussian())
        }
        return image
    }

    private fun assertSameCurve(expected: RadialVignette, actual: RadialVignette, tolerance: Double) {
        for ((x, y) in listOf(0 to 0, width - 1 to 0, 0 to height - 1, width - 1 to height - 1, width / 2 to 0, 0 to height / 2)) {
            assertEquals(expected.factor(x, y, width, height), actual.factor(x, y, width, height), tolerance, "at $x,$y: $actual")
        }
    }

    @Test
    fun `measures the vignette of a frame with a light pollution gradient and stars`() {
        val fit = fitRadialVignetteFromLight(light(1), null, null, bayerMosaic = false)

        assertNotNull(fit)
        assertSameCurve(vignette, fit!!, 0.02)
        assertEquals(0.5, fit.centerX, 0.0)
        assertEquals(0.5, fit.centerY, 0.0)
    }

    @Test
    fun `a frame without vignette measures no vignette`() {
        val fit = fitRadialVignetteFromLight(light(2, vignetting = null), null, null, bayerMosaic = false)!!

        assertTrue(Math.abs(fit.quadratic) < 0.03 && Math.abs(fit.quartic) < 0.05, "$fit")
    }

    @Test
    fun `a large nebula does not disturb the vignette much`() {
        val fit = fitRadialVignetteFromLight(light(3, nebula = true), null, null, bayerMosaic = false)!!

        assertSameCurve(vignette, fit, 0.05)
    }

    @Test
    fun `the offset of the camera is subtracted`() {
        val withOffset = light(4, offset = 0.05)

        assertSameCurve(vignette, fitRadialVignetteFromLight(withOffset, null, 0.05, false)!!, 0.02)
        // without subtracting it the vignette looks weaker than it is
        val uncorrected = fitRadialVignetteFromLight(withOffset, null, null, false)!!
        assertTrue(uncorrected.factor(0, 0, width, height) > vignette.factor(0, 0, width, height) + 0.02, "$uncorrected")
    }

    @Test
    fun `the colors of a bayer mosaic do not disturb the fit`() {
        val fit = fitRadialVignetteFromLight(light(5, bayer = true), null, null, bayerMosaic = true)!!

        assertSameCurve(vignette, fit, 0.02)
    }

    @Test
    fun `a frame that is too small cannot be measured`() {
        val tiny = MatrixImage(20, 20, Channel.Gray)

        assertEquals(null, fitRadialVignetteFromLight(tiny, null, null, false))
    }

    @Test
    fun `the vignette of many frames is the median of the frames`() {
        val fits = (1L..9L).map { fitRadialVignetteFromLight(light(it, nebula = it % 3 == 0L, gradientX = 0.02 * it, gradientY = -0.01 * it), null, null, false)!! } +
            // outliers of frames with clouds or a big nebula
            RadialVignette(0.5, 0.5, 0.4, 0.3)

        val combined = combineRadialVignettes(fits)

        assertSameCurve(vignette, combined.vignette, 0.03)
        assertEquals(10, combined.frames)
        assertTrue(combined.spread < 0.1, "${combined.spread}")
    }
}
