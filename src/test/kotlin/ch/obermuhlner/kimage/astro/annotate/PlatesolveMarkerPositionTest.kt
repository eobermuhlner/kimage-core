package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.core.image.MatrixImage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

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

    /** Image coordinates with y downwards, [mirrored] has east on the right if north is up. */
    private fun rotatedWcs(ra: Double, dec: Double, rotation: Double, mirrored: Boolean = false): WCSConverter {
        val scale = 0.0005
        val c = scale * cos(Math.toRadians(rotation))
        val s = scale * sin(Math.toRadians(rotation))
        val east = if (mirrored) 1.0 else -1.0
        return WCSConverter(mapOf(
            "CRVAL1" to ra.toString(), "CRVAL2" to dec.toString(), "CRPIX1" to "500.0", "CRPIX2" to "500.0",
            "CD1_1" to (east * c).toString(), "CD1_2" to (east * s).toString(), "CD2_1" to s.toString(), "CD2_2" to (-c).toString(),
            "CDELT1" to "0.0005", "CDELT2" to "0.0005", "CROTA1" to rotation.toString(), "CROTA2" to rotation.toString()))
    }

    private fun marker(name: String, wcs: WCSConverter): AnnotateZoom.Marker {
        val zoom = AnnotateZoom()
        zoom.addPlatesolve(MatrixImage(1000, 1000), wcs)
        return zoom.markers.first { it.name == name }
    }

    @Test
    fun `marker size does not depend on the rotation of the image`() {
        val galaxy = DeepSkyObjects.all().first { it.name == "NGC4388" }
        for (mirrored in listOf(false, true)) for (rotation in 0 until 360 step 15) {
            val marker = marker("NGC4388", rotatedWcs(galaxy.ra, galaxy.dec, rotation.toDouble(), mirrored))
            assertEquals(galaxy.majAx!! / 0.0005, marker.size.toDouble(), 1.0, "size at $rotation")
            assertEquals(galaxy.majAx!! / 0.0005, marker.majAx.toDouble(), 1.0, "majAx at $rotation")
            assertEquals(galaxy.minAx!! / 0.0005, marker.minAx.toDouble(), 1.0, "minAx at $rotation")
        }
    }

    @Test
    fun `marker angle follows the position angle from north to east and the rotation of the image`() {
        val galaxy = DeepSkyObjects.all().first { it.name == "NGC4438" } // position angle 27
        for (mirrored in listOf(false, true)) for (rotation in 0 until 360 step 15) {
            val wcs = rotatedWcs(galaxy.ra, galaxy.dec, rotation.toDouble(), mirrored)
            val (x, y) = wcs.convertRADecToXY(galaxy.ra, galaxy.dec)
            val (northX, northY) = wcs.convertRADecToXY(galaxy.ra, galaxy.dec + 0.001)
            val (eastX, eastY) = wcs.convertRADecToXY(galaxy.ra + 0.001 / cos(Math.toRadians(galaxy.dec)), galaxy.dec)
            val pa = Math.toRadians(galaxy.posAngle!!)
            val dx = cos(pa) * (northX - x) + sin(pa) * (eastX - x)
            val dy = cos(pa) * (northY - y) + sin(pa) * (eastY - y)

            val angle = Math.toRadians(marker("NGC4438", wcs).posAngle)

            // both lines are parallel
            assertEquals(0.0, (cos(angle) * dy - sin(angle) * dx) / hypot(dx, dy), 1e-3, "rotation $rotation mirrored $mirrored")
        }
    }

    @Test
    fun `markers match the galaxies of a real image of Markarian's Chain`() {
        val wcs = WCSConverter(mapOf(
            "CRPIX1" to "1403.5", "CRPIX2" to "1402.5", "CRVAL1" to "187.001566568", "CRVAL2" to "13.21718760564",
            "CDELT1" to "-5.853462230557785E-4", "CDELT2" to "-5.85343856569438E-4", "CROTA1" to "150.28", "CROTA2" to "150.28",
            "CD1_1" to "5.083702242832E-4", "CD1_2" to "2.900755252321E-4", "CD2_1" to "-2.901549860125E-4", "CD2_2" to "5.084128521295E-4"))
        val zoom = AnnotateZoom()
        zoom.addPlatesolve(MatrixImage(2807, 2807), wcs)

        // measured by eye in the image: the edge-on galaxies fall from the top left to the bottom right by about 30 degrees
        for (name in listOf("NGC4388", "NGC4402")) {
            assertEquals(30.0, (zoom.markers.first { it.name == name }.posAngle + 360) % 180, 5.0, name)
        }
        assertEquals(153.0, zoom.markers.first { it.name == "NGC4388" }.majAx.toDouble(), 1.0)
    }
}
