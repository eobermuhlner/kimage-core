package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.hdr.highDynamicRange
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.util.Random

class HdrConfigWeightsTest {

    private fun image(offset: Double): Image {
        val random = Random(offset.toInt().toLong())
        val matrix = FloatMatrix(32, 32)
        matrix.applyEach { row, col, _ -> (offset * 0.1 + col / 64.0 + random.nextDouble() * 0.05).coerceIn(0.0, 1.0) }
        return MatrixImage(32, 32, listOf(Channel.Red, Channel.Green, Channel.Blue)) { channel, _, _ ->
            matrix.copy().also { copy -> if (channel == Channel.Blue) copy.applyEach { value -> value * (0.3 + offset / 10.0) } }
        }
    }

    private val images = listOf(image(1.0), image(4.0), image(7.0))

    private fun combined(config: HighDynamicRangeConfig) = combineHighDynamicRange(images, config)[Channel.Red][5, 5]

    @Test
    fun `the defaults give the same result as the plain function`() {
        val plain = highDynamicRange(images.map { { it } })[Channel.Red][5, 5]

        assertEquals(plain, combined(HighDynamicRangeConfig()), 1e-9)
    }

    @Test
    fun `the weights of the configuration are used`() {
        val default = combined(HighDynamicRangeConfig())

        assertNotEquals(default, combined(HighDynamicRangeConfig(exposureWeight = 0.0)), 1e-6)
        assertNotEquals(default, combined(HighDynamicRangeConfig(contrastWeight = 2.0)), 1e-6)
        assertNotEquals(default, combined(HighDynamicRangeConfig(saturationWeight = 2.0)), 1e-6)
    }
}
