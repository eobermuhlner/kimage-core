package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Image

/**
 * How much the colour ratios change from star to star, as width of the central 68% of the logarithm of the ratio.
 *
 * With a dual-band filter blue and green see the same line, so blue/green is nearly the same for all stars,
 * while red/green still changes. Broadband stars change both ratios.
 */
data class StarColorSpread(val usedStars: Int, val redToGreen: Double, val blueToGreen: Double) {

    /** `true` if the stars look like they were recorded through a dual-band filter. Only a hint, never certain. */
    fun looksDualBand(): Boolean = usedStars >= MIN_STARS && (blueIsConstant() || scattersWidely())

    /** Blue/green is the same for all stars, while red/green changes (typical for the stacked image). */
    private fun blueIsConstant() =
        redToGreen >= MIN_RED_SPREAD && redToGreen >= MIN_SPREAD_RATIO * maxOf(blueToGreen, MIN_BLUE_SPREAD)

    /** Both ratios are very noisy, because a dual-band filter leaves little continuum light in red and blue (typical for a single raw frame). */
    private fun scattersWidely() = redToGreen >= MIN_WIDE_SPREAD && blueToGreen >= MIN_WIDE_SPREAD

    companion object {
        const val MIN_STARS = 30
        const val MIN_RED_SPREAD = 0.3
        const val MIN_SPREAD_RATIO = 1.6
        const val MIN_BLUE_SPREAD = 0.02
        const val MIN_WIDE_SPREAD = 0.8
    }
}

/** Fraction of the usable stars (the brightest ones) that is measured, fainter stars are too noisy. */
private const val BRIGHTEST_FRACTION = 0.4

/** Measures the spread of the star colours of a linear image with red, green and blue channels. */
fun measureStarColorSpread(image: Image, settings: StarColorSettings = StarColorSettings()): StarColorSpread {
    val colors = collectStarColors(image, settings)
    val brightest = colors.take(maxOf(1, (colors.size * BRIGHTEST_FRACTION).toInt()))
    if (brightest.size < 2) return StarColorSpread(brightest.size, 0.0, 0.0)
    return StarColorSpread(
        brightest.size,
        spread(brightest.map { it.logRedToGreen }),
        spread(brightest.map { it.logBlueToGreen }),
    )
}

private fun spread(values: List<Double>): Double {
    val sorted = values.sorted()
    fun percentile(fraction: Double) = sorted[((sorted.size - 1) * fraction).toInt()]
    return percentile(0.84) - percentile(0.16)
}
