package ch.obermuhlner.kimage.core.image.io

import nom.tam.fits.Fits
import nom.tam.fits.FitsFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.GZIPOutputStream

class FitsHeaderTest {

    @TempDir
    lateinit var tempDir: File

    private fun writeFits(name: String, dateObs: String?): File {
        val hdu = FitsFactory.hduFactory(Array(4) { FloatArray(5) { 0.5f } })
        dateObs?.let { hdu.addValue("DATE-OBS", it, "start of the exposure") }
        val file = tempDir.resolve(name)
        Fits().use { fits ->
            fits.addHDU(hdu)
            fits.write(file)
        }
        return file
    }

    @Test
    fun `reads a string value`() {
        assertEquals("2026-12-01T21:14:05.123", readFitsString(writeFits("light.fit", "2026-12-01T21:14:05.123"), "DATE-OBS"))
    }

    @Test
    fun `reads a compressed file`() {
        val file = writeFits("light.fits", "2026-12-01T21:14:05")
        val compressed = tempDir.resolve("light.fits.gz")
        GZIPOutputStream(compressed.outputStream()).use { it.write(file.readBytes()) }

        assertEquals("2026-12-01T21:14:05", readFitsString(compressed, "DATE-OBS"))
    }

    @Test
    fun `a missing or empty value is null`() {
        assertNull(readFitsString(writeFits("light1.fit", null), "DATE-OBS"))
        assertNull(readFitsString(writeFits("light2.fit", ""), "DATE-OBS"))
    }

    @Test
    fun `other and damaged files have no value`() {
        assertNull(readFitsString(tempDir.resolve("light.tif").apply { writeText("DATE-OBS= '2026-12-01'") }, "DATE-OBS"))
        assertNull(readFitsString(tempDir.resolve("damaged.fit").apply { writeText("not a FITS file") }, "DATE-OBS"))
        assertNull(readFitsString(tempDir.resolve("empty.fit").apply { writeText("") }, "DATE-OBS"))
        assertNull(readFitsString(tempDir.resolve("damaged.fit.gz").apply { writeText("not compressed") }, "DATE-OBS"))
    }
}
