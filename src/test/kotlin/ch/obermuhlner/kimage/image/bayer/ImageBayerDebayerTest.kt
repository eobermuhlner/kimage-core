package ch.obermuhlner.kimage.image.bayer

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.image.bayer.DebayerInterpolation
import ch.obermuhlner.kimage.core.image.bayer.bayer
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.image.bayer.findBayerBadPixels
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.values.asXY
import ch.obermuhlner.kimage.image.AbstractImageProcessingTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

class ImageBayerDebayerTest: AbstractImageProcessingTest() {

    @Test
    fun `should bayer then debayer an image`() {
        val width = 50
        val height = 30

        val image = createGradientTestImage(width, height)

        assertReferenceImage("before_bayer", image)

        val bayeredImage = image.bayer()

        fun simulateStuckPixel(stuckX: Int, stuckY: Int, value: Double) {
            bayeredImage[Channel.Red].asXY()[stuckX, stuckY] = value
            bayeredImage[Channel.Green].asXY()[stuckX, stuckY] = value
            bayeredImage[Channel.Blue].asXY()[stuckX, stuckY] = value
        }

        simulateStuckPixel(2, 2, 1.0)
        simulateStuckPixel(5, 3, 0.0)
        simulateStuckPixel(width-5, 2, 1.0)
        //ImageWriter.write(bayeredImage, File("after_bayer.tif"))

        val bayeredColorImage = bayeredImage.debayer(interpolation = DebayerInterpolation.None)
        assertReferenceImage("after_bayer_color", bayeredColorImage)

        val stuckPixels = bayeredImage[Channel.Red].findBayerBadPixels()
        println(stuckPixels)
        assertEquals(
            setOf(
                PointXY(2,2),
                PointXY(5,3),
                PointXY(width-5, 2)
            ), stuckPixels)

        val debayeredImage = bayeredImage.debayer(badpixelCoords = stuckPixels)
        assertReferenceImage("after_debayer", debayeredImage)

        assertEquals(setOf<PointXY>(), debayeredImage.bayer()[Channel.Red].findBayerBadPixels())
    }

    @Test
    fun `should detect warm hot pixels in very dark narrowband image`() {
        // Simulate a dark narrowband Bayer mosaic: background ~0.2% of full scale (≈130 ADU on 16-bit)
        val width = 50
        val height = 50
        val mosaic = DoubleMatrix.matrixOf(height, width) { _, _ -> 0.002 }
        val mosaicXY = mosaic.asXY()

        // Warm hot pixels: clearly visible but below the old 0.1 detection threshold
        // (e.g. ~3300 ADU and ~2600 ADU above a ~130 ADU background)
        mosaicXY[10, 10] = 0.05
        mosaicXY[20, 30] = 0.04

        val badPixels = mosaic.findBayerBadPixels()

        assertEquals(setOf(PointXY(10, 10), PointXY(20, 30)), badPixels)
    }
}
