package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.asinh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** Predefined targets of [stretchToTarget] as display values between 0 and 1. */
enum class StretchLook(val targetBackground: Double, val targetHighlight: Double) {
    /** Dark sky, bright cores keep their detail. */
    Natural(0.12, 0.85),
    /** Brighter sky to show faint detail, at the price of more visible noise and flatter cores. */
    FaintDetail(0.22, 0.95),
}

/** Median and highlight percentile of all channel values. */
data class Levels(val background: Double, val highlight: Double)

data class TargetStretchResult(val image: Image, val asinhStrength: Double, val midtones: Double)

private const val BINS = 65536
private const val MAX_ASINH_STRENGTH = 1e6
private const val MIN_ASINH_STRENGTH = 1e-3

/** Histogram of all channel values clamped to 0..1, precise enough for levels of 16 bit data. */
private class ValueHistogram(image: Image, mask: Matrix? = null) {
    private val bins = LongArray(BINS)
    private var count = 0L

    init {
        for (channel in image.channels) {
            val matrix = image[channel]
            for (index in 0 until matrix.size) {
                if (mask != null && mask[index] <= 0.5) continue
                val value = matrix[index]
                if (value.isNaN()) continue
                bins[(value.coerceIn(0.0, 1.0) * (BINS - 1)).roundToInt()]++
                count++
            }
        }
    }

    fun percentile(percentile: Double): Double {
        val wanted = (percentile * (count - 1)).toLong()
        var sum = 0L
        for (bin in 0 until BINS) {
            sum += bins[bin]
            if (sum > wanted) return bin.toDouble() / (BINS - 1)
        }
        return 1.0
    }

    /** Standard deviation estimated from the median absolute deviation. */
    fun sigma(median: Double): Double {
        val medianBin = (median * (BINS - 1)).roundToInt()
        var sum = bins[medianBin]
        var distance = 0
        while (sum * 2 < count && distance < BINS) {
            distance++
            if (medianBin - distance >= 0) sum += bins[medianBin - distance]
            if (medianBin + distance < BINS) sum += bins[medianBin + distance]
        }
        return 1.4826 * distance / (BINS - 1)
    }
}

fun Image.levels(highlightPercentile: Double = 0.999): Levels {
    val histogram = ValueHistogram(this)
    return Levels(histogram.percentile(0.5), histogram.percentile(highlightPercentile))
}

private fun asinhCurve(x: Double, strength: Double): Double =
    if (strength == 0.0) x else asinh(strength * x) / asinh(strength)

/** Midtones transfer function: maps [midtones] to 0.5, keeps 0 and 1. */
private fun midtonesCurve(x: Double, midtones: Double): Double =
    if (x <= 0.0) 0.0 else if (x >= 1.0) 1.0 else (midtones - 1.0) * x / ((2.0 * midtones - 1.0) * x - midtones)

/** The midtones value for which [midtonesCurve] maps [x] to [target]. */
private fun midtonesFor(x: Double, target: Double): Double =
    x * (1.0 - target) / (x * (1.0 - 2.0 * target) + target)

/**
 * Stretches a linear image so that its median becomes [targetBackground] and its [highlightPercentile]
 * does not exceed [targetHighlight].
 *
 * The curve is an asinh stretch followed by a midtones transfer function. The midtones are solved so that the
 * background is exact; the asinh strength is only as large as needed to keep the highlights at their target
 * (0 if they stay below it anyway).
 * Values below median - [shadowClipping] sigma become black.
 *
 * With a [mask] (same size, covered if above 0.5) the levels are measured on covered pixels only.
 */
fun Image.stretchToTarget(
    targetBackground: Double,
    targetHighlight: Double,
    shadowClipping: Double = 2.8,
    highlightPercentile: Double = 0.999,
    mask: Matrix? = null,
): TargetStretchResult {
    require(targetBackground > 0.0 && targetBackground < 1.0) { "targetBackground must be between 0 and 1: $targetBackground" }
    require(targetHighlight > targetBackground && targetHighlight <= 1.0) { "targetHighlight must be above targetBackground and at most 1: $targetHighlight" }

    val histogram = ValueHistogram(this, mask)
    val median = histogram.percentile(0.5)
    var black = (median - shadowClipping * histogram.sigma(median)).coerceAtLeast(0.0)
    if (median - black <= 0.0) black = 0.0
    val range = (1.0 - black).coerceAtLeast(1e-10)
    val background = (median - black) / range
    val highlight = (histogram.percentile(highlightPercentile) - black) / range

    fun copy(curve: (Double) -> Double): Image = MatrixImage(width, height, channels) { channel, _, _ ->
        val matrix = this[channel].copy()
        matrix.applyEach { value -> curve(((value - black) / range).coerceIn(0.0, 1.0)) }
        matrix
    }

    // nothing to stretch in a (nearly) black or white image
    if (background <= 0.0 || background >= 1.0) return TargetStretchResult(copy { it }, 0.0, 0.5)

    fun midtones(strength: Double) = midtonesFor(asinhCurve(background, strength), targetBackground)
    fun stretchedHighlight(strength: Double) = midtonesCurve(asinhCurve(highlight, strength), midtones(strength))

    val strength = when {
        highlight <= background || stretchedHighlight(0.0) <= targetHighlight -> 0.0
        stretchedHighlight(MAX_ASINH_STRENGTH) >= targetHighlight -> MAX_ASINH_STRENGTH
        else -> {
            // stronger asinh means lower highlights, bisection on a logarithmic scale
            var low = ln(MIN_ASINH_STRENGTH)
            var high = ln(MAX_ASINH_STRENGTH)
            repeat(60) {
                val middle = (low + high) / 2.0
                if (stretchedHighlight(exp(middle)) > targetHighlight) low = middle else high = middle
            }
            exp(high)
        }
    }
    val m = midtones(strength)

    return TargetStretchResult(copy { midtonesCurve(asinhCurve(it, strength), m) }, strength, m)
}
