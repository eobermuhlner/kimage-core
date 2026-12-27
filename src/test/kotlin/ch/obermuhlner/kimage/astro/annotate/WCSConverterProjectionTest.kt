package ch.obermuhlner.kimage.astro.annotate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WCSConverterProjectionTest {

    private val wcs = mapOf(
        "CTYPE1" to "RA---TAN",
        "CTYPE2" to "DEC--TAN",
        "CRVAL1" to "83.82",
        "CRVAL2" to "-5.39",
        "CRPIX1" to "500.0",
        "CRPIX2" to "400.0",
        "CD1_1" to "-0.00095",
        "CD1_2" to "0.0",
        "CD2_1" to "0.0",
        "CD2_2" to "0.00095",
        "CDELT1" to "-0.00095",
        "CDELT2" to "0.00095",
        "CROTA1" to "0.0",
        "CROTA2" to "0.0",
    )

    private val converter = WCSConverter(wcs)

    @Test
    fun centerMapsToReferencePixel() {
        val (x, y) = converter.convertRADecToXYOrNull(83.82, -5.39)!!
        assertEquals(500.0, x, 1e-6)
        assertEquals(400.0, y, 1e-6)
    }

    @Test
    fun antipodeHasNoPixelPosition() {
        // The antipode of the field center used to be mirrored through the reference pixel.
        assertNull(converter.convertRADecToXYOrNull(83.82 + 180.0, 5.39))
    }

    @Test
    fun farHemisphereHasNoPixelPosition() {
        // 120 degrees away from the field center (same declination, RA offset)
        assertNull(converter.convertRADecToXYOrNull(83.82 + 120.0, -5.39))
    }

    @Test
    fun exactlyNinetyDegreesAwayHasNoPixelPosition() {
        // theta == 0: the TAN projection is at infinity
        assertNull(converter.convertRADecToXYOrNull(83.82, -5.39 + 90.0))
    }

    @Test
    fun nearbyPointIsProjected() {
        assertNotNull(converter.convertRADecToXYOrNull(83.9, -5.3))
    }
}
