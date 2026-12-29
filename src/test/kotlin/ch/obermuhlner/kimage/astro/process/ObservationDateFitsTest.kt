package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.GZIPOutputStream

class ObservationDateFitsTest {

    @TempDir
    lateinit var directory: File

    /** A FITS file that consists only of a header. */
    private val fits = listOf(
        "SIMPLE  =                    T",
        "BITPIX  =                   16",
        "NAXIS   =                    0",
        "DATE-OBS= '2026-12-17T00:28:10'",
        "END",
    ).joinToString("") { it.padEnd(80) }.padEnd(2880).toByteArray(Charsets.US_ASCII)

    // the date in the name differs, so that the test shows which one is used
    private val name = "Light_20200101-000000_0001"

    @Test
    fun `date is read from the header of a fits file`() {
        val file = directory.resolve("$name.fit").also { it.writeBytes(fits) }
        assertEquals("2026-12-17", observationDateOf(file))
    }

    @Test
    fun `date is read from the header of a compressed fits file`() {
        for (extension in listOf("fit.gz", "fits.gz", "FIT.GZ")) {
            val file = directory.resolve("$name.$extension")
            GZIPOutputStream(file.outputStream()).use { it.write(fits) }
            assertEquals("2026-12-17", observationDateOf(file), extension)
        }
    }
}
