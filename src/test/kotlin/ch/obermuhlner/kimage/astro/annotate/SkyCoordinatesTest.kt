package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.astro.process.decToString
import ch.obermuhlner.kimage.astro.process.raToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.Locale

class SkyCoordinatesTest {

    private val zoom = AnnotateZoom()

    @Test
    fun `seconds are never rounded to 60`() {
        assertEquals("06h 00m 00.00s", raToString(89.99999999))
        assertEquals("+06° 00' 00.00\"", decToString(5.9999999999))
        assertEquals("06h00m00.0s", zoom.formatDegreesToHMS(89.99999999))
        assertEquals("-06°00'00.0\"", zoom.formatDegreesToDMS(-5.9999999999))
        assertEquals("00h00m00.0s", zoom.formatDegreesToHMS(359.99999999))
    }

    @Test
    fun `normal positions keep their format`() {
        assertEquals("10h 00m 00.00s", raToString(150.0))
        assertEquals("-05° 30' 00.00\"", decToString(-5.5))
        assertEquals("10h00m00.0s", zoom.formatDegreesToHMS(150.0))
        assertEquals("+00°00'00.0\"", zoom.formatDegreesToDMS(0.0))
    }

    @Test
    fun `the format does not depend on the system language`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("10h 00m 00.00s", raToString(150.0))
            assertEquals("-05° 30' 00.00\"", decToString(-5.5))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
