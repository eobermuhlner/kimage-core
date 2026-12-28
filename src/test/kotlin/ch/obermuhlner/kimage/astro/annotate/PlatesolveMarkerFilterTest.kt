package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.core.image.MatrixImage
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Optional

class PlatesolveMarkerFilterTest {

    private fun zoomAround(ra: Double, dec: Double, magnitude: Double? = null): AnnotateZoom {
        val wcs = mapOf(
            "CTYPE1" to "RA---TAN", "CTYPE2" to "DEC--TAN",
            "CRVAL1" to ra.toString(), "CRVAL2" to dec.toString(),
            "CRPIX1" to "500.0", "CRPIX2" to "400.0",
            "CD1_1" to "-0.002", "CD1_2" to "0.0", "CD2_1" to "0.0", "CD2_2" to "0.002",
            "CDELT1" to "-0.002", "CDELT2" to "0.002", "CROTA1" to "0.0", "CROTA2" to "0.0",
        )
        val zoom = AnnotateZoom()
        if (magnitude != null) {
            zoom.magnitude = Optional.of(magnitude)
        }
        zoom.addPlatesolve(MatrixImage(1000, 800), WCSConverter(wcs))
        return zoom
    }

    @Test
    fun `duplicate and nonexistent catalog entries are never marked`() {
        val unwanted = DeepSkyObjects.all().filter { it.type == "Dup" || it.type == "NonEx" }
        assertTrue(unwanted.isNotEmpty())

        for (entry in unwanted.take(30)) {
            val zoom = zoomAround(entry.ra, entry.dec)
            assertFalse(zoom.markers.any { it.name == entry.name || it.name == entry.messierOrName },
                "${entry.name} (${entry.type}) must not be marked")
        }
    }

    @Test
    fun `large nebula without magnitude is marked although a magnitude limit is set`() {
        val cave = DeepSkyObjects.all().first { it.name == "Sh2-155" }
        assertTrue(cave.mag == null)

        val zoom = zoomAround(cave.ra, cave.dec, magnitude = 12.0)

        assertTrue(zoom.markers.any { it.name == "Sh2-155" })
    }

    @Test
    fun `small object without magnitude is not marked when a magnitude limit is set`() {
        val small = DeepSkyObjects.all().first { it.mag == null && it.majAx != null && it.majAx!! < 0.01 && it.type == "G" }

        val zoom = zoomAround(small.ra, small.dec, magnitude = 12.0)

        assertFalse(zoom.markers.any { it.name == small.name })
    }
}
