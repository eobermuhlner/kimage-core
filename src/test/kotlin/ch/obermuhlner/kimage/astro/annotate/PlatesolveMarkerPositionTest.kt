package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.core.image.MatrixImage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlatesolveMarkerPositionTest {

    @Test
    fun `object marker is placed at the pixel of the object, not mirrored vertically`() {
        val m86 = DeepSkyObjects.all().first { it.messierOrName == "M86" }
        // pixel (x, y) of kimage images: origin at the top left, y increases downwards
        val wcs = mapOf(
            "CTYPE1" to "RA---TAN", "CTYPE2" to "DEC--TAN",
            "CRVAL1" to m86.ra.toString(), "CRVAL2" to m86.dec.toString(),
            "CRPIX1" to "300.0", "CRPIX2" to "200.0",
            "CD1_1" to "-0.0005", "CD1_2" to "0.0", "CD2_1" to "0.0", "CD2_2" to "0.0005",
            "CDELT1" to "-0.0005", "CDELT2" to "0.0005", "CROTA1" to "0.0", "CROTA2" to "0.0",
        )

        val zoom = AnnotateZoom()
        zoom.addPlatesolve(MatrixImage(1000, 800), WCSConverter(wcs))

        val marker = zoom.markers.first { it.name == "M86" }
        assertEquals(300, marker.x)
        assertEquals(200, marker.y)
    }
}
