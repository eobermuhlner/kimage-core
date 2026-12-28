package ch.obermuhlner.kimage.astro.annotate

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * A line of constant right ascension or declination, as pixel polylines.
 * The line is split into several segments where it leaves the projectable area.
 */
class GridLine(
    val kind: Kind,
    /** RA (0 to 360) or Dec (-90 to 90) in degrees. */
    val valueDegrees: Double,
    val segments: List<List<Pair<Double, Double>>>,
    /** Text for the line, e.g. `5h35m` or `-5°30′`, precise enough to tell neighbouring lines apart. */
    val label: String = "",
) {
    enum class Kind { Ra, Dec }
}

/** A label of a grid line at the place where the line crosses the border of the image. */
class BorderLabel(
    val side: Side,
    /** Pixel position along the border: x for [Side.Top] and [Side.Bottom], y for [Side.Left] and [Side.Right]. */
    val position: Double,
    val text: String,
    val kind: GridLine.Kind,
) {
    enum class Side { Left, Right, Top, Bottom }
}

/** Formats a right ascension in degrees as hours, minutes and seconds, as precise as the line [stepDegrees] needs. */
fun formatRightAscension(raDegrees: Double, stepDegrees: Double): String {
    val totalSeconds = Math.round(normalizeRa(raDegrees) / 15.0 * 3600.0) % 86400L
    val stepSeconds = max(1L, Math.round(stepDegrees / 15.0 * 3600.0))
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        stepSeconds % 3600L == 0L -> String.format(Locale.ROOT, "%dh", hours)
        stepSeconds % 60L == 0L -> String.format(Locale.ROOT, "%dh%02dm", hours, minutes)
        else -> String.format(Locale.ROOT, "%dh%02dm%02ds", hours, minutes, seconds)
    }
}

/** Formats a declination in degrees as degrees, arcminutes and arcseconds, as precise as the line [stepDegrees] needs. */
fun formatDeclination(decDegrees: Double, stepDegrees: Double): String {
    val totalArcSeconds = Math.round(abs(decDegrees) * 3600.0)
    val stepArcSeconds = max(1L, Math.round(stepDegrees * 3600.0))
    val sign = if (decDegrees < 0.0 && totalArcSeconds > 0L) "-" else "+"
    val degrees = totalArcSeconds / 3600
    val minutes = (totalArcSeconds % 3600) / 60
    val seconds = totalArcSeconds % 60
    return when {
        stepArcSeconds % 3600L == 0L -> String.format(Locale.ROOT, "%s%d°", sign, degrees)
        stepArcSeconds % 60L == 0L -> String.format(Locale.ROOT, "%s%d°%02d′", sign, degrees, minutes)
        else -> String.format(Locale.ROOT, "%s%d°%02d′%02d″", sign, degrees, minutes, seconds)
    }
}

/**
 * Finds the place where each grid line crosses the border of the image, one label per line.
 * Declination lines prefer the left border, right ascension lines the bottom border,
 * lines that do not cross the preferred border use the next possible one. Lines inside the image get no label.
 */
fun computeBorderLabels(grid: List<GridLine>, width: Int, height: Int): List<BorderLabel> {
    val w = width.toDouble()
    val h = height.toDouble()
    val labels = mutableListOf<BorderLabel>()
    for (line in grid) {
        val crossings = mutableMapOf<BorderLabel.Side, Double>()
        fun crossVertical(side: BorderLabel.Side, borderX: Double, p: Pair<Double, Double>, q: Pair<Double, Double>) {
            if (side in crossings || p.first == q.first) return
            if ((p.first - borderX) * (q.first - borderX) > 0.0) return
            val y = p.second + (borderX - p.first) / (q.first - p.first) * (q.second - p.second)
            if (y >= 0.0 && y <= h) crossings[side] = y
        }
        fun crossHorizontal(side: BorderLabel.Side, borderY: Double, p: Pair<Double, Double>, q: Pair<Double, Double>) {
            if (side in crossings || p.second == q.second) return
            if ((p.second - borderY) * (q.second - borderY) > 0.0) return
            val x = p.first + (borderY - p.second) / (q.second - p.second) * (q.first - p.first)
            if (x >= 0.0 && x <= w) crossings[side] = x
        }
        for (segment in line.segments) {
            for (i in 1 until segment.size) {
                val p = segment[i - 1]
                val q = segment[i]
                crossVertical(BorderLabel.Side.Left, 0.0, p, q)
                crossVertical(BorderLabel.Side.Right, w, p, q)
                crossHorizontal(BorderLabel.Side.Top, 0.0, p, q)
                crossHorizontal(BorderLabel.Side.Bottom, h, p, q)
            }
        }
        val preference = when (line.kind) {
            GridLine.Kind.Dec -> listOf(BorderLabel.Side.Left, BorderLabel.Side.Right, BorderLabel.Side.Top, BorderLabel.Side.Bottom)
            GridLine.Kind.Ra -> listOf(BorderLabel.Side.Bottom, BorderLabel.Side.Top, BorderLabel.Side.Left, BorderLabel.Side.Right)
        }
        val side = preference.firstOrNull { it in crossings } ?: continue
        labels.add(BorderLabel(side, crossings.getValue(side), line.label, line.kind))
    }
    return labels
}

internal val DEC_STEPS_ARCSEC = listOf(
    1.0, 2.0, 5.0, 10.0, 15.0, 30.0,
    60.0, 120.0, 300.0, 600.0, 900.0, 1800.0,
    3600.0, 7200.0, 18000.0, 36000.0, 54000.0, 108000.0,
)

private val RA_STEPS_SECONDS = listOf(
    1.0, 2.0, 5.0, 10.0, 15.0, 30.0,
    60.0, 120.0, 300.0, 600.0, 900.0, 1800.0,
    3600.0, 7200.0, 10800.0, 21600.0,
)

private const val TARGET_LINES = 5
private const val SAMPLES_PER_LINE = 200
private const val LATTICE = 24
private const val MAX_DEC = 89.9999

internal fun nearestStep(candidates: List<Double>, target: Double): Double {
    if (target <= 0.0) return candidates.first()
    return candidates.minByOrNull { abs(ln(it / target)) }!!
}

private fun normalizeRa(ra: Double): Double = ((ra % 360.0) + 360.0) % 360.0

private fun offsetRa(ra: Double, center: Double): Double {
    var d = normalizeRa(ra) - normalizeRa(center)
    if (d > 180.0) d -= 360.0
    if (d <= -180.0) d += 360.0
    return d
}

/**
 * Computes RA/Dec grid lines for an image with a TAN projection.
 *
 * The spacing is chosen automatically from the visible sky area (RA lines at "nice" steps in hours/minutes/seconds,
 * Dec lines at "nice" steps in degrees/arcminutes/arcseconds), unless [spacingDegrees] is greater than 0:
 * then the Dec lines use exactly this spacing and the RA lines the nearest nice step of about the same angular size.
 *
 * Only points that the projection can represent are returned, so lines never wrap around the far side of the sky.
 */
fun computeCoordinateGrid(
    converter: WCSConverter,
    width: Int,
    height: Int,
    spacingDegrees: Double = 0.0,
): List<GridLine> {
    val (centerRa, centerDec) = converter.convertXYToRADecTan(width / 2.0, height / 2.0)

    var decMin = Double.MAX_VALUE
    var decMax = -Double.MAX_VALUE
    var offsetMin = Double.MAX_VALUE
    var offsetMax = -Double.MAX_VALUE
    for (i in 0..LATTICE) {
        for (j in 0..LATTICE) {
            val (ra, dec) = converter.convertXYToRADecTan(width.toDouble() * i / LATTICE, height.toDouble() * j / LATTICE)
            decMin = min(decMin, dec)
            decMax = max(decMax, dec)
            val offset = offsetRa(ra, centerRa)
            offsetMin = min(offsetMin, offset)
            offsetMax = max(offsetMax, offset)
        }
    }

    fun isInsideImage(x: Double, y: Double) = x >= 0.0 && x <= width && y >= 0.0 && y <= height
    val northPoleInside = converter.convertRADecToXYOrNull(0.0, 90.0)?.let { isInsideImage(it.first, it.second) } ?: false
    val southPoleInside = converter.convertRADecToXYOrNull(0.0, -90.0)?.let { isInsideImage(it.first, it.second) } ?: false
    val poleInside = northPoleInside || southPoleInside
    if (northPoleInside) decMax = 90.0
    if (southPoleInside) decMin = -90.0

    val raStart: Double
    val raEnd: Double
    if (poleInside || offsetMax - offsetMin > 180.0) {
        raStart = 0.0
        raEnd = 360.0
    } else {
        raStart = centerRa + offsetMin
        raEnd = centerRa + offsetMax
    }

    val decStep = if (spacingDegrees > 0.0) {
        spacingDegrees
    } else {
        nearestStep(DEC_STEPS_ARCSEC, (decMax - decMin) * 3600.0 / TARGET_LINES) / 3600.0
    }
    val cosDec = max(cos(Math.toRadians(centerDec)), 0.01)
    val raTargetDegrees = if (spacingDegrees > 0.0) {
        spacingDegrees / cosDec
    } else {
        (raEnd - raStart) / TARGET_LINES
    }
    val raStep = nearestStep(RA_STEPS_SECONDS, raTargetDegrees / 15.0 * 3600.0) * 15.0 / 3600.0

    val decLow = max(decMin - 0.1 * (decMax - decMin), -MAX_DEC)
    val decHigh = min(decMax + 0.1 * (decMax - decMin), MAX_DEC)
    val raMargin = 0.1 * (raEnd - raStart)

    val limit = max(width, height).toDouble()
    fun trace(points: Sequence<Pair<Double, Double>>): List<List<Pair<Double, Double>>> {
        val segments = mutableListOf<List<Pair<Double, Double>>>()
        var current = mutableListOf<Pair<Double, Double>>()
        for ((ra, dec) in points) {
            val xy = converter.convertRADecToXYOrNull(ra, dec)
            val visible = xy != null && xy.first > -limit && xy.first < width + limit && xy.second > -limit && xy.second < height + limit
            if (visible) {
                current.add(xy!!)
            } else {
                if (current.size >= 2) segments.add(current)
                current = mutableListOf()
            }
        }
        if (current.size >= 2) segments.add(current)
        return segments
    }

    val lines = mutableListOf<GridLine>()

    val raCount = if (raEnd - raStart >= 360.0) floor(360.0 / raStep).toInt() else Int.MAX_VALUE
    var raIndex = floor(raStart / raStep).toLong()
    var raLines = 0
    while (raIndex * raStep <= raEnd && raLines < raCount) {
        val ra = raIndex * raStep
        if (ra >= raStart || raEnd - raStart >= 360.0) {
            val segments = trace((0..SAMPLES_PER_LINE).asSequence().map { i ->
                Pair(normalizeRa(ra), decLow + (decHigh - decLow) * i / SAMPLES_PER_LINE)
            })
            if (segments.isNotEmpty()) lines.add(GridLine(GridLine.Kind.Ra, normalizeRa(ra), segments, formatRightAscension(ra, raStep)))
            raLines++
        }
        raIndex++
    }

    var decIndex = ceil(decLow / decStep).toLong()
    while (decIndex * decStep <= decHigh) {
        val dec = decIndex * decStep
        val segments = trace((0..SAMPLES_PER_LINE).asSequence().map { i ->
            Pair(normalizeRa(raStart - raMargin + (raEnd - raStart + 2 * raMargin) * i / SAMPLES_PER_LINE), dec)
        })
        if (segments.isNotEmpty()) lines.add(GridLine(GridLine.Kind.Dec, dec, segments, formatDeclination(dec, decStep)))
        decIndex++
    }

    return lines
}
