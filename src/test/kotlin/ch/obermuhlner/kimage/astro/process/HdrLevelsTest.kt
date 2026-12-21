package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.exp
import kotlin.math.hypot

/** The result of the highDynamicRange step can be spread over the full range. */
class HdrLevelsTest {

    private val size = 256

    /** A flat, washed out image: grey sky and a glowing object that only reaches 0.55. */
    private fun washedOut(): Image {
        val random = Random(2)
        val matrix = FloatMatrix(size, size)
        matrix.applyEach { row, col, _ ->
            val radius = hypot(col - size / 2.0, row - size / 2.0)
            0.12 + 0.43 * exp(-radius / 15.0) + random.nextGaussian() * 0.002
        }
        return MatrixImage(size, size, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, _, _ -> matrix.copy() }
    }

    @Test
    fun `sky and object land on the final levels`() {
        val levelled = applyHdrLevels(washedOut(), HighDynamicRangeConfig(finalSky = 0.03, finalObject = 0.95))

        assertEquals(0.03, hdrSkyMode(levelled), 0.01)
        assertEquals(0.95, hdrChainLevels(levelled).obj, 0.02)
    }

    /** The washed out image, but a vignetted corner is much darker than the rest of the sky. */
    private fun vignetted(): Image {
        val image = washedOut()
        for (y in 0 until size / 5) for (x in 0 until size / 5) {
            for (channel in image.channels) image.setPixel(x, y, channel, 0.01)
        }
        return image
    }

    @Test
    fun `the sky is the peak of the brightness, not the darkest corner`() {
        val levelled = applyHdrLevels(vignetted(), HighDynamicRangeConfig(finalSky = 0.03, finalObject = 0.95))

        assertEquals(0.03, hdrSkyMode(levelled), 0.01)
        // the corner is darker than the sky and ends up black
        assertEquals(0.0, levelled.getPixel(5, 5, Channel.Red), 0.005)
    }

    @Test
    fun `a gamma above one darkens the mid-tones but keeps sky and object`() {
        val plain = applyHdrLevels(washedOut(), HighDynamicRangeConfig(finalSky = 0.03, finalObject = 0.95))
        val gamma = applyHdrLevels(washedOut(), HighDynamicRangeConfig(finalSky = 0.03, finalObject = 0.95, finalGamma = 1.5))

        assertTrue(gamma.getPixel(size / 2 + 25, size / 2, Channel.Red) < plain.getPixel(size / 2 + 25, size / 2, Channel.Red) - 0.05)
        assertEquals(hdrSkyMode(plain), hdrSkyMode(gamma), 0.01)
        assertEquals(hdrChainLevels(plain).obj, hdrChainLevels(gamma).obj, 0.02)
    }

    @Test
    fun `without final levels the image stays as it is`() {
        val image = washedOut()

        assertSame(image, applyHdrLevels(image, HighDynamicRangeConfig()))
    }
}
