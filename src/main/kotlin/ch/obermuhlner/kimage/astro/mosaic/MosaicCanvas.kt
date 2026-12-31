package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.platesolve.GnomonicProjection
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The size of a panel and where it lies on the sky. */
data class PanelFootprint(val name: String, val wcs: TanWcs, val width: Int, val height: Int)

/**
 * The common canvas of a mosaic.
 *
 * @property wcs the TAN WCS of the canvas: north up, east left
 * @property pixelScale degrees per canvas pixel
 * @property offsets for every panel the canvas position of the panel pixel (0, 0) (exact for panels with the orientation of the canvas)
 */
data class MosaicCanvas(
    val width: Int,
    val height: Int,
    val wcs: TanWcs,
    val pixelScale: Double,
    val offsets: Map<String, Pair<Double, Double>>,
)

/**
 * Places the [footprints] on one canvas.
 *
 * The canvas is a tangent plane at the center of all panels, north up (east left), with the median pixel scale of the panels
 * divided by [scale] (the `mosaic.outputScale`, 0.5 gives half the width and height).
 */
fun computeCanvas(footprints: List<PanelFootprint>, scale: Double): MosaicCanvas {
    require(footprints.isNotEmpty()) { "A mosaic needs at least one panel" }
    require(scale > 0.0) { "The output scale must be greater than 0" }

    val scales = footprints.map { it.wcs.pixelScale }.sorted()
    val median = if (scales.size % 2 == 1) scales[scales.size / 2] else (scales[scales.size / 2 - 1] + scales[scales.size / 2]) / 2
    val pixelScale = median / scale

    // the outline of every panel on the sky, along the edges of the pixels
    val outlines = footprints.map { footprint ->
        val w = footprint.width.toDouble()
        val h = footprint.height.toDouble()
        val points = mutableListOf<Pair<Double, Double>>()
        val steps = 8
        for (i in 0..steps) {
            val fx = -0.5 + w * i / steps
            val fy = -0.5 + h * i / steps
            points += Pair(fx, -0.5)
            points += Pair(fx, h - 0.5)
            points += Pair(-0.5, fy)
            points += Pair(w - 0.5, fy)
        }
        points.map { (x, y) -> footprint.wcs.pixelToSky(x, y) }
    }

    // center: mean direction of all outline points
    var sx = 0.0
    var sy = 0.0
    var sz = 0.0
    for ((ra, dec) in outlines.flatten()) {
        val r = Math.toRadians(ra)
        val d = Math.toRadians(dec)
        sx += cos(d) * cos(r)
        sy += cos(d) * sin(r)
        sz += sin(d)
    }
    val centerRa = (Math.toDegrees(atan2(sy, sx)) + 360.0) % 360.0
    val centerDec = Math.toDegrees(atan2(sz, hypot(sx, sy)))

    // canvas pixels relative to the center, north up and east left: CD = diag(-pixelScale, -pixelScale)
    fun toCanvas(ra: Double, dec: Double): Pair<Double, Double> {
        val (xi, eta) = GnomonicProjection.project(ra, dec, centerRa, centerDec)
        return Pair(-Math.toDegrees(xi) / pixelScale, -Math.toDegrees(eta) / pixelScale)
    }

    val projected = outlines.map { outline -> outline.map { (ra, dec) -> toCanvas(ra, dec) } }
    val minX = projected.minOf { points -> points.minOf { it.first } }
    val maxX = projected.maxOf { points -> points.maxOf { it.first } }
    val minY = projected.minOf { points -> points.minOf { it.second } }
    val maxY = projected.maxOf { points -> points.maxOf { it.second } }

    val epsilon = 0.05 // a fraction of a pixel more is not worth an extra row or column
    val width = ceil(maxX - minX - epsilon).toInt().coerceAtLeast(1)
    val height = ceil(maxY - minY - epsilon).toInt().coerceAtLeast(1)
    // pixel i covers [i - 0.5, i + 0.5], the left edge of the outline is at -0.5
    val shiftX = -0.5 - minX
    val shiftY = -0.5 - minY
    val wcs = TanWcs(centerRa, centerDec, shiftX, shiftY, -pixelScale, 0.0, 0.0, -pixelScale)

    val offsets = footprints.associate { footprint ->
        val (ra, dec) = footprint.wcs.pixelToSky(0.0, 0.0)
        val (x, y) = toCanvas(ra, dec)
        footprint.name to Pair(x + shiftX, y + shiftY)
    }
    return MosaicCanvas(width, height, wcs, pixelScale, offsets)
}
