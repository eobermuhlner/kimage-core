package ch.obermuhlner.kimage.astro.annotate

import java.util.Locale
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** An angular scale bar: its true angle on the sky, its length in pixels and the text to show. */
class ScaleBar(
    val lengthDegrees: Double,
    val lengthPixels: Double,
    val label: String,
)

/** Fraction of the image width that the automatic scale bar should cover. */
private const val TARGET_WIDTH_FRACTION = 0.2

/** Largest fraction of the image width a scale bar may cover. */
private const val MAX_WIDTH_FRACTION = 0.9

/**
 * Computes a scale bar for a plate solved image.
 *
 * The pixel scale is measured on the sky at the center of the image (so it is independent of the rotation).
 * The bar has a round length that covers about a fifth of the image width, unless [lengthDegrees] is greater than 0.
 * Returns `null` if the plate solution is unusable or the bar would not fit into the image.
 */
fun computeScaleBar(converter: WCSConverter, width: Int, height: Int, lengthDegrees: Double = 0.0): ScaleBar? {
    val cx = width / 2.0
    val cy = height / 2.0
    val span = min(100.0, width / 2.0)
    val (ra1, dec1) = converter.convertXYToRADecTan(cx - span / 2, cy)
    val (ra2, dec2) = converter.convertXYToRADecTan(cx + span / 2, cy)
    val degreesPerPixel = angularSeparationDegrees(ra1, dec1, ra2, dec2) / span
    if (!degreesPerPixel.isFinite() || degreesPerPixel <= 0.0) return null

    val length = if (lengthDegrees > 0.0) {
        lengthDegrees
    } else {
        nearestStep(DEC_STEPS_ARCSEC, width * TARGET_WIDTH_FRACTION * degreesPerPixel * 3600.0) / 3600.0
    }
    val lengthPixels = length / degreesPerPixel
    if (lengthPixels > width * MAX_WIDTH_FRACTION) return null

    return ScaleBar(length, lengthPixels, formatAngle(length))
}

/** Angle between two sky positions (degrees). */
private fun angularSeparationDegrees(ra1: Double, dec1: Double, ra2: Double, dec2: Double): Double {
    val d1 = Math.toRadians(dec1)
    val d2 = Math.toRadians(dec2)
    val cosine = sin(d1) * sin(d2) + cos(d1) * cos(d2) * cos(Math.toRadians(ra1 - ra2))
    return Math.toDegrees(acos(cosine.coerceIn(-1.0, 1.0)))
}

/** Formats an angle in the largest whole unit: degrees, arcminutes or arcseconds. */
fun formatAngle(degrees: Double): String {
    val arcSeconds = Math.round(degrees * 3600.0)
    return when {
        arcSeconds % 3600L == 0L -> String.format(Locale.ROOT, "%d°", arcSeconds / 3600)
        arcSeconds % 60L == 0L -> String.format(Locale.ROOT, "%d′", arcSeconds / 60)
        else -> String.format(Locale.ROOT, "%d″", arcSeconds)
    }
}
