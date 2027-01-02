package ch.obermuhlner.kimage.core.image.io

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import nom.tam.fits.Fits
import nom.tam.fits.FitsFactory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.ComponentColorModel
import java.awt.image.DataBuffer
import java.awt.image.Raster
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageReaderTest {

    @TempDir
    lateinit var dir: File

    @Test
    fun `FITS 16 bit ignores the data range headers`() {
        val data = arrayOf(shortArrayOf(-32768, 0, 32767))
        val headers = mapOf("BZERO" to 32768.0, "BSCALE" to 1.0)

        assertValues(readFits(data, headers), 0.0, 32768.0 / 65535.0, 1.0)
        assertValues(readFits(data, headers + mapOf("DATAMIN" to 500.0, "DATAMAX" to 65535.0)), 0.0, 32768.0 / 65535.0, 1.0)
    }

    @Test
    fun `FITS 32 and 64 bit floats are used unchanged, also with data range headers`() {
        val range = mapOf("DATAMIN" to 0.1, "DATAMAX" to 0.5)
        for (headers in listOf(emptyMap(), range)) {
            assertValues(readFits(arrayOf(floatArrayOf(0.1f, 0.25f, 0.5f)), headers), 0.1, 0.25, 0.5)
            assertValues(readFits(arrayOf(doubleArrayOf(0.1, 0.25, 0.5)), headers), 0.1, 0.25, 0.5)
        }
    }

    @Test
    fun `FITS 8 bit is unsigned`() {
        assertValues(readFits(arrayOf(byteArrayOf(0, 127, 128.toByte(), 255.toByte()))), 0.0, 127.0 / 255.0, 128.0 / 255.0, 1.0)
        val cube = readFits(Array(3) { arrayOf(byteArrayOf(0, 255.toByte())) })
        assertEquals(listOf(Channel.Red, Channel.Green, Channel.Blue), cube.channels)
        assertEquals(1.0, cube.getPixel(1, 0, Channel.Blue), 1e-6)
    }

    @Test
    fun `alpha channel of PNG and TIFF is ignored`() {
        for (bits in listOf(8, 16)) {
            for (extension in listOf("png", "tif")) {
                for (bands in 1..4) {
                    val name = "$bits bit, $bands bands, $extension"
                    val image = ImageReader.read(writeImage(bits, bands, extension))
                    val expected = if (bands <= 2) listOf(Channel.Gray) else listOf(Channel.Red, Channel.Green, Channel.Blue)
                    assertEquals(expected, image.channels, name)
                    expected.forEachIndexed { index, channel ->
                        assertEquals(1.0 / (index + 2), image.getPixel(1, 1, channel), 0.005, "$name $channel")
                    }
                }
            }
        }
    }

    private fun assertValues(image: Image, vararg expected: Double) {
        expected.forEachIndexed { x, value -> assertEquals(value, image.getPixel(x, 0, image.channels[0]), 1e-6, "x=$x") }
    }

    private fun readFits(data: Any, headers: Map<String, Double> = emptyMap()): Image {
        val file = File(dir, "image.fits")
        file.delete()
        val hdu = FitsFactory.hduFactory(data)
        headers.forEach { (key, value) -> hdu.header.addValue(key, value, "") }
        Fits().use { fits ->
            fits.addHDU(hdu)
            fits.write(file)
        }
        return ImageReader.read(file)
    }

    /** Band b has the value 1 / (b + 2), the alpha channel is opaque. */
    private fun writeImage(bits: Int, bands: Int, extension: String): File {
        val alpha = bands % 2 == 0
        val type = if (bits == 8) DataBuffer.TYPE_BYTE else DataBuffer.TYPE_USHORT
        val colorSpace = ColorSpace.getInstance(if (bands <= 2) ColorSpace.CS_GRAY else ColorSpace.CS_sRGB)
        val colorModel = ComponentColorModel(colorSpace, alpha, false, if (alpha) 3 else 1, type)
        val raster = Raster.createInterleavedRaster(type, 4, 4, bands, null)
        val max = (1 shl bits) - 1
        for (y in 0 until 4) for (x in 0 until 4) for (band in 0 until bands) {
            raster.setSample(x, y, band, if (alpha && band == bands - 1) max else max / (band + 2))
        }
        val file = File(dir, "image_${bits}_$bands.$extension")
        assertTrue(ImageIO.write(BufferedImage(colorModel, raster, false, null), extension, file))
        return file
    }
}
