package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.astro.quality.BackgroundModel
import ch.obermuhlner.kimage.astro.quality.detectStars
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.mask.COVERED_THRESHOLD
import ch.obermuhlner.kimage.core.math.medianInplace
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import ch.obermuhlner.kimage.util.Log
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

private val RGB = listOf(Channel.Red, Channel.Green, Channel.Blue)

private const val MAX_CANDIDATES = 2000
private const val MAX_CLIPPING_ITERATIONS = 5
private const val CLIPPING_SIGMA = 2.5

/** Smaller deviations are never outliers: the spread of stars without noise is almost 0. */
private const val MIN_CLIPPING_DEVIATION = 0.001

/**
 * Settings of the white balance type `Stars`.
 *
 * @property minStars with fewer usable stars the image is not changed
 * @property starSigma detection limit in multiples of the background noise
 * @property apertureRadius half size of the square in which the light of a star is measured (3 = 7x7 pixels)
 * @property saturationLimit stars with a brighter pixel are ignored, as fraction of the maximum of each channel
 */
data class StarColorSettings(
    val minStars: Int = 20,
    val starSigma: Double = 10.0,
    val apertureRadius: Int = 3,
    val saturationLimit: Double = 0.9,
) {
    init {
        require(minStars >= 1) { "enhance.steps.whitebalance.minStars must be at least 1: $minStars" }
        require(starSigma > 0.0) { "enhance.steps.whitebalance.starSigma must be greater than 0: $starSigma" }
        require(apertureRadius in 1..20) { "enhance.steps.whitebalance.starApertureRadius must be between 1 and 20: $apertureRadius" }
    }
}

/** Median color of the [usedStars], the ratios are NaN without any usable star. */
data class StarColorMeasurement(val usedStars: Int, val redToGreen: Double, val blueToGreen: Double)

data class ColorGains(val red: Double, val green: Double, val blue: Double)

/**
 * Makes the median star of a linear image neutral, without changing the level of the sky.
 *
 * With fewer than [StarColorSettings.minStars] usable stars, or without red, green and blue channels,
 * a warning is logged and the unchanged image is returned.
 */
fun Image.calibrateStarColors(settings: StarColorSettings = StarColorSettings(), mask: Matrix? = null): Image {
    if (!channels.containsAll(RGB)) {
        Log.warn("whitebalance Stars: the image has no red, green and blue channels, the image is not changed")
        return this
    }
    val measurement = measureStarColors(this, settings, mask)
    if (measurement.usedStars < settings.minStars) {
        Log.warn("whitebalance Stars: only ${measurement.usedStars} usable stars (minStars ${settings.minStars}), the image is not changed")
        return this
    }
    val gains = measurement.toGains()
    Log.info(
        "  Star colours: %d stars, median R/G %.3f, B/G %.3f -> gains red %.3f, green %.3f, blue %.3f".format(
            Locale.ROOT, measurement.usedStars, measurement.redToGreen, measurement.blueToGreen, gains.red, gains.green, gains.blue
        )
    )
    return applyGainsAboveSky(gains, settings.saturationLimit, mask)
}

/**
 * Measures the color of the brightest unsaturated stars of a linear image with red, green and blue channels.
 * Stars of unusual color are ignored.
 */
fun measureStarColors(image: Image, settings: StarColorSettings, mask: Matrix? = null): StarColorMeasurement {
    val colors = collectStarColors(image, settings, mask)
    val used = rejectColorOutliers(colors)
    if (used.isEmpty()) return StarColorMeasurement(0, Double.NaN, Double.NaN)
    return StarColorMeasurement(
        used.size,
        used.map { it.redToGreen }.toDoubleArray().medianInplace(),
        used.map { it.blueToGreen }.toDoubleArray().medianInplace(),
    )
}

/**
 * Colors of the unsaturated stars of a linear image with red, green and blue channels, the brightest star first.
 * Stars of unusual color are not removed.
 */
internal fun collectStarColors(image: Image, settings: StarColorSettings, mask: Matrix? = null): List<StarColor> {
    val width = image.width
    val height = image.height
    val matrices = RGB.map { image[it] }

    // detection on the mean of the channels does not favour stars of one color
    val mean = FloatArray(width * height) { ((matrices[0][it] + matrices[1][it] + matrices[2][it]) / 3.0).toFloat() }
    val background = BackgroundModel(mean, width, height, null)
    val stars = detectStars(mean, width, height, background.map, background.noise, diagonalNeighbours = false, settings.starSigma)
        .sortedByDescending { it.amplitude }
        .take(MAX_CANDIDATES)

    val saturationLevels = matrices.map { settings.saturationLimit * maximum(it) }
    val radius = settings.apertureRadius
    val ring = ringOffsets(radius)
    val ringRadius = outerRingRadius(radius)

    val colors = mutableListOf<StarColor>()
    for (star in stars) {
        if (mask != null && mask[star.y, star.x] <= COVERED_THRESHOLD) continue
        if (star.x - ringRadius < 0 || star.x + ringRadius >= width || star.y - ringRadius < 0 || star.y + ringRadius >= height) continue

        val fluxes = matrices.indices.map { apertureFlux(matrices[it], star.x, star.y, radius, ring, saturationLevels[it]) }
        val (red, green, blue) = fluxes
        if (red == null || green == null || blue == null) continue
        colors += StarColor(red / green, blue / green, star.x, star.y)
    }
    return colors
}

/** Color of a star at the pixel ([x], [y]) of the image. */
internal class StarColor(val redToGreen: Double, val blueToGreen: Double, val x: Int = 0, val y: Int = 0) {
    val logRedToGreen = ln(redToGreen)
    val logBlueToGreen = ln(blueToGreen)
}

/** Iteratively removes the stars where the logarithm of one of the ratios is too far from the median. */
private fun rejectColorOutliers(colors: List<StarColor>): List<StarColor> {
    var current = colors
    repeat(MAX_CLIPPING_ITERATIONS) {
        if (current.isEmpty()) return current
        val redRange = acceptedRange(current.map { it.logRedToGreen })
        val blueRange = acceptedRange(current.map { it.logBlueToGreen })
        val accepted = current.filter { it.logRedToGreen in redRange && it.logBlueToGreen in blueRange }
        if (accepted.size == current.size) return current
        current = accepted
    }
    return current
}

private fun acceptedRange(values: List<Double>): ClosedFloatingPointRange<Double> {
    val median = values.toDoubleArray().medianInplace()
    val sigma = 1.4826 * values.map { abs(it - median) }.toDoubleArray().medianInplace()
    val deviation = max(CLIPPING_SIGMA * sigma, MIN_CLIPPING_DEVIATION)
    return median - deviation..median + deviation
}

/** Returns the factors that make the measured color neutral. The smallest one is exactly 1, so that saturated pixels are not darkened. */
fun StarColorMeasurement.toGains(): ColorGains {
    val red = 1.0 / redToGreen
    val blue = 1.0 / blueToGreen
    val smallest = minOf(red, 1.0, blue)
    return ColorGains(red / smallest, 1.0 / smallest, blue / smallest)
}

/**
 * Returns a new image where the light above the sky level of each channel is multiplied by the [gains], clipped at 1.
 * Values below 0 are not changed.
 *
 * Saturated star cores become white: the color fades out while the weakest channel rises from the [saturationLimit]
 * to 1, as fraction of the maximum of its channel. With a limit of 1 nothing is blended.
 */
fun Image.applyGainsAboveSky(gains: ColorGains, saturationLimit: Double = 1.0, mask: Matrix? = null): Image {
    val sources = RGB.map { this[it] }
    val factors = doubleArrayOf(gains.red, gains.green, gains.blue)
    val skies = skyLevels(sources, mask)
    val maxima = sources.map { maximum(it) }
    val blendCores = saturationLimit < 1.0 && maxima.all { it > 0.0 }

    val results = RGB.map { FloatMatrix(height, width) }
    val values = DoubleArray(RGB.size)
    for (index in 0 until width * height) {
        var weakest = 1.0
        for (i in values.indices) {
            val value = sources[i][index]
            values[i] = if (value < 0.0) value else min(1.0, skies[i] + factors[i] * (value - skies[i]))
            if (blendCores) weakest = min(weakest, value / maxima[i])
        }
        if (blendCores && weakest > saturationLimit) {
            val white = (weakest - saturationLimit) / (1.0 - saturationLimit)
            val brightest = values.max()
            for (i in values.indices) values[i] += white * (brightest - values[i])
        }
        for (i in values.indices) results[i][index] = values[i]
    }
    return MatrixImage(width, height, channels) { channel, _, _ ->
        val i = RGB.indexOf(channel)
        if (i >= 0) results[i] else this[channel].copy()
    }
}

/**
 * Sky level of every matrix: the median of the medians of the darkest quarter of the image tiles.
 * The tiles are selected on the mean of the [matrices], so that all levels are measured at the same places.
 * In contrast to the median of the image, a nebula that covers most of the image does not raise the level.
 */
private fun skyLevels(matrices: List<Matrix>, mask: Matrix? = null): DoubleArray {
    val rows = matrices[0].rows
    val cols = matrices[0].cols
    val tileSize = (min(rows, cols) / 8).coerceIn(16, 64)
    val tileRows = max(1, rows / tileSize)
    val tileCols = max(1, cols / tileSize)

    class Tile(val brightness: Double, val levels: List<Double>)

    val tiles = List(tileRows * tileCols) { tile ->
        val row0 = tile / tileCols * rows / tileRows
        val row1 = (tile / tileCols + 1) * rows / tileRows
        val col0 = tile % tileCols * cols / tileCols
        val col1 = (tile % tileCols + 1) * cols / tileCols
        fun medianOf(value: (Int, Int) -> Double): Double {
            val width = col1 - col0
            if (mask != null) {
                val covered = ArrayList<Double>()
                for (row in row0 until row1) for (col in col0 until col1) if (mask[row, col] > COVERED_THRESHOLD) covered.add(value(row, col))
                return if (covered.isEmpty()) Double.NaN else covered.toDoubleArray().medianInplace()
            }
            return DoubleArray((row1 - row0) * width) { value(row0 + it / width, col0 + it % width) }.medianInplace()
        }
        Tile(
            brightness = medianOf { row, col -> matrices.sumOf { it[row, col] } / matrices.size },
            levels = matrices.map { matrix -> medianOf { row, col -> matrix[row, col] } },
        )
    }
    // tiles without any covered pixel have no sky
    val usable = if (mask == null) tiles else tiles.filter { !it.brightness.isNaN() }.ifEmpty { tiles }
    val darkest = usable.sortedBy { it.brightness }.take((usable.size + 3) / 4)
    return DoubleArray(matrices.size) { i -> darkest.map { it.levels[i] }.toDoubleArray().medianInplace() }
}

private fun maximum(matrix: Matrix): Double {
    var result = Double.NEGATIVE_INFINITY
    for (i in 0 until matrix.rows * matrix.cols) if (matrix[i] > result) result = matrix[i]
    return result
}

internal fun outerRingRadius(apertureRadius: Int) = 3 * apertureRadius + 1

/** The (x, y) offsets of the pixels in the ring around a star, where the local background is measured. */
private fun ringOffsets(apertureRadius: Int): List<Pair<Int, Int>> {
    val inner = 2 * apertureRadius + 1
    val outer = outerRingRadius(apertureRadius)
    val offsets = mutableListOf<Pair<Int, Int>>()
    for (dy in -outer..outer) {
        for (dx in -outer..outer) {
            if (dx * dx + dy * dy in inner * inner..outer * outer) offsets += Pair(dx, dy)
        }
    }
    return offsets
}

/** Light of the star above the median of the [ring], or `null` if it is saturated or not positive. */
private fun apertureFlux(matrix: Matrix, starX: Int, starY: Int, radius: Int, ring: List<Pair<Int, Int>>, saturationLevel: Double): Double? {
    val sky = DoubleArray(ring.size) { matrix[starY + ring[it].second, starX + ring[it].first] }.medianInplace()
    var flux = 0.0
    for (y in starY - radius..starY + radius) {
        for (x in starX - radius..starX + radius) {
            val value = matrix[y, x]
            if (value > saturationLevel) return null
            flux += value - sky
        }
    }
    return if (flux > 0.0) flux else null
}
