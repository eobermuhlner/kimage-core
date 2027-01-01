package ch.obermuhlner.kimage.core.image.lrgb

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.cbrt
import kotlin.math.pow

// sRGB (D65), each row divided by the white point so that white is X = Y = Z = 1
private const val XR = 0.4124564 / 0.9504700
private const val XG = 0.3575761 / 0.9504700
private const val XB = 1.0 - XR - XG
private const val YR = 0.2126729
private const val YG = 0.7151522
private const val YB = 1.0 - YR - YG
private const val ZR = 0.0193339 / 1.0888300
private const val ZG = 0.1191920 / 1.0888300
private const val ZB = 1.0 - ZR - ZG

private const val DETERMINANT = XR * (YG * ZB - YB * ZG) - XG * (YR * ZB - YB * ZR) + XB * (YR * ZG - YG * ZR)

private const val LAB_EPSILON = 216.0 / 24389.0
private const val LAB_KAPPA = 24389.0 / 27.0

/** Brightening noise of an almost black pixel must not create strong colors. */
private const val MAX_CHROMA_SCALE = 3.0

private const val QUANTILES = 4096

private fun toLinear(v: Double): Double = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
private fun fromLinear(v: Double): Double = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1.0 / 2.4) - 0.055

private fun labF(t: Double): Double = if (t > LAB_EPSILON) cbrt(t) else (LAB_KAPPA * t + 16.0) / 116.0
private fun labInverseF(f: Double): Double = (f * f * f).let { if (it > LAB_EPSILON) it else (116.0 * f - 16.0) / LAB_KAPPA }

/**
 * The gray value (0..1) that looks as bright as the color of each pixel: both have the same CIE lightness L*.
 *
 * A neutral pixel keeps its value.
 */
fun Image.perceivedGray(): Matrix {
    val red = this[Channel.Red]
    val green = this[Channel.Green]
    val blue = this[Channel.Blue]
    return FloatMatrix(height, width) { row, col ->
        fromLinear(
            YR * toLinear(red[row, col].coerceIn(0.0, 1.0)) +
                    YG * toLinear(green[row, col].coerceIn(0.0, 1.0)) +
                    YB * toLinear(blue[row, col].coerceIn(0.0, 1.0))
        ).toFloat()
    }
}

/**
 * Replaces the lightness of this image in the CIE L*a*b* color space and keeps its hue.
 *
 * The chroma follows the lightness, so that brightened areas do not look washed out. A color that cannot be displayed
 * with its new lightness gets less saturated, it is not clipped (which would change its hue and lightness).
 *
 * @param luminance the new luminance as gray values, see [perceivedGray]
 * @param strength 0.0 keeps the lightness of this image, 1.0 uses only [luminance]
 * @param saturation factor of the chroma
 */
fun Image.combineLuminance(luminance: Matrix, strength: Double = 1.0, saturation: Double = 1.0): Image {
    require(luminance.rows == height && luminance.cols == width) {
        "The luminance has the size ${luminance.cols}x${luminance.rows}, but the image is ${width}x${height}"
    }
    val red = this[Channel.Red]
    val green = this[Channel.Green]
    val blue = this[Channel.Blue]
    val resultRed = FloatMatrix(height, width)
    val resultGreen = FloatMatrix(height, width)
    val resultBlue = FloatMatrix(height, width)

    for (row in 0 until height) {
        for (col in 0 until width) {
            val r = toLinear(red[row, col].coerceIn(0.0, 1.0))
            val g = toLinear(green[row, col].coerceIn(0.0, 1.0))
            val b = toLinear(blue[row, col].coerceIn(0.0, 1.0))

            val fx = labF(XR * r + XG * g + XB * b)
            val fy = labF(YR * r + YG * g + YB * b)
            val fz = labF(ZR * r + ZG * g + ZB * b)
            val lightness = 116.0 * fy - 16.0
            val sourceLightness = 116.0 * labF(toLinear(luminance[row, col].coerceIn(0.0, 1.0))) - 16.0
            val newLightness = lightness + (sourceLightness - lightness) * strength

            val lightnessRatio = if (lightness > 1e-6) (newLightness / lightness).coerceIn(0.0, MAX_CHROMA_SCALE) else 1.0
            val chromaScale = lightnessRatio * saturation
            val newFy = (newLightness + 16.0) / 116.0
            val x = labInverseF(newFy + (fx - fy) * chromaScale)
            val y = labInverseF(newFy)
            val z = labInverseF(newFy + (fz - fy) * chromaScale)

            val newR = ((YG * ZB - YB * ZG) * x + (XB * ZG - XG * ZB) * y + (XG * YB - XB * YG) * z) / DETERMINANT
            val newG = ((YB * ZR - YR * ZB) * x + (XR * ZB - XB * ZR) * y + (XB * YR - XR * YB) * z) / DETERMINANT
            val newB = ((YR * ZG - YG * ZR) * x + (XG * ZR - XR * ZG) * y + (XR * YG - XG * YR) * z) / DETERMINANT

            // mix with the gray of the same luminance until all channels are in the range 0..1
            val amount = minOf(amountInRange(newR, y), amountInRange(newG, y), amountInRange(newB, y))
            resultRed[row, col] = fromLinear((y + (newR - y) * amount).coerceIn(0.0, 1.0))
            resultGreen[row, col] = fromLinear((y + (newG - y) * amount).coerceIn(0.0, 1.0))
            resultBlue[row, col] = fromLinear((y + (newB - y) * amount).coerceIn(0.0, 1.0))
        }
    }

    return MatrixImage(resultRed, resultGreen, resultBlue)
}

private fun amountInRange(value: Double, gray: Double): Double = when {
    value > 1.0 -> (1.0 - gray) / (value - gray)
    value < 0.0 -> gray / (gray - value)
    else -> 1.0
}

/**
 * Changes the values of [source] so that they are distributed like the values of [reference] (histogram matching).
 *
 * The order of the values does not change, equal values stay equal.
 */
fun matchDistribution(source: Matrix, reference: Matrix): Matrix {
    val from = quantiles(source)
    val to = quantiles(reference)
    return FloatMatrix(source.rows, source.cols) { row, col ->
        val value = source[row, col]
        // the quantiles first..last are equal to the value, if there are none then last = first - 1
        val first = from.lowerBound { it >= value }
        val last = from.lowerBound { it > value } - 1
        when {
            first <= last -> (to[first] + to[last]) / 2.0
            first == 0 -> to.first()
            first == from.size -> to.last()
            else -> to[last] + (to[first] - to[last]) * (value - from[last]) / (from[first] - from[last])
        }.toFloat()
    }
}

private fun quantiles(matrix: Matrix): DoubleArray {
    val sorted = DoubleArray(matrix.rows * matrix.cols) { matrix[it] }
    sorted.sort()
    return DoubleArray(QUANTILES + 1) { sorted[((sorted.size - 1).toLong() * it / QUANTILES).toInt()] }
}

/** Index of the first element that fulfills the monotonic [condition], or the size. */
private inline fun DoubleArray.lowerBound(condition: (Double) -> Boolean): Int {
    var low = 0
    var high = size
    while (low < high) {
        val middle = (low + high) / 2
        if (condition(this[middle])) high = middle else low = middle + 1
    }
    return low
}
