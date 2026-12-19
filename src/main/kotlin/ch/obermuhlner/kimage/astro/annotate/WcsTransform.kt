package ch.obermuhlner.kimage.astro.annotate

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Affine mapping of pixel coordinates from an old image to a new image:
 * `x' = a*x + b*y + c`, `y' = d*x + e*y + f`.
 *
 * Used to keep a plate solve (WCS) valid when the image geometry changes (crop, rotate, scale, drizzle).
 */
data class PixelTransform(
    val a: Double,
    val b: Double,
    val c: Double,
    val d: Double,
    val e: Double,
    val f: Double,
) {
    fun apply(x: Double, y: Double): Pair<Double, Double> =
        Pair(a * x + b * y + c, d * x + e * y + f)

    /** Returns the transform that first applies this transform and then [next]. */
    fun then(next: PixelTransform): PixelTransform = PixelTransform(
        next.a * a + next.b * d,
        next.a * b + next.b * e,
        next.a * c + next.b * f + next.c,
        next.d * a + next.e * d,
        next.d * b + next.e * e,
        next.d * c + next.e * f + next.f,
    )

    companion object {
        val IDENTITY = PixelTransform(1.0, 0.0, 0.0, 0.0, 1.0, 0.0)

        fun translate(dx: Double, dy: Double) = PixelTransform(1.0, 0.0, dx, 0.0, 1.0, dy)

        fun scale(sx: Double, sy: Double) = PixelTransform(sx, 0.0, 0.0, 0.0, sy, 0.0)

        /** Matches `Image.rotateRight()`: `x' = height - 1 - y`, `y' = x`. */
        fun rotateRight(height: Int) = PixelTransform(0.0, -1.0, height - 1.0, 1.0, 0.0, 0.0)

        /** Matches `Image.rotateLeft()`: `x' = y`, `y' = width - 1 - x`. */
        fun rotateLeft(width: Int) = PixelTransform(0.0, 1.0, 0.0, -1.0, 0.0, width - 1.0)

        fun rotate180(width: Int, height: Int) = PixelTransform(-1.0, 0.0, width - 1.0, 0.0, -1.0, height - 1.0)

        /**
         * Rotation by [angleDegrees] around the image center `(width/2, height/2)`,
         * matching `applyTransformationToImage` with the matrix `[[cos, -sin], [sin, cos]]`.
         */
        fun rotateAroundCenter(angleDegrees: Double, width: Int, height: Int): PixelTransform {
            val angle = Math.toRadians(angleDegrees)
            val cosA = cos(angle)
            val sinA = sin(angle)
            val centerX = width / 2.0
            val centerY = height / 2.0
            return translate(-centerX, -centerY)
                .then(PixelTransform(cosA, -sinA, 0.0, sinA, cosA, 0.0))
                .then(translate(centerX, centerY))
        }
    }
}

/**
 * Returns a copy of this WCS (FITS keywords) that describes the image after its pixels were moved by [transform].
 *
 * `CRPIX` is mapped by the transform and the `CD` matrix is multiplied by the inverse of its linear part,
 * so every sky position maps to the transformed pixel position. `CDELT`/`CROTA` are recomputed from the new `CD` matrix.
 * `NAXIS1`/`NAXIS2` are updated if present and the new size is given.
 */
fun Map<String, String>.transformPixels(transform: PixelTransform, newWidth: Int? = null, newHeight: Int? = null): Map<String, String> {
    val result = this.toMutableMap()

    val crpix1 = this["CRPIX1"]?.toDoubleOrNull()
    val crpix2 = this["CRPIX2"]?.toDoubleOrNull()
    if (crpix1 != null && crpix2 != null) {
        val (newCrpix1, newCrpix2) = transform.apply(crpix1, crpix2)
        result["CRPIX1"] = newCrpix1.toString()
        result["CRPIX2"] = newCrpix2.toString()
    }

    val cdelt1 = this["CDELT1"]?.toDoubleOrNull()
    val cdelt2 = this["CDELT2"]?.toDoubleOrNull()
    val crota = (this["CROTA2"] ?: this["CROTA1"])?.toDoubleOrNull() ?: 0.0
    val cd = cdMatrix(this, cdelt1, cdelt2, crota)
    if (cd != null) {
        val (cd11, cd12, cd21, cd22) = cd
        val det = transform.a * transform.e - transform.b * transform.d
        val inv11 = transform.e / det
        val inv12 = -transform.b / det
        val inv21 = -transform.d / det
        val inv22 = transform.a / det
        val newCd11 = cd11 * inv11 + cd12 * inv21
        val newCd12 = cd11 * inv12 + cd12 * inv22
        val newCd21 = cd21 * inv11 + cd22 * inv21
        val newCd22 = cd21 * inv12 + cd22 * inv22
        result["CD1_1"] = newCd11.toString()
        result["CD1_2"] = newCd12.toString()
        result["CD2_1"] = newCd21.toString()
        result["CD2_2"] = newCd22.toString()

        // Decompose CD = R(crota) * diag(cdelt1, cdelt2), keeping the signs of the original CDELT values
        val sign1 = when {
            cdelt1 != null && cdelt1 != 0.0 -> sign(cdelt1)
            newCd11 * newCd22 - newCd12 * newCd21 < 0.0 -> -1.0 // usual sky orientation: RA increases to the left
            else -> 1.0
        }
        val newCdelt1 = sign1 * sqrt(newCd11 * newCd11 + newCd21 * newCd21)
        val newCrotaRadians = atan2(newCd21 / newCdelt1, newCd11 / newCdelt1)
        val newCdelt2 = -newCd12 * sin(newCrotaRadians) + newCd22 * cos(newCrotaRadians)
        val newCrota = Math.toDegrees(newCrotaRadians)
        result["CDELT1"] = newCdelt1.toString()
        result["CDELT2"] = newCdelt2.toString()
        result["CROTA1"] = newCrota.toString()
        result["CROTA2"] = newCrota.toString()
    }

    if (newWidth != null && containsKey("NAXIS1")) result["NAXIS1"] = newWidth.toString()
    if (newHeight != null && containsKey("NAXIS2")) result["NAXIS2"] = newHeight.toString()

    return result
}

private fun cdMatrix(wcs: Map<String, String>, cdelt1: Double?, cdelt2: Double?, crotaDegrees: Double): List<Double>? {
    val cd11 = wcs["CD1_1"]?.toDoubleOrNull()
    val cd12 = wcs["CD1_2"]?.toDoubleOrNull()
    val cd21 = wcs["CD2_1"]?.toDoubleOrNull()
    val cd22 = wcs["CD2_2"]?.toDoubleOrNull()
    if (cd11 != null && cd12 != null && cd21 != null && cd22 != null) {
        return listOf(cd11, cd12, cd21, cd22)
    }
    if (cdelt1 == null || cdelt2 == null) return null
    val crota = Math.toRadians(crotaDegrees)
    return listOf(
        cdelt1 * cos(crota),
        -cdelt2 * sin(crota),
        cdelt1 * sin(crota),
        cdelt2 * cos(crota),
    )
}
