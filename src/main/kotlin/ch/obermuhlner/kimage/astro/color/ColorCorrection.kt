package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import kotlin.math.min

/**
 * Removes green noise (SCNR, average neutral): green above the average of red and blue is reduced to that average.
 * There are practically no green objects in astronomy, so green excess is noise or a color cast of the sensor.
 *
 * @param amount 0.0 (unchanged) to 1.0 (all green excess removed)
 */
fun Image.removeGreenNoise(amount: Double = 1.0): Image {
    require(amount in 0.0..1.0) { "amount must be between 0.0 and 1.0: $amount" }
    return mapRgb { rgb ->
        val neutral = (rgb[0] + rgb[2]) / 2
        rgb[1] += (min(rgb[1], neutral) - rgb[1]) * amount
    }
}

/**
 * Changes the color saturation while keeping luminance and hue.
 *
 * Every channel is moved away from the luminance of the pixel by [factor].
 * The factor is reduced for pixels where a channel would leave the range 0.0 to 1.0.
 *
 * @param factor 0.0 is gray, 1.0 is unchanged, above 1.0 is more saturated
 */
fun Image.adjustSaturation(factor: Double): Image {
    require(factor >= 0.0) { "factor must not be negative: $factor" }
    return mapRgb { rgb ->
        val luminance = 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]
        var pixelFactor = factor
        for (value in rgb) {
            val difference = value - luminance
            if (difference > 0.0) {
                pixelFactor = min(pixelFactor, (1.0 - luminance).coerceAtLeast(0.0) / difference)
            } else if (difference < 0.0) {
                pixelFactor = min(pixelFactor, luminance.coerceAtLeast(0.0) / -difference)
            }
        }
        for (i in rgb.indices) {
            rgb[i] = luminance + (rgb[i] - luminance) * pixelFactor
        }
    }
}

/** Returns a copy of the image with [transform] applied to the red, green and blue value of every pixel. */
private fun Image.mapRgb(transform: (DoubleArray) -> Unit): Image {
    val colorChannels = listOf(Channel.Red, Channel.Green, Channel.Blue)
    require(channels.containsAll(colorChannels)) { "Color image required, but the channels are $channels" }

    val source = colorChannels.map { this[it] }
    val result = MatrixImage(width, height, channels) { channel, _, _ -> this[channel].copy() }
    val target = colorChannels.map { result[it] }
    val rgb = DoubleArray(3)
    for (i in 0 until width * height) {
        for (c in 0..2) rgb[c] = source[c][i]
        transform(rgb)
        for (c in 0..2) target[c][i] = rgb[c]
    }
    return result
}
