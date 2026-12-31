package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.platesolve.GnomonicProjection
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A linear TAN (gnomonic) world coordinate system, in the pixels of a kimage image
 * (origin at the top left, pixels counted from 0, [crpix1] and [crpix2] in the same pixels).
 *
 * `(xi, eta) = CD * (x - crpix1, y - crpix2)` in degrees on the tangent plane at ([crval1], [crval2]).
 */
data class TanWcs(
    val crval1: Double,
    val crval2: Double,
    val crpix1: Double,
    val crpix2: Double,
    val cd11: Double,
    val cd12: Double,
    val cd21: Double,
    val cd22: Double,
) {
    val determinant: Double get() = cd11 * cd22 - cd12 * cd21

    /** Degrees per pixel (geometric mean of both axes). */
    val pixelScale: Double get() = sqrt(abs(determinant))

    /** Sky position (RA, Dec in degrees) of the pixel ([x], [y]). */
    fun pixelToSky(x: Double, y: Double): Pair<Double, Double> {
        val dx = x - crpix1
        val dy = y - crpix2
        val xi = Math.toRadians(cd11 * dx + cd12 * dy)
        val eta = Math.toRadians(cd21 * dx + cd22 * dy)
        return GnomonicProjection.unproject(xi, eta, crval1, crval2)
    }

    /** Pixel of the sky position, `null` if it is 90 degrees or more away from the reference point. */
    fun skyToPixel(ra: Double, dec: Double): Pair<Double, Double>? {
        val raRad = Math.toRadians(ra)
        val decRad = Math.toRadians(dec)
        val ra0 = Math.toRadians(crval1)
        val dec0 = Math.toRadians(crval2)
        val cosDistance = sin(decRad) * sin(dec0) + cos(decRad) * cos(dec0) * cos(raRad - ra0)
        if (cosDistance <= 1e-9) return null
        val (xi, eta) = GnomonicProjection.project(ra, dec, crval1, crval2)
        val xiDegrees = Math.toDegrees(xi)
        val etaDegrees = Math.toDegrees(eta)
        val det = determinant
        if (det == 0.0) return null
        val dx = (cd22 * xiDegrees - cd12 * etaDegrees) / det
        val dy = (-cd21 * xiDegrees + cd11 * etaDegrees) / det
        return Pair(crpix1 + dx, crpix2 + dy)
    }

    /** The WCS keywords (as written by the plate solvers) for an image of the given size. */
    fun toMap(width: Int, height: Int): Map<String, String> {
        val sign1 = if (determinant < 0.0) -1.0 else 1.0
        val cdelt1 = sign1 * sqrt(cd11 * cd11 + cd21 * cd21)
        val crota = atan2(cd21 / cdelt1, cd11 / cdelt1)
        val cdelt2 = -cd12 * sin(crota) + cd22 * cos(crota)
        return linkedMapOf(
            "NAXIS1" to width.toString(),
            "NAXIS2" to height.toString(),
            "CTYPE1" to "RA---TAN",
            "CTYPE2" to "DEC--TAN",
            "CRPIX1" to crpix1.toString(),
            "CRPIX2" to crpix2.toString(),
            "CRVAL1" to crval1.toString(),
            "CRVAL2" to crval2.toString(),
            "CDELT1" to cdelt1.toString(),
            "CDELT2" to cdelt2.toString(),
            "CROTA1" to Math.toDegrees(crota).toString(),
            "CROTA2" to Math.toDegrees(crota).toString(),
            "CD1_1" to cd11.toString(),
            "CD1_2" to cd12.toString(),
            "CD2_1" to cd21.toString(),
            "CD2_2" to cd22.toString(),
        )
    }

    companion object {
        /** Reads the keywords of a plate solve, `null` if they are incomplete (no reference point, scale or rotation). */
        fun fromMap(wcs: Map<String, String>): TanWcs? {
            fun number(key: String) = wcs[key]?.toDoubleOrNull()
            val crval1 = number("CRVAL1") ?: return null
            val crval2 = number("CRVAL2") ?: return null
            val crpix1 = number("CRPIX1") ?: return null
            val crpix2 = number("CRPIX2") ?: return null
            val cd11 = number("CD1_1")
            val cd12 = number("CD1_2")
            val cd21 = number("CD2_1")
            val cd22 = number("CD2_2")
            if (cd11 != null && cd12 != null && cd21 != null && cd22 != null) {
                return TanWcs(crval1, crval2, crpix1, crpix2, cd11, cd12, cd21, cd22)
            }
            val cdelt1 = number("CDELT1") ?: return null
            val cdelt2 = number("CDELT2") ?: return null
            val crota = Math.toRadians(number("CROTA2") ?: number("CROTA1") ?: 0.0)
            return TanWcs(crval1, crval2, crpix1, crpix2, cdelt1 * cos(crota), -cdelt2 * sin(crota), cdelt1 * sin(crota), cdelt2 * cos(crota))
        }
    }
}
