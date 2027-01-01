package ch.obermuhlner.kimage.image.lrgb

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.bayer.DebayerInterpolation.Monochrome
import ch.obermuhlner.kimage.core.image.bayer.bayer
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.image.lrgb.combineGray
import ch.obermuhlner.kimage.core.image.lrgb.replaceBrightness
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.image.AbstractImageProcessingTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ImageCombineTest : AbstractImageProcessingTest() {
    @Test
    fun `should combine debayered monochrome with rgb image`() {
        val image = readTestImage().bayer()

        val monochromeImage = image.debayer(interpolation = Monochrome)
        val rgbImage = image.debayer()

        val resultImage = rgbImage.combineGray(monochromeImage, 0.5)
        assertReferenceImage("combineGray_0.5", resultImage)
    }

    @Test
    fun `should replace brightness debayered monochrome in rgb image`() {
        val image = readTestImage().bayer()

        val monochromeImage = image.debayer(interpolation = Monochrome)
        val rgbImage = image.debayer()

        assertReferenceImage("replaceBrightness_1.0", rgbImage.replaceBrightness(monochromeImage, 1.0))
        assertReferenceImage("replaceBrightness_0.9", rgbImage.replaceBrightness(monochromeImage, 0.9))
        assertReferenceImage("replaceBrightness_0.5", rgbImage.replaceBrightness(monochromeImage, 0.5))
        assertReferenceImage("replaceBrightness_0.1", rgbImage.replaceBrightness(monochromeImage, 0.1))
    }

    @Test
    fun `combineGray blends all channels with the luminance`() {
        fun matrix(value: Double) = DoubleMatrix(1, 1) { _, _ -> value }

        val result = MatrixImage(matrix(0.2), matrix(0.4), matrix(0.6)).combineGray(MatrixImage(matrix(0.8)), 0.25)

        assertEquals(0.35, result[Channel.Red][0, 0], 1e-6)
        assertEquals(0.5, result[Channel.Green][0, 0], 1e-6)
        assertEquals(0.65, result[Channel.Blue][0, 0], 1e-6)
    }
}
