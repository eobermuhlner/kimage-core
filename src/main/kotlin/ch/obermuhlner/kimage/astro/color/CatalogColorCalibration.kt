package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.matrix.Matrix
import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.astro.process.solvedCenter
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.math.medianInplace
import ch.obermuhlner.kimage.util.Log
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/** A star of a catalog with its position, brightness and color. */
data class CatalogColorStar(
    /** Right ascension in degrees. */
    val ra: Double,
    /** Declination in degrees. */
    val dec: Double,
    /** Gaia G magnitude. */
    val magnitude: Double,
    /** Gaia BP-RP color, `null` or NaN if the catalog has no color for the star. */
    val bpRp: Double?,
)

/** A star catalog with colors, such as Gaia DR3. */
interface ColorStarCatalog {
    /** Stars within [radius] degrees of ([ra], [dec]); an empty list if the catalog is not available. */
    fun getColorStars(ra: Double, dec: Double, radius: Double): List<CatalogColorStar>
}

/**
 * Settings of the white balance type `Catalog`.
 *
 * @property minStars with fewer matched stars the image is not changed
 * @property starSigma detection limit in multiples of the background noise
 * @property apertureRadius half size of the square in which the light of a star is measured
 * @property saturationLimit stars with a brighter pixel are ignored, as fraction of the maximum of each channel
 * @property minMagnitude brightest Gaia G magnitude that is used
 * @property maxMagnitude faintest Gaia G magnitude that is used
 * @property matchRadius maximal distance in pixels between a detected star and its catalog position
 * @property clippingSigma pairs whose color is farther from the median than this many sigma are ignored
 */
data class CatalogColorSettings(
    val minStars: Int = 20,
    val starSigma: Double = 10.0,
    val apertureRadius: Int = 3,
    val saturationLimit: Double = 0.9,
    val minMagnitude: Double = 8.0,
    val maxMagnitude: Double = 17.0,
    val matchRadius: Double = 3.0,
    val clippingSigma: Double = 2.5,
) {
    init {
        require(minStars >= 1) { "enhance.steps.whitebalance.minStars must be at least 1: $minStars" }
        require(starSigma > 0.0) { "enhance.steps.whitebalance.starSigma must be greater than 0: $starSigma" }
        require(apertureRadius in 1..20) { "enhance.steps.whitebalance.starApertureRadius must be between 1 and 20: $apertureRadius" }
        require(matchRadius > 0.0) { "enhance.steps.whitebalance.catalogMatchRadius must be greater than 0: $matchRadius" }
        require(clippingSigma > 0.0) { "enhance.steps.whitebalance.catalogClippingSigma must be greater than 0: $clippingSigma" }
    }
}

/**
 * Radius in degrees around the solved center that covers all corners of an image of [width] x [height] pixels,
 * derived from the plate scale of the [wcs]. `null` if the plate solution is incomplete.
 */
fun catalogSearchRadius(wcs: Map<String, String>, width: Int, height: Int): Double? {
    if (WCS_KEYS.any { wcs[it]?.toDoubleOrNull() == null }) return null
    val center = solvedCenter(wcs) ?: return null
    val converter = WCSConverter(wcs)
    var radius = 0.0
    for ((x, y) in listOf(0.0 to 0.0, width.toDouble() to 0.0, 0.0 to height.toDouble(), width.toDouble() to height.toDouble())) {
        val (ra, dec) = converter.convertXYToRADec(x, y)
        var deltaRa = abs(ra - center.first)
        if (deltaRa > 180.0) deltaRa = 360.0 - deltaRa
        radius = max(radius, hypot(deltaRa * cos(Math.toRadians(center.second)), dec - center.second))
    }
    return radius * SEARCH_RADIUS_MARGIN
}

/** Safety margin of the search radius for the distortion of the projection and for rounding. */
private const val SEARCH_RADIUS_MARGIN = 1.1

/** Expected ratios of the light of a star in the red and blue channel to the light in the green channel. */
data class ColorRatios(val redToGreen: Double, val blueToGreen: Double)

/** A star that was measured in the image and found in the catalog. */
internal class MatchedStar(val measured: StarColor, val catalog: CatalogColorStar)

/** Measured and expected color of one star. */
internal data class ColorPair(
    val measuredRedToGreen: Double,
    val measuredBlueToGreen: Double,
    val expectedRedToGreen: Double,
    val expectedBlueToGreen: Double,
)

/** Gaia BP-RP and effective temperature (K) of main sequence stars, the temperature decreases with BP-RP. */
private val BP_RP_TEMPERATURE = listOf(
    -0.3 to 20000.0,
    0.0 to 9700.0,
    0.2 to 8100.0,
    0.45 to 7200.0,
    0.6 to 6550.0,
    0.82 to 5772.0,
    1.0 to 5250.0,
    1.5 to 4350.0,
    1.85 to 3850.0,
    2.5 to 3400.0,
    3.0 to 3000.0,
    4.0 to 2700.0,
)

/** Centers and widths (nm) of the Gaussian response of a typical RGB sensor. */
private val SENSOR_RED = 600.0 to 30.0
private val SENSOR_GREEN = 535.0 to 30.0
private val SENSOR_BLUE = 460.0 to 30.0

private val SOLAR_RATIOS: ColorRatios by lazy { blackBodyRatios(5772.0) }

private fun temperatureOf(bpRp: Double): Double? {
    val first = BP_RP_TEMPERATURE.first()
    val last = BP_RP_TEMPERATURE.last()
    if (bpRp < first.first || bpRp > last.first) return null
    for (i in 1 until BP_RP_TEMPERATURE.size) {
        val (bpRp1, temperature1) = BP_RP_TEMPERATURE[i]
        if (bpRp <= bpRp1) {
            val (bpRp0, temperature0) = BP_RP_TEMPERATURE[i - 1]
            val t = (bpRp - bpRp0) / (bpRp1 - bpRp0)
            // linear in the inverse temperature, as the color of a black body
            return 1.0 / ((1.0 - t) / temperature0 + t / temperature1)
        }
    }
    return last.second
}

private fun blackBodyRatios(temperature: Double): ColorRatios {
    fun planck(wavelengthNm: Double): Double {
        val lambda = wavelengthNm * 1e-9
        return 1.0 / (lambda.pow(5) * (exp(1.4388e-2 / (lambda * temperature)) - 1.0))
    }
    fun response(band: Pair<Double, Double>): Double {
        var sum = 0.0
        var wavelength = 380.0
        while (wavelength <= 750.0) {
            val x = (wavelength - band.first) / band.second
            sum += planck(wavelength) * exp(-0.5 * x * x)
            wavelength += 5.0
        }
        return sum
    }
    val green = response(SENSOR_GREEN)
    return ColorRatios(response(SENSOR_RED) / green, response(SENSOR_BLUE) / green)
}

/**
 * Converts the Gaia BP-RP color of a star into the ratios that a typical RGB sensor records, relative to the sun
 * (BP-RP 0.82, ratios 1). Returns `null` for a missing or implausible color.
 */
fun bpRpToExpectedRatios(bpRp: Double?): ColorRatios? {
    if (bpRp == null || !bpRp.isFinite()) return null
    val temperature = temperatureOf(bpRp) ?: return null
    val ratios = blackBodyRatios(temperature)
    return ColorRatios(ratios.redToGreen / SOLAR_RATIOS.redToGreen, ratios.blueToGreen / SOLAR_RATIOS.blueToGreen)
}

/** Number of catalog stars that were dropped by [matchStars] because of a neighbour. */
internal class MatchStatistics(var withNeighbour: Int = 0)

/**
 * Finds the catalog star of each measured star: the nearest one within [radius] pixels, every star is used once.
 *
 * With an [isolationRadius] above 0, a catalog star with another catalog star closer than this many pixels is skipped.
 */
internal fun matchStars(
    detected: List<StarColor>,
    catalogStars: List<CatalogColorStar>,
    converter: WCSConverter,
    radius: Double,
    isolationRadius: Double = 0.0,
    statistics: MatchStatistics? = null,
): List<MatchedStar> {
    class Candidate(val distance: Double, val star: StarColor, val catalog: CatalogColorStar)

    val cellSize = radius.toInt().coerceAtLeast(1)
    val reach = ceil(radius / cellSize).toInt()
    val grid = HashMap<Pair<Int, Int>, MutableList<StarColor>>()
    for (star in detected) {
        grid.getOrPut(Pair(Math.floorDiv(star.x, cellSize), Math.floorDiv(star.y, cellSize))) { mutableListOf() } += star
    }

    // stars that the projection cannot represent (far side of the sky) get NaN and are skipped below
    val positions = catalogStars.map { converter.convertRADecToXYOrNull(it.ra, it.dec) ?: Pair(Double.NaN, Double.NaN) }
    val isolation = if (isolationRadius > 0.0) CatalogNeighbours(positions, isolationRadius) else null

    val candidates = mutableListOf<Candidate>()
    for ((index, catalogStar) in catalogStars.withIndex()) {
        val (x, y) = positions[index]
        if (!x.isFinite() || !y.isFinite()) continue
        val cellX = Math.floorDiv(floor(x).toInt(), cellSize)
        val cellY = Math.floorDiv(floor(y).toInt(), cellSize)
        val found = mutableListOf<Candidate>()
        for (cx in cellX - reach..cellX + reach) {
            for (cy in cellY - reach..cellY + reach) {
                for (star in grid[Pair(cx, cy)] ?: continue) {
                    val distance = hypot(star.x - x, star.y - y)
                    if (distance <= radius) found += Candidate(distance, star, catalogStar)
                }
            }
        }
        if (found.isEmpty()) continue
        if (isolation != null && isolation.hasNeighbour(index)) {
            if (statistics != null) statistics.withNeighbour++
            continue
        }
        candidates += found
    }

    val usedDetected = HashSet<StarColor>()
    val usedCatalog = HashSet<CatalogColorStar>()
    val matches = mutableListOf<MatchedStar>()
    for (candidate in candidates.sortedBy { it.distance }) {
        if (candidate.star in usedDetected || candidate.catalog in usedCatalog) continue
        usedDetected += candidate.star
        usedCatalog += candidate.catalog
        matches += MatchedStar(candidate.star, candidate.catalog)
    }
    return matches
}

/** Finds out which catalog stars have another catalog star closer than [radius] pixels. */
private class CatalogNeighbours(private val positions: List<Pair<Double, Double>>, private val radius: Double) {
    private val cellSize = ceil(radius).toInt().coerceAtLeast(1)
    private val grid = HashMap<Pair<Int, Int>, MutableList<Int>>()

    init {
        for ((index, position) in positions.withIndex()) {
            if (position.first.isFinite() && position.second.isFinite()) {
                grid.getOrPut(cell(position.first, position.second)) { mutableListOf() } += index
            }
        }
    }

    private fun cell(x: Double, y: Double) = Pair(Math.floorDiv(floor(x).toInt(), cellSize), Math.floorDiv(floor(y).toInt(), cellSize))

    fun hasNeighbour(index: Int): Boolean {
        val (x, y) = positions[index]
        val (cellX, cellY) = cell(x, y)
        for (cx in cellX - 1..cellX + 1) {
            for (cy in cellY - 1..cellY + 1) {
                for (other in grid[Pair(cx, cy)] ?: continue) {
                    if (other != index && hypot(positions[other].first - x, positions[other].second - y) < radius) return true
                }
            }
        }
        return false
    }
}

private const val MAX_CLIPPING_ITERATIONS = 5

/** Smaller deviations are never outliers: the spread of stars without noise is almost 0. */
private const val MIN_CLIPPING_DEVIATION = 0.001

/** Iteratively removes the pairs where the logarithm of the measured to expected color is too far from the median. */
internal fun clipColorOutliers(pairs: List<ColorPair>, sigma: Double, maxIterations: Int = MAX_CLIPPING_ITERATIONS): List<ColorPair> {
    fun acceptedRange(values: List<Double>): ClosedFloatingPointRange<Double> {
        val median = values.toDoubleArray().medianInplace()
        val spread = 1.4826 * values.map { abs(it - median) }.toDoubleArray().medianInplace()
        val deviation = max(sigma * spread, MIN_CLIPPING_DEVIATION)
        return median - deviation..median + deviation
    }

    var current = pairs
    repeat(maxIterations) {
        if (current.isEmpty()) return current
        val redRange = acceptedRange(current.map { ln(it.measuredRedToGreen / it.expectedRedToGreen) })
        val blueRange = acceptedRange(current.map { ln(it.measuredBlueToGreen / it.expectedBlueToGreen) })
        val accepted = current.filter {
            ln(it.measuredRedToGreen / it.expectedRedToGreen) in redRange && ln(it.measuredBlueToGreen / it.expectedBlueToGreen) in blueRange
        }
        if (accepted.size == current.size) return current
        current = accepted
    }
    return current
}

/**
 * Fits the gains that bring the measured colors to the expected colors: the median of the ratio of measured to
 * expected color, after iterative sigma clipping of the pairs ([clippingSigma] multiples of the robust spread).
 * Returns `null` with fewer than [minPairs] pairs, before or after the clipping.
 */
internal fun fitGains(
    pairs: List<ColorPair>,
    minPairs: Int,
    clippingSigma: Double = 2.5,
    maxIterations: Int = MAX_CLIPPING_ITERATIONS,
): ColorGains? {
    if (pairs.isEmpty() || pairs.size < minPairs) return null
    val used = clipColorOutliers(pairs, clippingSigma, maxIterations)
    if (used.isEmpty() || used.size < minPairs) return null
    val red = used.map { it.measuredRedToGreen / it.expectedRedToGreen }.toDoubleArray().medianInplace()
    val blue = used.map { it.measuredBlueToGreen / it.expectedBlueToGreen }.toDoubleArray().medianInplace()
    if (!(red > 0.0 && blue > 0.0 && red.isFinite() && blue.isFinite())) return null
    return StarColorMeasurement(used.size, red, blue).toGains()
}

/** Robust spread (as fraction) of the measured colors around the expected colors: red and blue. */
private fun colorSpread(pairs: List<ColorPair>): Pair<Double, Double> {
    fun spread(values: List<Double>): Double {
        val median = values.toDoubleArray().medianInplace()
        return 1.4826 * values.map { abs(it - median) }.toDoubleArray().medianInplace()
    }
    return Pair(
        spread(pairs.map { ln(it.measuredRedToGreen / it.expectedRedToGreen) }),
        spread(pairs.map { ln(it.measuredBlueToGreen / it.expectedBlueToGreen) }),
    )
}

private val WCS_KEYS = listOf("CRPIX1", "CRPIX2", "CRVAL1", "CRVAL2", "CDELT1", "CDELT2", "CROTA1", "CROTA2", "CD1_1", "CD1_2", "CD2_1", "CD2_2")

/**
 * Calibrates the colors of the stars of a linear image with the colors of the same stars in a [catalog].
 *
 * Without red, green and blue channels, without plate solution ([wcs]) or without catalog stars
 * a warning is logged and the same image instance is returned.
 */
fun Image.calibrateCatalogColors(wcs: Map<String, String>?, catalog: ColorStarCatalog, settings: CatalogColorSettings = CatalogColorSettings(), wcsMissingReason: String? = null, mask: Matrix? = null): Image {
    if (!channels.containsAll(listOf(Channel.Red, Channel.Green, Channel.Blue))) {
        Log.warn("whitebalance Catalog: the image has no red, green and blue channels, the image is not changed")
        return this
    }
    if (wcs == null) {
        Log.warn("whitebalance Catalog: no plate solution is available${wcsMissingReason?.let { " ($it)" } ?: ""}, the image is not changed")
        return this
    }
    val center = solvedCenter(wcs)
    if (center == null) {
        Log.warn("whitebalance Catalog: the plate solution has no position, the image is not changed")
        return this
    }
    val searchRadius = catalogSearchRadius(wcs, width, height)
    if (searchRadius == null) {
        Log.warn("whitebalance Catalog: the plate solution is incomplete, the image is not changed")
        return this
    }
    val stars = catalog.getColorStars(center.first, center.second, searchRadius)
    if (stars.isEmpty()) {
        Log.warn("whitebalance Catalog: the catalog returned no stars, the image is not changed")
        return this
    }
    val converter = WCSConverter(wcs)

    val measured = collectStarColors(this, StarColorSettings(settings.minStars, settings.starSigma, settings.apertureRadius, settings.saturationLimit), mask)
    val statistics = MatchStatistics()
    val matches = matchStars(measured, stars, converter, settings.matchRadius, outerRingRadius(settings.apertureRadius).toDouble(), statistics)
    var outsideMagnitude = 0
    var withoutColor = 0
    val pairs = mutableListOf<ColorPair>()
    for (match in matches) {
        val magnitude = match.catalog.magnitude
        if (!(magnitude >= settings.minMagnitude && magnitude <= settings.maxMagnitude)) {
            outsideMagnitude++
            continue
        }
        val expected = bpRpToExpectedRatios(match.catalog.bpRp)
        if (expected == null) {
            withoutColor++
            continue
        }
        pairs += ColorPair(match.measured.redToGreen, match.measured.blueToGreen, expected.redToGreen, expected.blueToGreen)
    }
    val used = clipColorOutliers(pairs, settings.clippingSigma)
    val gains = if (pairs.size < settings.minStars) null else fitGains(pairs, settings.minStars, settings.clippingSigma)
    if (gains == null) {
        Log.warn("whitebalance Catalog: only ${pairs.size} matched stars (minStars ${settings.minStars}), the image is not changed")
        return this
    }
    val (redSpread, blueSpread) = colorSpread(used)
    Log.info(
        "  Catalog colours: %d matched stars (rejected: %d outside the magnitude range, %d without color, %d with a neighbour, %d color outliers), spread R/G %.3f, B/G %.3f -> gains red %.3f, green %.3f, blue %.3f".format(
            Locale.ROOT, pairs.size, outsideMagnitude, withoutColor, statistics.withNeighbour, pairs.size - used.size,
            redSpread, blueSpread, gains.red, gains.green, gains.blue
        )
    )
    return applyGainsAboveSky(gains, settings.saturationLimit, mask)
}
