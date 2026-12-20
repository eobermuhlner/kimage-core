package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.ceil

data class CropRectangle(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * Returns the largest rectangle of an image of [width] x [height] in which every pixel is covered by at least
 * the fraction [minCoverage] of the frames aligned with the [transforms], or `null` if there is no such pixel.
 */
fun coveredRectangle(width: Int, height: Int, transforms: List<Matrix>, minCoverage: Double = 1.0): CropRectangle? {
    if (transforms.isEmpty()) return CropRectangle(0, 0, width, height)

    val frameCount = IntArray(width * height)
    for (transform in transforms) {
        val coverage = coverageMask(width, height, transform)
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (coverage[y, x] != 0.0) frameCount[y * width + x]++
            }
        }
    }
    val requiredFrames = ceil(minCoverage * transforms.size - 1e-9).toInt().coerceAtLeast(1)

    return largestRectangle(width, height) { x, y -> frameCount[y * width + x] >= requiredFrames }
}

/** Finds the largest axis-aligned rectangle in which [isInside] is true for every pixel. */
private fun largestRectangle(width: Int, height: Int, isInside: (x: Int, y: Int) -> Boolean): CropRectangle? {
    var best: CropRectangle? = null
    var bestArea = 0L

    // histogram method: columnHeights[x] is the number of consecutive inside pixels ending in the current row
    val columnHeights = IntArray(width)
    val stack = IntArray(width + 1)
    for (y in 0 until height) {
        for (x in 0 until width) {
            columnHeights[x] = if (isInside(x, y)) columnHeights[x] + 1 else 0
        }

        var stackSize = 0
        for (x in 0..width) {
            val columnHeight = if (x < width) columnHeights[x] else 0
            while (stackSize > 0 && columnHeights[stack[stackSize - 1]] >= columnHeight) {
                val rectangleHeight = columnHeights[stack[--stackSize]]
                val left = if (stackSize == 0) 0 else stack[stackSize - 1] + 1
                val area = rectangleHeight.toLong() * (x - left)
                if (area > bestArea) {
                    bestArea = area
                    best = CropRectangle(left, y - rectangleHeight + 1, x - left, rectangleHeight)
                }
            }
            stack[stackSize++] = x
        }
    }

    return best
}
