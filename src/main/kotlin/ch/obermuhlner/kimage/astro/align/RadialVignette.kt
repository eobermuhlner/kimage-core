package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.math.medianInplace
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Darkening of an image by the optics: `1 + quadratic * r^2 + quartic * r^4`.
 *
 * The distance r from the center of the vignette is 1 at half of the image diagonal.
 * [centerX] and [centerY] are relative to the image size: 0.5, 0.5 is the center of the image.
 */
data class RadialVignette(
    val centerX: Double,
    val centerY: Double,
    val quadratic: Double,
    val quartic: Double,
) {
    /** The part of the light that arrives at the pixel, 1.0 at the center of the vignette. */
    fun factor(x: Int, y: Int, width: Int, height: Int): Double =
        curve(squaredRadius((x + 0.5) / width, (y + 0.5) / height, centerX, centerY, width, height))

    private fun curve(r2: Double): Double = 1.0 + (quadratic + quartic * r2) * r2

    /** The smallest factor between the center and the farthest corner of an image of any shape. */
    fun minimumFactor(): Double {
        // no pixel is farther than the diagonal, which is r = 2; the farthest corner depends on the center
        val dx = max(abs(centerX), abs(1.0 - centerX))
        val dy = max(abs(centerY), abs(1.0 - centerY))
        val maxR2 = 4.0 * max(dx, dy) * max(dx, dy)
        return (0..100).minOf { curve(maxR2 * it / 100.0) }
    }
}

private fun squaredRadius(u: Double, v: Double, centerX: Double, centerY: Double, width: Int, height: Int): Double {
    val dx = (u - centerX) * width
    val dy = (v - centerY) * height
    return 4.0 * (dx * dx + dy * dy) / (width.toDouble() * width + height.toDouble() * height)
}

/**
 * Result of [fitRadialVignette].
 *
 * @property residual standard deviation of the flat from the radial curve, relative to the brightness of the flat
 * @property colorDifference largest relative difference between a color and the mean of all colors
 */
data class RadialVignetteFit(val vignette: RadialVignette, val residual: Double, val colorDifference: Double)

/**
 * Measures the [RadialVignette] of a master flat. One curve is fitted to the mean of all colors.
 *
 * The [offset] (master darkflat or bias) or otherwise the [blackLevel] is subtracted from the [flat] first.
 * With [bayerMosaic] the four positions of the 2x2 Bayer cell are separate colors.
 */
fun fitRadialVignette(flat: Image, offset: Image?, blackLevel: Double?, bayerMosaic: Boolean): RadialVignetteFit {
    val step = if (bayerMosaic) 2 else 1
    val tilesX = min(48, flat.width / (4 * step))
    val tilesY = min(48, flat.height / (4 * step))
    check(tilesX >= 5 && tilesY >= 5) { "The flat is too small to measure the vignette: ${flat.width} x ${flat.height}" }

    val planes = flat.channels.flatMap { channel ->
        val source = flat[channel]
        val dark = offset?.get(channel)
        (0 until step * step).map { position ->
            val tiles = DoubleArray(tilesX * tilesY) { tile ->
                val rows = tileRange(tile / tilesX, tilesY, flat.height, step, position / step)
                val cols = tileRange(tile % tilesX, tilesX, flat.width, step, position % step)
                val values = DoubleArray(rows.count() * cols.count())
                var index = 0
                for (row in rows) {
                    for (col in cols) {
                        values[index++] = source[row, col] - (dark?.get(row, col) ?: blackLevel ?: 0.0)
                    }
                }
                values.medianInplace()
            }
            val mean = tiles.average()
            check(mean > 1e-4) { "The flat contains no light after subtracting the bias or black level" }
            DoubleArray(tiles.size) { tiles[it] / mean }
        }
    }
    val brightness = DoubleArray(tilesX * tilesY) { tile -> planes.sumOf { it[tile] } / planes.size }
    val colorDifference = brightness.indices.maxOf { tile -> planes.maxOf { abs(it[tile] / brightness[tile] - 1.0) } }

    fun fitAt(centerX: Double, centerY: Double): CurveFit {
        val r2 = DoubleArray(brightness.size) {
            squaredRadius((it % tilesX + 0.5) / tilesX, (it / tilesX + 0.5) / tilesY, centerX, centerY, flat.width, flat.height)
        }
        return fitCurve(r2, brightness)
    }

    // pattern search: move to the best neighbour, halve the step if there is none
    var centerX = 0.5
    var centerY = 0.5
    var best = fitAt(centerX, centerY)
    var distance = 0.16
    while (distance > 0.0005) {
        val neighbours = listOf(-1, 0, 1).flatMap { dx -> listOf(-1, 0, 1).map { dy -> centerX + dx * distance to centerY + dy * distance } }
            .filter { (x, y) -> x in 0.0..1.0 && y in 0.0..1.0 }
        val (center, fit) = neighbours.map { it to fitAt(it.first, it.second) }.minBy { it.second.squaredError }
        if (fit.squaredError < best.squaredError) {
            centerX = center.first
            centerY = center.second
            best = fit
        } else {
            distance /= 2
        }
    }
    check(best.c0 > 0.0) { "The flat has no radial vignette" }
    return RadialVignetteFit(
        RadialVignette(centerX, centerY, best.c1 / best.c0, best.c2 / best.c0),
        sqrt(best.squaredError / brightness.size),
        colorDifference,
    )
}

private fun tileRange(tile: Int, tiles: Int, size: Int, step: Int, phase: Int): IntProgression {
    val cells = size / step
    return (tile * cells / tiles * step + phase) until ((tile + 1) * cells / tiles * step) step step
}

private class CurveFit(val c0: Double, val c1: Double, val c2: Double, val squaredError: Double)

/** Least squares fit of `c0 + c1 * r2 + c2 * r2^2`, with orthogonal polynomials that keep it well conditioned. */
private fun fitCurve(r2: DoubleArray, values: DoubleArray): CurveFit {
    val n = r2.size
    val mean = r2.average()
    val p1 = DoubleArray(n) { r2[it] - mean }
    val p1Norm = p1.sumOf { it * it }
    val square = DoubleArray(n) { p1[it] * p1[it] }
    val squareMean = square.average()
    val slope = square.indices.sumOf { square[it] * p1[it] } / p1Norm
    val p2 = DoubleArray(n) { square[it] - squareMean - slope * p1[it] }

    val a0 = values.average()
    val a1 = values.indices.sumOf { values[it] * p1[it] } / p1Norm
    val a2 = values.indices.sumOf { values[it] * p2[it] } / p2.sumOf { it * it }
    val error = values.indices.sumOf { val e = values[it] - a0 - a1 * p1[it] - a2 * p2[it]; e * e }

    // back to powers of r2: p1 = r2 - mean, p2 = p1^2 - slope * p1 - squareMean
    val linear = a1 - a2 * slope
    return CurveFit(
        c0 = a0 - a2 * squareMean - linear * mean + a2 * mean * mean,
        c1 = linear - 2 * a2 * mean,
        c2 = a2,
        squaredError = error,
    )
}
