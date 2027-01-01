package ch.obermuhlner.kimage.astro.background

import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.image.mask.COVERED_THRESHOLD
import ch.obermuhlner.kimage.core.math.medianInplace
import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Removes a background gradient by fitting a polynomial surface to sky samples, separately for every channel.
 *
 * Every sample is the median of a box around a sample point, which ignores small stars.
 * Samples that deviate too much from the fitted surface (large stars, nebulae, galaxies) are excluded
 * and the surface is fitted again, until the set of samples does not change anymore.
 *
 * @param degree highest total degree of the polynomial, 1 to 6
 * @param sampleGrid number of sample points horizontally and vertically
 * @param sampleRadius radius of the sample boxes in pixels
 * @param kappa samples further from the surface than [kappa] standard deviations are excluded
 * @param offset background brightness of the result
 * @param samplePoints sample points to use instead of the grid
 * @param mask coverage mask: sample points in the uncovered area are dropped and the samples are measured on covered pixels only
 */
fun Image.removePolynomialBackground(
    degree: Int = 2,
    sampleGrid: Int = 16,
    sampleRadius: Int = 20,
    kappa: Double = 2.0,
    offset: Double = 0.01,
    samplePoints: List<PointXY>? = null,
    mask: Matrix? = null,
): Image {
    require(degree in 1..6) { "degree must be between 1 and 6: $degree" }
    val allPoints = samplePoints ?: (0 until sampleGrid).flatMap { row ->
        (0 until sampleGrid).map { col ->
            PointXY(((col + 0.5) * width / sampleGrid).toInt(), ((row + 0.5) * height / sampleGrid).toInt())
        }
    }
    val points = if (mask == null) allPoints else allPoints.filter {
        it.x in 0 until width && it.y in 0 until height && mask[it.y, it.x] > COVERED_THRESHOLD
    }
    val exponents = (0..degree).flatMap { total -> (0..total).map { i -> i to total - i } }
    // a polynomial of this degree needs samples at more than 'degree' different positions in both directions
    require(points.size >= exponents.size && points.map { it.x }.distinct().size > degree && points.map { it.y }.distinct().size > degree) {
        "Not enough sample points for a polynomial of degree $degree: ${points.size}"
    }

    // coordinates from -1 to 1 keep the equations well conditioned
    fun normalize(value: Int, size: Int) = if (size <= 1) 0.0 else 2.0 * value / (size - 1) - 1.0

    fun terms(x: Int, y: Int): DoubleArray {
        val xPowers = DoubleArray(degree + 1) { 1.0 }
        val yPowers = DoubleArray(degree + 1) { 1.0 }
        for (i in 1..degree) {
            xPowers[i] = xPowers[i - 1] * normalize(x, width)
            yPowers[i] = yPowers[i - 1] * normalize(y, height)
        }
        return DoubleArray(exponents.size) { xPowers[exponents[it].first] * yPowers[exponents[it].second] }
    }

    val pointTerms = points.map { terms(it.x, it.y) }
    val result = MatrixImage(width, height, channels) { channel, _, _ -> this[channel].copy() }

    for (channel in channels) {
        val source = this[channel]
        val samples = DoubleArray(points.size) { index ->
            val point = points[index]
            val values = mutableListOf<Double>()
            for (y in max(0, point.y - sampleRadius)..min(height - 1, point.y + sampleRadius)) {
                for (x in max(0, point.x - sampleRadius)..min(width - 1, point.x + sampleRadius)) {
                    if (mask == null || mask[y, x] > COVERED_THRESHOLD) values.add(source[y, x])
                }
            }
            values.toDoubleArray().medianInplace()
        }

        val coefficients = checkNotNull(fitWithRejection(pointTerms, samples, kappa)) { "Cannot fit a polynomial to the sample points" }

        val target = result[channel]
        for (y in 0 until height) {
            for (x in 0 until width) {
                target[y, x] = source[y, x] - evaluate(coefficients, terms(x, y)) + offset
            }
        }
    }
    return result
}

private fun evaluate(coefficients: DoubleArray, terms: DoubleArray): Double {
    var sum = 0.0
    for (i in coefficients.indices) {
        sum += coefficients[i] * terms[i]
    }
    return sum
}

/**
 * Fits the coefficients of the [terms] to the [samples], ignoring samples further than [kappa] standard deviations from the fit.
 * Returns null if the samples do not determine the coefficients.
 */
internal fun fitWithRejection(terms: List<DoubleArray>, samples: DoubleArray, kappa: Double, maxIterations: Int = 20): DoubleArray? {
    var used = samples.indices.toList()
    var coefficients = fitLeastSquares(terms, samples, used) ?: return null
    for (iteration in 0 until maxIterations) {
        val residuals = DoubleArray(samples.size) { samples[it] - evaluate(coefficients, terms[it]) }
        // median absolute deviation: not influenced by the outliers that should be rejected
        val sigma = max(1.4826 * DoubleArray(used.size) { abs(residuals[used[it]]) }.medianInplace(), 1e-6)
        val next = samples.indices.filter { abs(residuals[it]) <= kappa * sigma }
        if (next == used || next.size < coefficients.size) break
        coefficients = fitLeastSquares(terms, samples, next) ?: break
        used = next
    }
    return coefficients
}

/** Solves the normal equations; returns null if the samples do not determine the polynomial. */
private fun fitLeastSquares(terms: List<DoubleArray>, samples: DoubleArray, used: List<Int>): DoubleArray? {
    val n = terms[0].size
    val matrix = Array(n) { DoubleArray(n + 1) }
    for (index in used) {
        val t = terms[index]
        for (row in 0 until n) {
            for (col in 0 until n) {
                matrix[row][col] += t[row] * t[col]
            }
            matrix[row][n] += t[row] * samples[index]
        }
    }

    // Gaussian elimination with partial pivoting
    for (col in 0 until n) {
        val pivot = (col until n).maxBy { abs(matrix[it][col]) }
        if (abs(matrix[pivot][col]) < 1e-10) return null
        matrix[col] = matrix[pivot].also { matrix[pivot] = matrix[col] }
        for (row in col + 1 until n) {
            val factor = matrix[row][col] / matrix[col][col]
            for (i in col..n) {
                matrix[row][i] -= factor * matrix[col][i]
            }
        }
    }
    val result = DoubleArray(n)
    for (row in n - 1 downTo 0) {
        var value = matrix[row][n]
        for (col in row + 1 until n) {
            value -= matrix[row][col] * result[col]
        }
        result[row] = value / matrix[row][row]
    }
    return result
}
