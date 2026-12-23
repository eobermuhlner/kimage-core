package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlin.random.asJavaRandom

internal val COLOR_CHANNELS = listOf(Channel.Red, Channel.Green, Channel.Blue)

/** [peak] is the green amplitude above the sky, the other channels follow from the color ratios. */
internal class SyntheticStar(val x: Double, val y: Double, val peak: Double, val redToGreen: Double, val blueToGreen: Double)

/**
 * Stars on a jittered grid (30 pixels apart) with green peaks between 0.05 and [maxPeak], sorted by brightness.
 * Both ratios of a star vary independently by up to the fraction [colorSpread] (evenly distributed on the logarithm).
 */
internal fun syntheticStars(
    count: Int,
    width: Int,
    redToGreen: Double,
    blueToGreen: Double,
    seed: Int = 1,
    maxPeak: Double = 0.5,
    colorSpread: Double = 0.0,
): List<SyntheticStar> {
    val random = Random(seed)
    val colorRandom = Random(seed + 1000)
    fun variation() = if (colorSpread == 0.0) 1.0 else (1.0 + colorSpread).pow(colorRandom.nextDouble(-1.0, 1.0))
    val columns = (width - 30) / 30
    return List(count) { index ->
        SyntheticStar(
            x = 30.0 + 30.0 * (index % columns) + random.nextDouble(-3.0, 3.0),
            y = 60.0 + 30.0 * (index / columns) + random.nextDouble(-3.0, 3.0),
            peak = 0.05 + (maxPeak - 0.05) * index / count,
            redToGreen = redToGreen * variation(),
            blueToGreen = blueToGreen * variation(),
        )
    }
}

/**
 * Linear image with Gaussian stars on a flat sky.
 *
 * It also contains a bright star at (25, 25) that is saturated in all channels: the saturation limit is relative to
 * the maximum of the channel. This star is never usable for the calibration.
 *
 * @param sky level that remains in the image
 * @param removedSky level that was subtracted from the recorded (at 1 saturated) image, as by a background removal
 * @param noise standard deviation of the Gaussian noise
 * @param nebula additional light above the sky for a channel at (x, y)
 */
internal fun syntheticStarField(
    stars: List<SyntheticStar>,
    width: Int = 320,
    height: Int = 260,
    sky: List<Double> = listOf(0.02, 0.03, 0.01),
    saturatedStar: Boolean = true,
    removedSky: List<Double> = listOf(0.0, 0.0, 0.0),
    noise: Double = 0.0,
    nebula: (Channel, Int, Int) -> Double = { _, _, _ -> 0.0 },
): Image {
    val allStars = if (saturatedStar) stars + SyntheticStar(25.0, 25.0, 5.0, 1.0, 1.0) else stars
    val random = Random(7).asJavaRandom()
    return MatrixImage(width, height, COLOR_CHANNELS) { channel, rows, cols ->
        val removed = removedSky[COLOR_CHANNELS.indexOf(channel)]
        val level = sky[COLOR_CHANNELS.indexOf(channel)] + removed
        val values = DoubleArray(rows * cols) {
            level + nebula(channel, it % cols, it / cols) + if (noise > 0.0) noise * random.nextGaussian() else 0.0
        }
        for (star in allStars) {
            val factor = when (channel) { Channel.Red -> star.redToGreen; Channel.Green -> 1.0; else -> star.blueToGreen }
            for (row in (star.y - 10).toInt().coerceAtLeast(0)..(star.y + 10).toInt().coerceAtMost(rows - 1)) {
                for (col in (star.x - 10).toInt().coerceAtLeast(0)..(star.x + 10).toInt().coerceAtMost(cols - 1)) {
                    val dx = col - star.x
                    val dy = row - star.y
                    values[row * cols + col] += star.peak * factor * exp(-(dx * dx + dy * dy) / (2.0 * 1.5 * 1.5))
                }
            }
        }
        FloatMatrix(rows, cols) { row, col -> (min(1.0, values[row * cols + col]) - removed).toFloat() }
    }
}
