package ch.obermuhlner.kimage.astro.annotate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScaleBarTest {

    private fun wcs(scale: Double, rotationDegrees: Double = 0.0, crval2: Double = -5.39): WCSConverter {
        val rot = Math.toRadians(rotationDegrees)
        return WCSConverter(mapOf(
            "CRVAL1" to "83.82",
            "CRVAL2" to crval2.toString(),
            "CRPIX1" to "500.0",
            "CRPIX2" to "400.0",
            "CD1_1" to (-scale * Math.cos(rot)).toString(),
            "CD1_2" to (-scale * Math.sin(rot)).toString(),
            "CD2_1" to (-scale * Math.sin(rot)).toString(),
            "CD2_2" to (scale * Math.cos(rot)).toString(),
            "CDELT1" to (-scale).toString(),
            "CDELT2" to scale.toString(),
            "CROTA1" to "0.0",
            "CROTA2" to "0.0",
        ))
    }

    @Test
    fun picksARoundLengthOfAboutAFifthOfTheWidth() {
        // 1000 pixels of 0.00095 degrees: a fifth is 0.19 degrees, nearest round value is 10 arcminutes
        val bar = computeScaleBar(wcs(0.00095), 1000, 800)!!

        assertEquals(10.0 / 60.0, bar.lengthDegrees, 1e-12)
        assertEquals("10′", bar.label)
        assertEquals(10.0 / 60.0 / 0.00095, bar.lengthPixels, 0.5)
    }

    @Test
    fun rotationDoesNotChangeTheScale() {
        val bar = computeScaleBar(wcs(0.00095, rotationDegrees = 37.0), 1000, 800)!!

        assertEquals("10′", bar.label)
        assertEquals(10.0 / 60.0 / 0.00095, bar.lengthPixels, 0.5)
    }

    @Test
    fun usesArcsecondsForTinyFields() {
        // a fifth of 0.1 degrees is 72 arcseconds, nearest round value is 1 arcminute
        assertEquals("1′", computeScaleBar(wcs(0.0001), 1000, 800)!!.label)
        // a fifth of 0.01 degrees is 7.2 arcseconds, nearest round value (on a log scale) is 10 arcseconds
        assertEquals("10″", computeScaleBar(wcs(0.00001), 1000, 800)!!.label)
    }

    @Test
    fun usesDegreesForWideFields() {
        // 50 degrees wide: a fifth is 10 degrees
        assertEquals("10°", computeScaleBar(wcs(0.05), 1000, 800)!!.label)
    }

    @Test
    fun manualLengthIsUsedExactly() {
        val bar = computeScaleBar(wcs(0.00095), 1000, 800, lengthDegrees = 0.25)!!

        assertEquals(0.25, bar.lengthDegrees, 1e-12)
        assertEquals("15′", bar.label)
        assertEquals(0.25 / 0.00095, bar.lengthPixels, 0.5)
    }

    @Test
    fun scaleIsMeasuredOnTheSkyAlsoNearThePole() {
        // right ascension pixels get shorter on the sky near the pole, the bar must still use true angles
        val bar = computeScaleBar(wcs(0.00095, crval2 = 89.0), 1000, 800)
        assertNotNull(bar)
        assertEquals(0.00095, bar!!.lengthDegrees / bar.lengthPixels, 1e-6)
    }

    @Test
    fun noBarIfItDoesNotFitIntoTheImage() {
        // manual length of 5 degrees on a 1 degree wide image
        assertTrue(computeScaleBar(wcs(0.00095), 1000, 800, lengthDegrees = 5.0) == null)
    }

    @Test
    fun angleLabelsUseTheLargestWholeUnit() {
        assertEquals("5°", formatAngle(5.0))
        assertEquals("30′", formatAngle(0.5))
        assertEquals("90′", formatAngle(1.5))
        assertEquals("45″", formatAngle(45.0 / 3600.0))
    }
}
