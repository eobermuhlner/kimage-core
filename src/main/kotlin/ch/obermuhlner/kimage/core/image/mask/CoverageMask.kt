package ch.obermuhlner.kimage.core.image.mask

import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix

/** A coverage mask is a [Matrix] with the rows and columns of the image: values above this threshold are covered (have data). */
const val COVERED_THRESHOLD = 0.5

/**
 * Width in pixels of the band at the edge of the covered area that is set back to black at the end,
 * so that the interpolation edge of the stitched panels is hidden.
 */
const val COVERAGE_EDGE_ERODE_PIXELS = 2

private const val MEDIAN_SAMPLES = 200_000

/**
 * Returns a binary (0 or 1) copy of [mask] where every covered pixel within [pixels] pixels (square neighbourhood)
 * of an uncovered pixel is uncovered too. The border of the image is not an edge.
 */
fun erodeMask(mask: Matrix, pixels: Int): Matrix {
    require(pixels >= 0) { "The erosion width must not be negative: $pixels" }
    val rows = mask.rows
    val cols = mask.cols
    var current = FloatArray(rows * cols) { if (mask[it] > COVERED_THRESHOLD) 1f else 0f }
    repeat(pixels) {
        // separable 3x3 minimum, applied once per pixel of width
        val horizontal = current.copyOf()
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c
            if (current[i] == 0f || (c > 0 && current[i - 1] == 0f) || (c < cols - 1 && current[i + 1] == 0f)) horizontal[i] = 0f
        }
        val vertical = horizontal.copyOf()
        for (r in 0 until rows) for (c in 0 until cols) {
            val i = r * cols + c
            if (horizontal[i] == 0f || (r > 0 && horizontal[i - cols] == 0f) || (r < rows - 1 && horizontal[i + cols] == 0f)) vertical[i] = 0f
        }
        current = vertical
    }
    val result = FloatMatrix(rows, cols)
    for (i in current.indices) result[i] = current[i].toDouble()
    return result
}

/** Derives a coverage mask from [image]: a pixel is uncovered if it is exactly 0 in all channels. */
fun deriveCoverageMask(image: Image): Matrix {
    val mask = FloatMatrix(image.height, image.width)
    for (index in 0 until image.height * image.width) {
        if (image.channels.any { image[it][index] != 0.0 }) mask[index] = 1.0
    }
    return mask
}

/**
 * Returns a copy of [image] where the pixels that are not covered by [mask] are set to exactly 0 in every channel.
 * Covered pixels are copied unchanged.
 */
fun applyMask(image: Image, mask: Matrix): Image {
    require(mask.rows == image.height && mask.cols == image.width) {
        "The mask of ${mask.cols} x ${mask.rows} pixels does not match the image of ${image.width} x ${image.height} pixels"
    }
    return MatrixImage(image.width, image.height, image.channels) { channel, rows, cols ->
        val source = image[channel]
        val result = FloatMatrix(rows, cols)
        for (index in 0 until rows * cols) {
            if (mask[index] > COVERED_THRESHOLD) result[index] = source[index]
        }
        result
    }
}

/**
 * Returns a copy of [image] where the pixels that are not covered by [mask] are filled with smooth plausible sky
 * (push-pull: a pyramid of the mask weighted averages is pulled up from the coarsest level).
 * Covered pixels are returned unchanged. Large holes fade towards the median of the covered pixels,
 * an image without any covered pixel is returned as zeros.
 *
 * Every channel is processed on its own, the pyramid only holds downsampled copies.
 */
fun fillUncovered(image: Image, mask: Matrix): Image {
    require(mask.rows == image.height && mask.cols == image.width) {
        "The mask of ${mask.cols} x ${mask.rows} pixels does not match the image of ${image.width} x ${image.height} pixels"
    }
    val width = image.width
    val height = image.height
    val weights0 = FloatArray(width * height) { if (mask[it] > COVERED_THRESHOLD) 1f else 0f }
    return MatrixImage(width, height, image.channels) { channel, rows, cols ->
        val source = image[channel]
        val result = FloatMatrix(rows, cols)
        val filled = fillChannel(source, weights0, width, height)
        for (index in 0 until rows * cols) {
            result[index] = if (weights0[index] > 0f) source[index] else filled[index].toDouble()
        }
        result
    }
}

private class Level(val width: Int, val height: Int, val values: FloatArray, val weights: FloatArray)

/** The fill values for a channel, only meaningful where the weights are 0. */
private fun fillChannel(source: Matrix, weights0: FloatArray, width: Int, height: Int): FloatArray {
    val coveredCount = weights0.count { it > 0f }
    if (coveredCount == 0) return FloatArray(width * height)

    val median = coveredMedian(source, weights0, coveredCount)

    // push: weighted averages on coarser levels, the weight is the covered fraction
    val levels = mutableListOf<Level>()
    levels += Level(width, height, FloatArray(width * height) { (source[it] * weights0[it]).toFloat() }, weights0)
    while (levels.last().width > 1 || levels.last().height > 1) {
        val fine = levels.last()
        val w = (fine.width + 1) / 2
        val h = (fine.height + 1) / 2
        val values = FloatArray(w * h)
        val weights = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sumValue = 0f
            var sumWeight = 0f
            var count = 0
            for (dy in 0..1) for (dx in 0..1) {
                val fx = 2 * x + dx
                val fy = 2 * y + dy
                if (fx < fine.width && fy < fine.height) {
                    val i = fy * fine.width + fx
                    sumValue += fine.values[i] * fine.weights[i]
                    sumWeight += fine.weights[i]
                    count++
                }
            }
            val i = y * w + x
            weights[i] = sumWeight / count
            values[i] = if (sumWeight > 0f) sumValue / sumWeight else 0f
        }
        levels += Level(w, h, values, weights)
    }

    // pull: the coarsest level is the median, finer levels keep their own data where there is some
    var fill = FloatArray(1) { median }
    for (l in levels.size - 2 downTo 0) {
        val fine = levels[l]
        val coarse = levels[l + 1]
        val next = FloatArray(fine.width * fine.height)
        for (y in 0 until fine.height) for (x in 0 until fine.width) {
            val up = bilinear(fill, coarse.width, coarse.height, (x + 0.5f) / 2f - 0.5f, (y + 0.5f) / 2f - 0.5f)
            val i = y * fine.width + x
            val w = fine.weights[i]
            val own = if (l == 0) (if (w > 0f) fine.values[i] else 0f) else fine.values[i]
            next[i] = w * own + (1f - w) * up
        }
        fill = next
    }
    return fill
}

private fun bilinear(data: FloatArray, width: Int, height: Int, x: Float, y: Float): Float {
    val cx = x.coerceIn(0f, (width - 1).toFloat())
    val cy = y.coerceIn(0f, (height - 1).toFloat())
    val x0 = cx.toInt()
    val y0 = cy.toInt()
    val x1 = minOf(x0 + 1, width - 1)
    val y1 = minOf(y0 + 1, height - 1)
    val fx = cx - x0
    val fy = cy - y0
    val top = data[y0 * width + x0] * (1 - fx) + data[y0 * width + x1] * fx
    val bottom = data[y1 * width + x0] * (1 - fx) + data[y1 * width + x1] * fx
    return top * (1 - fy) + bottom * fy
}

/** The median of the covered values, estimated from at most [MEDIAN_SAMPLES] evenly spaced samples. */
private fun coveredMedian(source: Matrix, weights: FloatArray, coveredCount: Int): Float {
    val step = maxOf(1, coveredCount / MEDIAN_SAMPLES)
    val samples = ArrayList<Float>(minOf(coveredCount, MEDIAN_SAMPLES) + 1)
    var seen = 0
    for (i in weights.indices) {
        if (weights[i] > 0f) {
            if (seen % step == 0) samples += source[i].toFloat()
            seen++
        }
    }
    samples.sort()
    return samples[samples.size / 2]
}
