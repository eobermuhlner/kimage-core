package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
import ch.obermuhlner.kimage.astro.align.catmullRomWeight
import ch.obermuhlner.kimage.astro.align.lanczos3Weight
import ch.obermuhlner.kimage.core.image.Image
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * A panel resampled onto the canvas, only for the rectangle `x0 until x0 + width`, `y0 until y0 + height` of the canvas
 * that contains the panel.
 *
 * @property valid true where the panel has data
 */
class ReprojectedPanel(
    val x0: Int,
    val y0: Int,
    val width: Int,
    val height: Int,
    val channels: List<FloatArray>,
    val valid: BooleanArray,
) {
    /** The value of the channel at the canvas pixel ([x], [y]), `null` where the panel has no data. */
    fun value(channelIndex: Int, x: Int, y: Int): Float? {
        val lx = x - x0
        val ly = y - y0
        if (lx !in 0 until width || ly !in 0 until height) return null
        val index = ly * width + lx
        return if (valid[index]) channels[channelIndex][index] else null
    }
}

private const val EDGE_TOLERANCE = 1e-6

/**
 * Resamples the [image] of a panel with the [panelWcs] onto the [canvas]: every canvas pixel is converted to the sky
 * (inverse TAN of the canvas) and from there to a panel pixel (panel WCS) that is interpolated with [resampling].
 *
 * A canvas pixel is valid if its panel pixel lies inside the panel and all pixels around it have data
 * (pixels that are 0 in every channel are no data, the stacks are 0 outside of the aligned frames).
 *
 * @return `null` if the panel does not touch the canvas
 */
fun reprojectPanel(image: Image, panelWcs: TanWcs, canvas: MosaicCanvas, resampling: Resampling, rows: IntRange? = null): ReprojectedPanel? {
    val panelWidth = image.width
    val panelHeight = image.height
    val channelMatrices = image.channels.map { image[it] }

    val rectangle = canvasRectangle(panelWidth, panelHeight, panelWcs, canvas) ?: return null
    val x0 = rectangle.x0
    val y0 = if (rows == null) rectangle.y0 else max(rectangle.y0, rows.first)
    val x1 = rectangle.x1
    val y1 = if (rows == null) rectangle.y1 else min(rectangle.y1, rows.last)
    if (x0 > x1 || y0 > y1) return null
    val width = x1 - x0 + 1
    val height = y1 - y0 + 1

    // panel pixels without data
    val noData = BooleanArray(panelWidth * panelHeight)
    for (row in 0 until panelHeight) {
        for (col in 0 until panelWidth) {
            var any = false
            for (m in channelMatrices) {
                val v = m[row, col]
                if (v.isNaN()) { any = false; break }
                if (v != 0.0) any = true
            }
            noData[row * panelWidth + col] = !any
        }
    }
    return reprojectRectangle(channelMatrices, noData, panelWidth, panelHeight, panelWcs, canvas, resampling, x0, y0, width, height)
}

/** The rectangle `x0..x1`, `y0..y1` (inclusive) of the canvas that contains a panel. */
class CanvasRectangle(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

/** The rectangle of the [canvas] that contains the panel of the given size, `null` if the panel does not touch the canvas. */
fun canvasRectangle(panelWidth: Int, panelHeight: Int, panelWcs: TanWcs, canvas: MosaicCanvas): CanvasRectangle? {
    // rectangle of the canvas that contains the panel
    var minX = Double.MAX_VALUE
    var maxX = -Double.MAX_VALUE
    var minY = Double.MAX_VALUE
    var maxY = -Double.MAX_VALUE
    val steps = 16
    for (i in 0..steps) {
        val fx = -0.5 + panelWidth * i.toDouble() / steps
        val fy = -0.5 + panelHeight * i.toDouble() / steps
        for ((px, py) in listOf(Pair(fx, -0.5), Pair(fx, panelHeight - 0.5), Pair(-0.5, fy), Pair(panelWidth - 0.5, fy))) {
            val (ra, dec) = panelWcs.pixelToSky(px, py)
            val (cx, cy) = canvas.wcs.skyToPixel(ra, dec) ?: continue
            minX = min(minX, cx); maxX = max(maxX, cx)
            minY = min(minY, cy); maxY = max(maxY, cy)
        }
    }
    if (minX > maxX) return null
    val x0 = max(0, floor(minX).toInt() - 1)
    val y0 = max(0, floor(minY).toInt() - 1)
    val x1 = min(canvas.width - 1, ceil(maxX).toInt() + 1)
    val y1 = min(canvas.height - 1, ceil(maxY).toInt() + 1)
    if (x0 > x1 || y0 > y1) return null
    return CanvasRectangle(x0, y0, x1, y1)
}

private fun reprojectRectangle(
    channelMatrices: List<ch.obermuhlner.kimage.core.matrix.Matrix>,
    noData: BooleanArray,
    panelWidth: Int,
    panelHeight: Int,
    panelWcs: TanWcs,
    canvas: MosaicCanvas,
    resampling: Resampling,
    x0: Int,
    y0: Int,
    width: Int,
    height: Int,
): ReprojectedPanel {
    val taps = when (resampling) {
        Resampling.Bilinear -> 1
        Resampling.Bicubic -> 2
        Resampling.Lanczos3 -> 3
    }
    val weightsX = DoubleArray(2 * taps)
    val weightsY = DoubleArray(2 * taps)
    fun fillWeights(weights: DoubleArray, fraction: Double) {
        var sum = 0.0
        for (i in weights.indices) {
            val distance = fraction - (i - (taps - 1))
            val w = when (resampling) {
                Resampling.Bilinear -> max(0.0, 1.0 - abs(distance))
                Resampling.Bicubic -> catmullRomWeight(distance)
                Resampling.Lanczos3 -> lanczos3Weight(distance)
            }
            weights[i] = w
            sum += w
        }
        for (i in weights.indices) weights[i] /= sum
    }

    val result = List(channelMatrices.size) { FloatArray(width * height) }
    val valid = BooleanArray(width * height)

    for (ly in 0 until height) {
        for (lx in 0 until width) {
            val (ra, dec) = canvas.wcs.pixelToSky((x0 + lx).toDouble(), (y0 + ly).toDouble())
            val (px, py) = panelWcs.skyToPixel(ra, dec) ?: continue
            if (px < -EDGE_TOLERANCE || py < -EDGE_TOLERANCE || px > panelWidth - 1 + EDGE_TOLERANCE || py > panelHeight - 1 + EDGE_TOLERANCE) continue
            val sx = px.coerceIn(0.0, panelWidth - 1.0)
            val sy = py.coerceIn(0.0, panelHeight - 1.0)
            val ix = floor(sx).toInt()
            val iy = floor(sy).toInt()
            val ixa = ix.coerceIn(0, panelWidth - 1)
            val ixb = (ix + 1).coerceIn(0, panelWidth - 1)
            val iya = iy.coerceIn(0, panelHeight - 1)
            val iyb = (iy + 1).coerceIn(0, panelHeight - 1)
            if (noData[iya * panelWidth + ixa] || noData[iya * panelWidth + ixb] || noData[iyb * panelWidth + ixa] || noData[iyb * panelWidth + ixb]) continue

            fillWeights(weightsX, sx - ix)
            fillWeights(weightsY, sy - iy)
            val index = ly * width + lx
            for ((channelIndex, m) in channelMatrices.withIndex()) {
                var sum = 0.0
                for (j in weightsY.indices) {
                    val row = (iy + j - (taps - 1)).coerceIn(0, panelHeight - 1)
                    var rowSum = 0.0
                    for (i in weightsX.indices) {
                        val col = (ix + i - (taps - 1)).coerceIn(0, panelWidth - 1)
                        rowSum += weightsX[i] * m[row, col]
                    }
                    sum += weightsY[j] * rowSum
                }
                // clamp to the range of the 4 nearest pixels, this suppresses ringing around bright stars
                val v1 = m[iya, ixa]; val v2 = m[iya, ixb]; val v3 = m[iyb, ixa]; val v4 = m[iyb, ixb]
                result[channelIndex][index] = sum.coerceIn(min(min(v1, v2), min(v3, v4)), max(max(v1, v2), max(v3, v4))).toFloat()
            }
            valid[index] = true
        }
    }
    return ReprojectedPanel(x0, y0, width, height, result, valid)
}

/**
 * The blending weight of every pixel: the distance to the nearest pixel without data (or the border), 0 where there is no data.
 *
 * The distance is the 3-4 chamfer approximation of the euclidean distance, so the first valid pixel next to an edge has weight 1.
 * The weight is at most [limit]: a pixel further from the edge needs no other pixels than those within [limit] pixels,
 * which allows to compute the weights in bands of rows.
 */
fun featherWeights(valid: BooleanArray, width: Int, height: Int, limit: Int = Int.MAX_VALUE): FloatArray {
    val big = Int.MAX_VALUE / 2
    val distance = IntArray(width * height) { if (valid[it]) big else 0 }

    fun at(x: Int, y: Int): Int = if (x < 0 || y < 0 || x >= width || y >= height) 0 else distance[y * width + x]

    for (y in 0 until height) {
        for (x in 0 until width) {
            val index = y * width + x
            if (distance[index] == 0) continue
            val d = min(
                min(at(x - 1, y) + 3, at(x, y - 1) + 3),
                min(at(x - 1, y - 1) + 4, at(x + 1, y - 1) + 4)
            )
            if (d < distance[index]) distance[index] = d
        }
    }
    for (y in height - 1 downTo 0) {
        for (x in width - 1 downTo 0) {
            val index = y * width + x
            if (distance[index] == 0) continue
            val d = min(
                min(at(x + 1, y) + 3, at(x, y + 1) + 3),
                min(at(x + 1, y + 1) + 4, at(x - 1, y + 1) + 4)
            )
            if (d < distance[index]) distance[index] = d
        }
    }
    val maxDistance = if (limit >= Int.MAX_VALUE / 8) Float.MAX_VALUE else limit.toFloat()
    return FloatArray(width * height) { min(distance[it] / 3f, maxDistance) }
}
