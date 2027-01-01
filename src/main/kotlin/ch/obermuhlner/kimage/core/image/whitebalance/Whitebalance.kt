package ch.obermuhlner.kimage.core.image.whitebalance

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.image.copy
import ch.obermuhlner.kimage.core.math.median
import ch.obermuhlner.kimage.core.math.medianInplace
import ch.obermuhlner.kimage.core.matrix.values.values
import ch.obermuhlner.kimage.core.image.mask.COVERED_THRESHOLD
import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.max
import kotlin.math.min

fun Image.whitebalanceGlobal(valueRangeMin: Double = 0.0, valueRangeMax: Double = 1.0): Image {
    val result = this.copy()
    applyWhitebalanceGlobal(valueRangeMin, valueRangeMax)
    return result
}

/** @param mask coverage mask: uncovered pixels are not measured */
fun Image.applyWhitebalanceGlobal(valueRangeMin: Double = 0.0, valueRangeMax: Double = 1.0, mask: Matrix? = null) {
    val redMatrix = this[Channel.Red]
    val greenMatrix = this[Channel.Green]
    val blueMatrix = this[Channel.Blue]

    fun medianOf(matrix: Matrix): Double =
        if (mask == null) {
            matrix.values().filter { it in valueRangeMin..valueRangeMax }.median()
        } else {
            matrix.coveredValues(mask).filter { it in valueRangeMin..valueRangeMax }.median()
        }
    val redMedian = medianOf(redMatrix)
    val greenMedian = medianOf(greenMatrix)
    val blueMedian = medianOf(blueMatrix)

    applyWhitebalance(redMedian, greenMedian, blueMedian)
}

fun Image.whitebalanceLocal(fixPoints: List<PointXY>, medianRadius: Int): Image {
    val result = this.copy()
    applyWhitebalanceLocal(fixPoints, medianRadius)
    return result
}

/** @param mask coverage mask: fix points in the uncovered area are dropped and uncovered pixels are not measured */
fun Image.applyWhitebalanceLocal(fixPoints: List<PointXY>, medianRadius: Int, mask: Matrix? = null) {
    val redMatrix = this[Channel.Red]
    val greenMatrix = this[Channel.Green]
    val blueMatrix = this[Channel.Blue]

    val redValues = mutableListOf<Double>()
    val greenValues = mutableListOf<Double>()
    val blueValues = mutableListOf<Double>()
    val squareSize = medianRadius+1+medianRadius
    val cols = width
    val rows = height
    fixPoints.forEach {
        if (mask == null) {
            redValues.addAll(redMatrix.crop(it.y-medianRadius, it.x-medianRadius, squareSize, squareSize).values())
            greenValues.addAll(greenMatrix.crop(it.y-medianRadius, it.x-medianRadius, squareSize, squareSize).values())
            blueValues.addAll(blueMatrix.crop(it.y-medianRadius, it.x-medianRadius, squareSize, squareSize).values())
        } else if (it.x in 0 until cols && it.y in 0 until rows && mask[it.y, it.x] > COVERED_THRESHOLD) {
            redValues.addAll(redMatrix.coveredValues(mask, it.x, it.y, medianRadius))
            greenValues.addAll(greenMatrix.coveredValues(mask, it.x, it.y, medianRadius))
            blueValues.addAll(blueMatrix.coveredValues(mask, it.x, it.y, medianRadius))
        }
    }

    val redMedian = redValues.medianInplace()
    val greenMedian = greenValues.medianInplace()
    val blueMedian = blueValues.medianInplace()

    applyWhitebalance(redMedian, greenMedian, blueMedian)
}

private fun Matrix.coveredValues(mask: Matrix): List<Double> {
    val result = ArrayList<Double>()
    for (index in 0 until rows * cols) if (mask[index] > COVERED_THRESHOLD) result.add(this[index])
    return result
}

/** The covered values in the box of [radius] around ([x], [y]), clipped at the border. */
private fun Matrix.coveredValues(mask: Matrix, x: Int, y: Int, radius: Int): List<Double> {
    val result = ArrayList<Double>()
    for (row in max(0, y - radius)..min(rows - 1, y + radius)) {
        for (col in max(0, x - radius)..min(cols - 1, x + radius)) {
            if (mask[row, col] > COVERED_THRESHOLD) result.add(this[row, col])
        }
    }
    return result
}

fun Image.whitebalance(redMedian: Double, greenMedian: Double, blueMedian: Double): Image {
    val result = this.copy()
    result.applyWhitebalance(redMedian, greenMedian, blueMedian)
    return result
}

fun Image.applyWhitebalanceCustom(redFactor: Double, greenFactor: Double, blueFactor: Double) {
    this[Channel.Red].applyEach { v -> v * redFactor }
    this[Channel.Green].applyEach { v -> v * greenFactor }
    this[Channel.Blue].applyEach { v -> v * blueFactor }
}

fun Image.applyWhitebalance(redMedian: Double, greenMedian: Double, blueMedian: Double) {
    val redMatrix = this[Channel.Red]
    val greenMatrix = this[Channel.Green]
    val blueMatrix = this[Channel.Blue]

    val maxFactor = max(redMedian, max(greenMedian, blueMedian))
    val redFactor = maxFactor / redMedian
    val greenFactor = maxFactor / greenMedian
    val blueFactor = maxFactor / blueMedian

    redMatrix.applyEach { v -> v * redFactor  }
    greenMatrix.applyEach { v -> v * greenFactor  }
    blueMatrix.applyEach { v -> v * blueFactor  }
}

