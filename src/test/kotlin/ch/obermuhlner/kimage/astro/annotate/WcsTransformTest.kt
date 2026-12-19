package ch.obermuhlner.kimage.astro.annotate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin

class WcsTransformTest {

    private val cdelt1 = -0.00095
    private val cdelt2 = 0.00095 // square pixels: CDELT/CROTA can describe any rotation exactly
    private val crota = Math.toRadians(12.0)

    private val wcs = mapOf(
        "CTYPE1" to "RA---TAN",
        "CTYPE2" to "DEC--TAN",
        "CRVAL1" to "83.82",
        "CRVAL2" to "-5.39",
        "CRPIX1" to "25.0",
        "CRPIX2" to "20.0",
        "CD1_1" to (cdelt1 * cos(crota)).toString(),
        "CD1_2" to (-cdelt2 * sin(crota)).toString(),
        "CD2_1" to (cdelt1 * sin(crota)).toString(),
        "CD2_2" to (cdelt2 * cos(crota)).toString(),
        "CDELT1" to cdelt1.toString(),
        "CDELT2" to cdelt2.toString(),
        "CROTA1" to "12.0",
        "CROTA2" to "12.0",
    )

    private val skyPoints = listOf(
        83.82 to -5.39,
        83.80 to -5.37,
        83.85 to -5.41,
        83.79 to -5.42,
    )

    private fun assertMapsSkyLike(transform: PixelTransform) {
        val oldConverter = WCSConverter(wcs)
        val newConverter = WCSConverter(wcs.transformPixels(transform))
        for ((ra, dec) in skyPoints) {
            val (oldX, oldY) = oldConverter.convertRADecToXY(ra, dec)
            val (expectedX, expectedY) = transform.apply(oldX, oldY)
            val (actualX, actualY) = newConverter.convertRADecToXY(ra, dec)
            assertEquals(expectedX, actualX, 1e-6, "x of ($ra, $dec)")
            assertEquals(expectedY, actualY, 1e-6, "y of ($ra, $dec)")
        }
    }

    @Test
    fun `identity keeps the sky mapping`() {
        assertMapsSkyLike(PixelTransform.IDENTITY)
    }

    @Test
    fun `translation moves the sky mapping`() {
        assertMapsSkyLike(PixelTransform.translate(-5.0, -7.0))
    }

    @Test
    fun `scale changes the sky mapping`() {
        assertMapsSkyLike(PixelTransform.scale(2.0, 2.0))
        assertMapsSkyLike(PixelTransform.scale(0.5, 0.25))
    }

    @Test
    fun `rotations change the sky mapping`() {
        assertMapsSkyLike(PixelTransform.rotateRight(40))
        assertMapsSkyLike(PixelTransform.rotateLeft(50))
        assertMapsSkyLike(PixelTransform.rotate180(50, 40))
        assertMapsSkyLike(PixelTransform.rotateAroundCenter(30.0, 50, 40))
    }

    @Test
    fun `combined transforms change the sky mapping`() {
        assertMapsSkyLike(
            PixelTransform.translate(-3.0, -4.0)
                .then(PixelTransform.rotateRight(30))
                .then(PixelTransform.scale(2.0, 2.0))
        )
    }

    @Test
    fun `then applies the first transform before the second`() {
        val combined = PixelTransform.translate(1.0, 2.0).then(PixelTransform.scale(2.0, 3.0))
        val (x, y) = combined.apply(10.0, 20.0)
        assertEquals(22.0, x, 1e-12)
        assertEquals(66.0, y, 1e-12)
    }

    @Test
    fun `CD matrix is derived from CDELT and CROTA if missing`() {
        val wcsWithoutCd = wcs.filterKeys { !(it.startsWith("CD") && !it.startsWith("CDELT")) }
        assertEquals(null, wcsWithoutCd["CD1_1"])
        val transform = PixelTransform.scale(2.0, 2.0)
        val expected = WCSConverter(wcs.transformPixels(transform))
        val actual = WCSConverter(wcsWithoutCd.transformPixels(transform))
        for ((ra, dec) in skyPoints) {
            val (expectedX, expectedY) = expected.convertRADecToXY(ra, dec)
            val (actualX, actualY) = actual.convertRADecToXY(ra, dec)
            assertEquals(expectedX, actualX, 1e-6)
            assertEquals(expectedY, actualY, 1e-6)
        }
    }

    @Test
    fun `CDELT and CROTA are kept consistent with the transformed CD matrix`() {
        val transformed = wcs.transformPixels(PixelTransform.scale(2.0, 2.0))
        assertEquals(-0.00095 / 2.0, transformed["CDELT1"]!!.toDouble(), 1e-12)
        assertEquals(0.00095 / 2.0, transformed["CDELT2"]!!.toDouble(), 1e-12)
        assertEquals(12.0, transformed["CROTA2"]!!.toDouble(), 1e-9)

        val rotated = wcs.transformPixels(PixelTransform.rotateAroundCenter(30.0, 50, 40))
        assertEquals(-0.00095, rotated["CDELT1"]!!.toDouble(), 1e-12)
        assertEquals(42.0, rotated["CROTA2"]!!.toDouble(), 1e-9)
    }

    @Test
    fun `NAXIS is updated if present`() {
        val transformed = (wcs + mapOf("NAXIS1" to "50", "NAXIS2" to "40"))
            .transformPixels(PixelTransform.rotateRight(40), 40, 50)
        assertEquals("40", transformed["NAXIS1"])
        assertEquals("50", transformed["NAXIS2"])
    }
}
