package ch.obermuhlner.kimage.image

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.remap.remapChannels
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ImageChannelRemapTest : AbstractImageProcessingTest() {

    @Test
    fun `identity mapping produces pixel-identical output`() {
        val image = readTestImage()
        val result = image.remapChannels()
        assertReferenceImage("identity", result)
    }

    @Test
    fun `swap red and green channels`() {
        val image = readTestImage()
        val result = image.remapChannels(
            redFromRed = 0.0, redFromGreen = 1.0, redFromBlue = 0.0,
            greenFromRed = 1.0, greenFromGreen = 0.0, greenFromBlue = 0.0,
            blueFromRed = 0.0, blueFromGreen = 0.0, blueFromBlue = 1.0,
        )
        assertReferenceImage("swap_red_green", result)
    }

    @Test
    fun `map blue to both green and blue (Ha+Oiii)`() {
        val image = readTestImage()
        val result = image.remapChannels(
            redFromRed = 1.0, redFromGreen = 0.0, redFromBlue = 0.0,
            greenFromRed = 0.0, greenFromGreen = 0.0, greenFromBlue = 1.0,
            blueFromRed = 0.0, blueFromGreen = 0.0, blueFromBlue = 1.0,
        )
        assertReferenceImage("ha_oiii", result)
    }

    @Test
    fun `weight of 2 on pixel value 0_8 is clamped to 1_0`() {
        val red = DoubleMatrix.matrixOf(1, 1, 0.8)
        val green = DoubleMatrix.matrixOf(1, 1, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 1, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(redFromRed = 2.0)
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-9)
        assertEquals(0.0, result.getPixel(0, 0, Channel.Green), 1e-9)
        assertEquals(0.0, result.getPixel(0, 0, Channel.Blue), 1e-9)
    }
}
