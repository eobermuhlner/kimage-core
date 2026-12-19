package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.astro.process.EnhanceStepConfig
import ch.obermuhlner.kimage.astro.process.EnhanceStepType
import ch.obermuhlner.kimage.astro.process.RemoveGreenNoiseConfig
import ch.obermuhlner.kimage.astro.process.SaturationConfig
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.yaml.snakeyaml.Yaml

class ColorCorrectionTest {

    private fun pixel(red: Double, green: Double, blue: Double): Image =
        MatrixImage(1, 1, listOf(Channel.Red, Channel.Green, Channel.Blue)) { channel, _, _ ->
            val value = when (channel) { Channel.Red -> red; Channel.Green -> green; else -> blue }
            FloatMatrix(1, 1) { _, _ -> value.toFloat() }
        }

    private fun assertPixel(red: Double, green: Double, blue: Double, image: Image) {
        assertEquals(red, image[0, 0, Channel.Red], 1e-6, "red")
        assertEquals(green, image[0, 0, Channel.Green], 1e-6, "green")
        assertEquals(blue, image[0, 0, Channel.Blue], 1e-6, "blue")
    }

    private fun luminance(red: Double, green: Double, blue: Double) = 0.2126 * red + 0.7152 * green + 0.0722 * blue

    @Test
    fun `green excess is reduced to the average of red and blue`() {
        assertPixel(0.2, 0.3, 0.4, pixel(0.2, 0.8, 0.4).removeGreenNoise())
    }

    @Test
    fun `green below the average is unchanged`() {
        assertPixel(0.6, 0.2, 0.4, pixel(0.6, 0.2, 0.4).removeGreenNoise())
    }

    @Test
    fun `amount blends the green removal`() {
        assertPixel(0.2, 0.55, 0.4, pixel(0.2, 0.8, 0.4).removeGreenNoise(amount = 0.5))
    }

    @Test
    fun `saturation scales the color around the luminance`() {
        val l = luminance(0.5, 0.4, 0.3)
        assertPixel(l + (0.5 - l) * 1.5, l + (0.4 - l) * 1.5, l + (0.3 - l) * 1.5, pixel(0.5, 0.4, 0.3).adjustSaturation(1.5))
    }

    @Test
    fun `saturation zero is gray`() {
        val l = luminance(0.5, 0.4, 0.3)
        assertPixel(l, l, l, pixel(0.5, 0.4, 0.3).adjustSaturation(0.0))
    }

    @Test
    fun `saturation keeps hue and luminance of colors that would clip`() {
        val result = pixel(0.9, 0.5, 0.2).adjustSaturation(10.0)

        val l = luminance(0.9, 0.5, 0.2)
        val r = result[0, 0, Channel.Red]
        val g = result[0, 0, Channel.Green]
        val b = result[0, 0, Channel.Blue]
        assertEquals(l, luminance(r, g, b), 1e-6)
        assertEquals((0.5 - l) / (0.9 - l), (g - l) / (r - l), 1e-5)
        assertEquals(1.0, r, 1e-6)
    }

    @Test
    fun `the input image is not modified`() {
        val input = pixel(0.2, 0.8, 0.4)
        input.removeGreenNoise()
        input.adjustSaturation(2.0)
        assertPixel(0.2, 0.8, 0.4, input)
    }

    @Test
    fun `invalid parameters and gray images are rejected`() {
        val gray = MatrixImage(1, 1, listOf(Channel.Gray)) { _, _, _ -> FloatMatrix(1, 1) { _, _ -> 0.5f } }
        assertThrows<IllegalArgumentException> { gray.removeGreenNoise() }
        assertThrows<IllegalArgumentException> { gray.adjustSaturation(1.5) }
        assertThrows<IllegalArgumentException> { pixel(0.2, 0.8, 0.4).removeGreenNoise(amount = 1.5) }
        assertThrows<IllegalArgumentException> { pixel(0.2, 0.8, 0.4).adjustSaturation(-1.0) }
    }

    @Test
    fun `enhance steps can be configured`() {
        val green = Yaml().loadAs("removeGreenNoise: { amount: 0.8 }", EnhanceStepConfig::class.java)
        assertEquals(EnhanceStepType.RemoveGreenNoise, green.type)
        assertEquals(RemoveGreenNoiseConfig(amount = 0.8), green.removeGreenNoise)
        val saturation = Yaml().loadAs("saturation: { factor: 1.4 }", EnhanceStepConfig::class.java)
        assertEquals(EnhanceStepType.Saturation, saturation.type)
        assertEquals(SaturationConfig(factor = 1.4), saturation.saturation)
    }
}
