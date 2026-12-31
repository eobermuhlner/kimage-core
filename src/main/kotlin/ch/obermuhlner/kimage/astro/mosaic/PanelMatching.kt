package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.core.math.sigmaClip
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * One channel of a panel on the canvas: the rectangle `x0 until x0 + width`, `y0 until y0 + height` of the canvas,
 * with the [valid] mask of the pixels that have data.
 */
class MatchPanel(
    val x0: Int,
    val y0: Int,
    val width: Int,
    val height: Int,
    val data: FloatArray,
    val valid: BooleanArray,
)

/**
 * Corrects a panel value `v` at the canvas pixel (x, y) to `gain * v + offset + planeX * nx + planeY * ny`,
 * where (nx, ny) are the [planeCoordinates] of the pixel.
 */
data class PanelCorrection(
    val gain: Double = 1.0,
    val offset: Double = 0.0,
    val planeX: Double = 0.0,
    val planeY: Double = 0.0,
) {
    val isIdentity: Boolean get() = gain == 1.0 && offset == 0.0 && planeX == 0.0 && planeY == 0.0

    fun apply(value: Double, x: Int, y: Int, canvasWidth: Int, canvasHeight: Int): Double {
        if (planeX == 0.0 && planeY == 0.0) return gain * value + offset
        val (nx, ny) = planeCoordinates(x, y, canvasWidth, canvasHeight)
        return gain * value + offset + planeX * nx + planeY * ny
    }
}

/** Canvas pixel to the coordinates of the background plane, centered on the canvas and about -0.5 to 0.5 along the longer side. */
fun planeCoordinates(x: Int, y: Int, canvasWidth: Int, canvasHeight: Int): Pair<Double, Double> {
    val size = max(canvasWidth, canvasHeight).toDouble()
    return Pair((x - canvasWidth / 2.0) / size, (y - canvasHeight / 2.0) / size)
}

/**
 * The [corrections] of all panels (in the order of the input), the index of the fixed [anchor] panel and the
 * root mean square [residuals] of the overlaps of every panel with its neighbours after the correction (`NaN` without neighbours).
 */
class PanelMatching(
    val corrections: List<PanelCorrection>,
    val anchor: Int,
    val residuals: List<Double>,
)

private class OverlapSamples(val i: Int, val j: Int, val x: IntArray, val y: IntArray, val vi: DoubleArray, val vj: DoubleArray) {
    val size: Int get() = x.size
}

private const val MAX_SAMPLES_PER_OVERLAP = 4000
private const val MIN_SAMPLES_PER_OVERLAP = 50
private const val CLIP_KAPPA = 2.5

/**
 * Matches the panels to each other: a global least-squares fit of the gain ([normalizeScale]) and the offset or
 * plane ([matchBackground]) of every panel, so that the overlaps of neighbouring panels agree.
 *
 * The overlaps are sampled and sigma-clipped (stars that are only in one panel, or are shifted, are outliers).
 * The anchor panel closest to the canvas center is not changed; a panel without overlap is not corrected.
 */
fun matchPanels(
    panels: List<MatchPanel>,
    canvasWidth: Int,
    canvasHeight: Int,
    normalizeScale: Boolean,
    matchBackground: MatchBackground,
): PanelMatching {
    val identity = List(panels.size) { PanelCorrection() }
    if (panels.isEmpty()) return PanelMatching(identity, -1, emptyList())

    val anchor = panels.indices.minByOrNull { index ->
        val p = panels[index]
        val dx = p.x0 + p.width / 2.0 - canvasWidth / 2.0
        val dy = p.y0 + p.height / 2.0 - canvasHeight / 2.0
        dx * dx + dy * dy
    }!!

    val useGain = normalizeScale
    val useOffset = matchBackground != MatchBackground.None
    val usePlane = matchBackground == MatchBackground.Plane
    if (panels.size < 2 || (!useGain && !useOffset)) {
        return PanelMatching(identity, anchor, List(panels.size) { Double.NaN })
    }

    val overlaps = mutableListOf<OverlapSamples>()
    for (i in panels.indices) {
        for (j in i + 1 until panels.size) {
            sampleOverlap(panels[i], panels[j], i, j)?.let { overlaps += clipDifferences(it) }
        }
    }

    // parameters of the panels, the anchor has none
    val parametersPerPanel = (if (useGain) 1 else 0) + (if (useOffset) 1 else 0) + (if (usePlane) 2 else 0)
    val firstParameter = IntArray(panels.size) { -1 }
    var parameterCount = 0
    for (index in panels.indices) {
        if (index == anchor) continue
        firstParameter[index] = parameterCount
        parameterCount += parametersPerPanel
    }

    fun correctionOf(index: Int, solution: DoubleArray): PanelCorrection {
        val first = firstParameter[index]
        if (first < 0) return PanelCorrection()
        var p = first
        val gain = if (useGain) 1.0 + solution[p++] else 1.0
        val offset = if (useOffset) solution[p++] else 0.0
        val planeX = if (usePlane) solution[p++] else 0.0
        val planeY = if (usePlane) solution[p++] else 0.0
        return PanelCorrection(gain, offset, planeX, planeY)
    }

    /** Solves the least squares of the samples where [keep] is true. */
    fun solve(keep: List<BooleanArray>): DoubleArray {
        val normal = Array(parameterCount) { DoubleArray(parameterCount) }
        val rhs = DoubleArray(parameterCount)
        val indices = IntArray(parametersPerPanel * 2)
        val coefficients = DoubleArray(parametersPerPanel * 2)
        for ((o, overlap) in overlaps.withIndex()) {
            val weight = 1.0 / overlap.size // every overlap counts the same, whatever its size
            for (s in 0 until overlap.size) {
                if (!keep[o][s]) continue
                val (nx, ny) = planeCoordinates(overlap.x[s], overlap.y[s], canvasWidth, canvasHeight)
                var n = 0
                for ((panel, sign, value) in listOf(Triple(overlap.i, 1.0, overlap.vi[s]), Triple(overlap.j, -1.0, overlap.vj[s]))) {
                    val first = firstParameter[panel]
                    if (first < 0) continue
                    var p = first
                    if (useGain) { indices[n] = p++; coefficients[n++] = sign * value }
                    if (useOffset) { indices[n] = p++; coefficients[n++] = sign }
                    if (usePlane) {
                        indices[n] = p++; coefficients[n++] = sign * nx
                        indices[n] = p++; coefficients[n++] = sign * ny
                    }
                }
                val target = overlap.vj[s] - overlap.vi[s]
                for (a in 0 until n) {
                    rhs[indices[a]] += weight * coefficients[a] * target
                    for (b in 0 until n) {
                        normal[indices[a]][indices[b]] += weight * coefficients[a] * coefficients[b]
                    }
                }
            }
        }
        // a small ridge keeps panels without overlap (and groups not connected to the anchor) at the identity
        var trace = 0.0
        for (p in 0 until parameterCount) trace += normal[p][p]
        val ridge = 1e-8 * max(1e-3, if (parameterCount > 0) trace / parameterCount else 0.0)
        for (p in 0 until parameterCount) normal[p][p] += ridge
        return solveLinearSystem(normal, rhs)
    }

    var solution = DoubleArray(parameterCount)
    if (parameterCount > 0 && overlaps.isNotEmpty()) {
        solution = solve(overlaps.map { BooleanArray(it.size) { true } })
        // clip the samples that do not fit the solution (stars) and fit again
        val keep = overlaps.map { overlap ->
            val residuals = DoubleArray(overlap.size) { s -> residual(overlap, s, solution, ::correctionOf, canvasWidth, canvasHeight) }
            keepWithinClip(residuals)
        }
        solution = solve(keep)
    }

    val corrections = panels.indices.map { correctionOf(it, solution) }

    val squares = DoubleArray(panels.size)
    val counts = IntArray(panels.size)
    for (overlap in overlaps) {
        val ci = corrections[overlap.i]
        val cj = corrections[overlap.j]
        val residuals = DoubleArray(overlap.size) { s ->
            ci.apply(overlap.vi[s], overlap.x[s], overlap.y[s], canvasWidth, canvasHeight) - cj.apply(overlap.vj[s], overlap.x[s], overlap.y[s], canvasWidth, canvasHeight)
        }
        val keep = keepWithinClip(residuals)
        for (s in residuals.indices) {
            if (!keep[s]) continue
            squares[overlap.i] += residuals[s] * residuals[s]; counts[overlap.i]++
            squares[overlap.j] += residuals[s] * residuals[s]; counts[overlap.j]++
        }
    }
    val residuals = panels.indices.map { if (counts[it] > 0) sqrt(squares[it] / counts[it]) else Double.NaN }
    return PanelMatching(corrections, anchor, residuals)
}

private fun residual(
    overlap: OverlapSamples,
    s: Int,
    solution: DoubleArray,
    correctionOf: (Int, DoubleArray) -> PanelCorrection,
    canvasWidth: Int,
    canvasHeight: Int,
): Double {
    val ci = correctionOf(overlap.i, solution)
    val cj = correctionOf(overlap.j, solution)
    return ci.apply(overlap.vi[s], overlap.x[s], overlap.y[s], canvasWidth, canvasHeight) - cj.apply(overlap.vj[s], overlap.x[s], overlap.y[s], canvasWidth, canvasHeight)
}

/** The valid pixels that both panels have, sampled on a regular grid, `null` if there are too few. */
private fun sampleOverlap(a: MatchPanel, b: MatchPanel, i: Int, j: Int): OverlapSamples? {
    val x0 = max(a.x0, b.x0)
    val x1 = min(a.x0 + a.width, b.x0 + b.width)
    val y0 = max(a.y0, b.y0)
    val y1 = min(a.y0 + a.height, b.y0 + b.height)
    if (x0 >= x1 || y0 >= y1) return null

    val step = max(1, ceil(sqrt((x1 - x0).toDouble() * (y1 - y0) / MAX_SAMPLES_PER_OVERLAP)).toInt())
    val xs = ArrayList<Int>()
    val ys = ArrayList<Int>()
    val vis = ArrayList<Double>()
    val vjs = ArrayList<Double>()
    var y = y0
    while (y < y1) {
        var x = x0
        while (x < x1) {
            val ia = (y - a.y0) * a.width + (x - a.x0)
            val ib = (y - b.y0) * b.width + (x - b.x0)
            if (a.valid[ia] && b.valid[ib]) {
                xs += x; ys += y; vis += a.data[ia].toDouble(); vjs += b.data[ib].toDouble()
            }
            x += step
        }
        y += step
    }
    if (xs.size < MIN_SAMPLES_PER_OVERLAP) return null
    return OverlapSamples(i, j, xs.toIntArray(), ys.toIntArray(), vis.toDoubleArray(), vjs.toDoubleArray())
}

/** Drops the samples whose difference between the two panels is an outlier (stars), by sigma clipping. */
private fun clipDifferences(overlap: OverlapSamples): OverlapSamples {
    val differences = DoubleArray(overlap.size) { overlap.vi[it] - overlap.vj[it] }
    val keep = keepWithinClip(differences)
    val indices = (0 until overlap.size).filter { keep[it] }
    if (indices.size < MIN_SAMPLES_PER_OVERLAP) return overlap
    return OverlapSamples(
        overlap.i, overlap.j,
        IntArray(indices.size) { overlap.x[indices[it]] }, IntArray(indices.size) { overlap.y[indices[it]] },
        DoubleArray(indices.size) { overlap.vi[indices[it]] }, DoubleArray(indices.size) { overlap.vj[indices[it]] },
    )
}

/** True for the [values] that survive sigma clipping with `core.math`. */
private fun keepWithinClip(values: DoubleArray): BooleanArray {
    if (values.isEmpty()) return BooleanArray(0)
    val clipped = values.sigmaClip(kappa = CLIP_KAPPA, iterations = 5)
    if (clipped.isEmpty()) return BooleanArray(values.size) { true }
    var low = Double.MAX_VALUE
    var high = -Double.MAX_VALUE
    for (v in clipped) { low = min(low, v); high = max(high, v) }
    return BooleanArray(values.size) { values[it] in low..high }
}

/** Gaussian elimination with partial pivoting, a singular pivot gives 0 for that unknown. */
private fun solveLinearSystem(matrix: Array<DoubleArray>, rhs: DoubleArray): DoubleArray {
    val n = rhs.size
    val a = Array(n) { matrix[it].copyOf() }
    val b = rhs.copyOf()
    for (column in 0 until n) {
        var pivot = column
        for (row in column + 1 until n) if (abs(a[row][column]) > abs(a[pivot][column])) pivot = row
        if (abs(a[pivot][column]) < 1e-300) continue
        if (pivot != column) {
            val t = a[pivot]; a[pivot] = a[column]; a[column] = t
            val tb = b[pivot]; b[pivot] = b[column]; b[column] = tb
        }
        for (row in column + 1 until n) {
            val f = a[row][column] / a[column][column]
            if (f == 0.0) continue
            for (k in column until n) a[row][k] -= f * a[column][k]
            b[row] -= f * b[column]
        }
    }
    val x = DoubleArray(n)
    for (row in n - 1 downTo 0) {
        if (abs(a[row][row]) < 1e-300) continue
        var sum = b[row]
        for (k in row + 1 until n) sum -= a[row][k] * x[k]
        x[row] = sum / a[row][row]
    }
    return x
}
