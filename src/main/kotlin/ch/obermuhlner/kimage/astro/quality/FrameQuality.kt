package ch.obermuhlner.kimage.astro.quality

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Star based quality of a single (linear, not stretched) frame.
 *
 * @property starCount number of stars detected at least 5 sigma above the background
 * @property measuredStarCount number of bright, isolated, unsaturated stars used to measure [fwhm] and [roundness]
 * @property fwhm median full width at half maximum of the measured stars, in pixels of the frame
 * @property roundness median ratio of minor to major axis of the measured stars (1.0 = round)
 * @property background median background level
 * @property noise background noise (standard deviation)
 * @property snr median signal to noise ratio of the measured stars
 */
data class FrameQuality(
    val starCount: Int,
    val measuredStarCount: Int,
    val fwhm: Double,
    val roundness: Double,
    val background: Double,
    val noise: Double,
    val snr: Double,
) {
    /** Higher is better: sharp and round stars. */
    val score: Double
        get() = if (measuredStarCount == 0 || !fwhm.isFinite() || fwhm <= 0.0) 0.0 else roundness / fwhm
}

/** How much every frame contributes to the stacked image, see [frameWeights]. */
enum class FrameWeighting {
    /** All frames are equal. */
    None,
    /** Inverse variance of the background noise. */
    Noise,
    /** Inverse square of the star size. */
    Fwhm,
    /** Star sharpness and roundness divided by the background noise, squared. */
    Quality;

    /** Whether the weight also depends on the light that the frame lost, if it is known. */
    val usesTransparency: Boolean
        get() = this == Noise || this == Quality
}

/**
 * Returns the stacking weight of every frame, with a mean of 1.
 *
 * Frames that cannot be measured get the lowest weight of the other frames.
 *
 * @param transparencies the brightness of every frame relative to the reference, if the frames are scaled to the
 * brightness of the reference before they are stacked. Scaling a frame amplifies its noise by 1 / transparency,
 * so weights based on the noise are multiplied by the squared transparency.
 */
fun frameWeights(qualities: List<FrameQuality>, weighting: FrameWeighting, transparencies: List<Double>? = null): List<Double> {
    require(transparencies == null || transparencies.size == qualities.size) {
        "${transparencies?.size} transparencies for ${qualities.size} frames"
    }
    val raw = qualities.mapIndexed { index, quality ->
        val transparency = if (weighting.usesTransparency) transparencies?.get(index) ?: 1.0 else 1.0
        val weight = when (weighting) {
            FrameWeighting.None -> 1.0
            FrameWeighting.Noise -> 1.0 / (quality.noise * quality.noise)
            FrameWeighting.Fwhm -> if (quality.measuredStarCount == 0) 0.0 else 1.0 / (quality.fwhm * quality.fwhm)
            FrameWeighting.Quality -> (quality.score / quality.noise).let { it * it }
        } * transparency * transparency
        if (weight.isFinite() && weight > 0.0) weight else null
    }
    val lowest = raw.filterNotNull().minOrNull() ?: return List(qualities.size) { 1.0 }
    val weights = raw.map { it ?: lowest }
    val mean = weights.average()
    return weights.map { it / mean }
}

/**
 * Returns the index of the best frame to use as alignment reference.
 *
 * Only frames with at least half the star count of the frame with the most stars are considered
 * (a sharp frame with few stars is usually affected by clouds or haze),
 * among those the frame with the highest [FrameQuality.score] is selected.
 */
fun selectBestFrame(qualities: List<FrameQuality>, minRelativeStarCount: Double = 0.5): Int {
    val measured = qualities.indices.filter { qualities[it].measuredStarCount > 0 && qualities[it].fwhm.isFinite() }
    if (measured.isEmpty()) return 0
    val maxStarCount = measured.maxOf { qualities[it].starCount }
    return measured
        .filter { qualities[it].starCount >= maxStarCount * minRelativeStarCount }
        .maxBy { qualities[it].score }
}

/**
 * Limits for [rejectFrames], all relative to the median of the frames (star count and SNR: of the session).
 *
 * @property maxFwhmRatio frames with a FWHM above this factor times the median FWHM are rejected (soft focus, bad seeing)
 * @property minRoundnessRatio frames with a roundness below this factor times the median roundness are rejected (trailed stars)
 * @property minStarCountRatio frames with fewer stars than this factor times the median star count are rejected (clouds, haze)
 * @property minSnrRatio frames with a star SNR below this factor times the median SNR are rejected (clouds, haze, bright sky)
 */
data class RejectionCriteria(
    val maxFwhmRatio: Double = 1.8,
    val minRoundnessRatio: Double = 0.8,
    val minStarCountRatio: Double = 0.5,
    val minMeasuredStars: Int = 10,
    val minSnrRatio: Double = 0.5,
)

/**
 * Returns for every frame the reason why it is rejected, or `null` if it is accepted.
 *
 * The limits are relative to the median of the frames with measured stars, so a whole session with slightly soft
 * or elongated stars is not rejected.
 * Nothing is rejected with fewer than 3 frames or if the median frame has fewer than
 * [RejectionCriteria.minMeasuredStars] measured stars, because the statistics would not be meaningful.
 *
 * With [sessions] (the session name of every frame) the star count and SNR are compared with the median of the session,
 * because they depend on the sky brightness of the night. FWHM and roundness are compared with the median of all frames,
 * because soft or trailed stars blur the stack whatever the reason. The frames of a session with fewer than 3 frames
 * are compared with the median of all frames. The reason states which median was used.
 */
fun rejectFrames(qualities: List<FrameQuality>, criteria: RejectionCriteria = RejectionCriteria(), sessions: List<String?>? = null): List<String?> {
    val accepted = List<String?>(qualities.size) { null }
    if (qualities.size < 3) return accepted
    if (qualities.map { it.measuredStarCount.toDouble() }.medianOrNaN() < criteria.minMeasuredStars) return accepted
    val measured = qualities.filter { isMeasured(it) }
    if (measured.isEmpty()) return accepted

    val medianFwhm = measured.map { it.fwhm }.medianOrNaN()
    val medianRoundness = measured.map { it.roundness }.medianOrNaN()
    val hasSessions = sessions != null && sessions.any { it != null }
    val allFrames = if (hasSessions) " of all frames" else ""
    val allSignal = SignalMedians(qualities, allFrames)
    val sessionSignal = if (!hasSessions) emptyMap() else qualities.indices.groupBy { sessions!![it] }
        .filter { (session, indices) -> session != null && indices.size >= 3 }
        .mapValues { (session, indices) -> SignalMedians(indices.map { qualities[it] }, " of session $session") }

    return qualities.mapIndexed { index, quality ->
        val signal = sessionSignal[sessions?.get(index)] ?: allSignal
        when {
            !isMeasured(quality) ->
                "no measurable stars"
            quality.snr < criteria.minSnrRatio * signal.snr ->
                String.format("SNR %.1f < %.0f%% of median SNR %.1f", quality.snr, criteria.minSnrRatio * 100, signal.snr) + signal.source
            quality.starCount < criteria.minStarCountRatio * signal.starCount ->
                String.format("%d stars < %.0f%% of median %.0f stars", quality.starCount, criteria.minStarCountRatio * 100, signal.starCount) + signal.source
            quality.fwhm > criteria.maxFwhmRatio * medianFwhm ->
                String.format("FWHM %.2f > %.2f x median FWHM %.2f", quality.fwhm, criteria.maxFwhmRatio, medianFwhm) + allFrames
            quality.roundness < criteria.minRoundnessRatio * medianRoundness ->
                String.format("roundness %.2f < %.2f x median roundness %.2f", quality.roundness, criteria.minRoundnessRatio, medianRoundness) + allFrames
            else -> null
        }
    }
}

private fun isMeasured(quality: FrameQuality): Boolean =
    quality.measuredStarCount > 0 && quality.fwhm.isFinite() && quality.roundness.isFinite()

/** The median star count and SNR of the [qualities], [source] describes these frames in a reason. */
private class SignalMedians(qualities: List<FrameQuality>, val source: String) {
    val starCount: Double = qualities.map { it.starCount.toDouble() }.medianOrNaN()
    val snr: Double = qualities.filter { isMeasured(it) }.map { it.snr }.medianOrNaN()
}

/**
 * Analyzes the star quality of a frame.
 *
 * For a color filter array frame ([cfaPattern] not `null`) the two green pixels of every 2x2 cell are averaged
 * (no debayering needed), the results are reported in pixels of the full resolution frame.
 * Otherwise the green channel (or the gray channel of a monochrome image) is analyzed.
 */
fun analyzeFrameQuality(image: Image, cfaPattern: BayerPattern? = null): FrameQuality =
    analyzeFrameQuality(qualitySamples(image, cfaPattern))

/** Median background level of a frame, the same measurement as [FrameQuality.background] but without analyzing the stars. */
fun measureBackground(image: Image, cfaPattern: BayerPattern? = null): Double {
    val samples = qualitySamples(image, cfaPattern)
    return BackgroundModel(samples.data, samples.width, samples.height, samples.isSample).background
}

/**
 * The pixels of the channel that is analyzed.
 *
 * @property isSample `null` if every pixel is a measurement, otherwise only the pixels marked `true` are real measurements
 *   (the green pixels of a color filter array), the others are interpolated
 */
private class QualitySamples(val data: FloatArray, val width: Int, val height: Int, val isSample: BooleanArray?)

private fun qualitySamples(image: Image, cfaPattern: BayerPattern?): QualitySamples {
    if (cfaPattern != null) {
        val mosaic = image[image.channels.first()]
        val width = mosaic.cols
        val height = mosaic.rows
        // green pixels are where (x + y) is odd for RGGB/BGGR and even for GBRG/GRBG
        val greenParity = when (cfaPattern) {
            BayerPattern.RGGB, BayerPattern.BGGR -> 1
            BayerPattern.GBRG, BayerPattern.GRBG -> 0
        }
        val raw = FloatArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                raw[y * width + x] = mosaic[y, x].toFloat()
            }
        }
        val isGreen = BooleanArray(width * height) { index -> ((index % width) + (index / width)) % 2 == greenParity }
        // red and blue pixels get the average of their green neighbours (only used for detection and background)
        val data = FloatArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (isGreen[index]) {
                    data[index] = raw[index]
                } else {
                    var sum = 0.0f
                    var count = 0
                    if (x > 0) { sum += raw[index - 1]; count++ }
                    if (x < width - 1) { sum += raw[index + 1]; count++ }
                    if (y > 0) { sum += raw[index - width]; count++ }
                    if (y < height - 1) { sum += raw[index + width]; count++ }
                    data[index] = sum / count
                }
            }
        }
        return QualitySamples(data, width, height, isGreen)
    }

    val channel = when {
        image.channels.contains(Channel.Green) -> Channel.Green
        image.channels.contains(Channel.Gray) -> Channel.Gray
        else -> image.channels.first()
    }
    return qualitySamples(image[channel])
}

/** Analyzes the star quality of a single channel frame, see [analyzeFrameQuality]. */
fun analyzeFrameQuality(matrix: Matrix, pixelScale: Double = 1.0): FrameQuality =
    analyzeFrameQuality(qualitySamples(matrix), pixelScale)

private fun qualitySamples(matrix: Matrix): QualitySamples {
    val width = matrix.cols
    val height = matrix.rows
    val data = FloatArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            data[y * width + x] = matrix[y, x].toFloat()
        }
    }
    return QualitySamples(data, width, height, null)
}

private const val DETECTION_SIGMA = 5.0
private const val NEIGHBOUR_FRACTION = 0.1
private const val MIN_BRIGHT_NEIGHBOURS = 2
private const val MAX_MEASURED_STARS = 100
private const val SATURATION_FRACTION = 0.98
private const val ISOLATION_BRIGHTNESS_RATIO = 0.1
private val GAUSSIAN_FWHM = 2.0 * sqrt(2.0 * ln(2.0))

internal class Candidate(val x: Int, val y: Int, val amplitude: Double, val peak: Double)

private fun analyzeFrameQuality(samples: QualitySamples, pixelScale: Double = 1.0): FrameQuality {
    val data = samples.data
    val width = samples.width
    val height = samples.height
    val isSample = samples.isSample
    val backgroundModel = BackgroundModel(data, width, height, isSample)
    val noise = backgroundModel.noise
    val background = backgroundModel.background

    var maxValue = Float.NEGATIVE_INFINITY
    for (v in data) if (v > maxValue) maxValue = v

    val candidates = detectStars(data, width, height, backgroundModel.map, noise, diagonalNeighbours = isSample != null)
    val grid = CandidateGrid(candidates, width, height)

    val fwhms = mutableListOf<Double>()
    val roundnesses = mutableListOf<Double>()
    val snrs = mutableListOf<Double>()
    for (candidate in candidates.sortedByDescending { it.amplitude }) {
        if (fwhms.size >= MAX_MEASURED_STARS) break
        if (isSaturated(data, width, candidate, SATURATION_FRACTION * maxValue)) continue

        val shape = measureStar(data, width, height, backgroundModel.map, isSample, candidate) ?: continue
        // the Gaussian weight makes stars further away than 2 FWHM irrelevant
        val isolationRadius = max(3.0, 2.0 * shape.fwhmPixels)
        if (grid.hasBrightNeighbour(candidate, isolationRadius, ISOLATION_BRIGHTNESS_RATIO * candidate.amplitude)) continue

        val cxx = shape.cxx * pixelScale * pixelScale
        val cyy = shape.cyy * pixelScale * pixelScale
        val cxy = shape.cxy * pixelScale * pixelScale
        val trace = cxx + cyy
        val det = cxx * cyy - cxy * cxy
        val discriminant = sqrt(max(0.0, trace * trace / 4.0 - det))
        val major = trace / 2.0 + discriminant
        val minor = trace / 2.0 - discriminant
        if (minor <= 0.0) continue

        val fwhm = GAUSSIAN_FWHM * (major * minor).pow(0.25)
        if (fwhm < 1.0) continue // hot pixel or cosmic ray

        fwhms += fwhm
        roundnesses += sqrt(minor / major)
        snrs += shape.flux / (noise * sqrt(shape.apertureSize.toDouble()))
    }

    return FrameQuality(
        starCount = candidates.size,
        measuredStarCount = fwhms.size,
        fwhm = fwhms.medianOrNaN(),
        roundness = roundnesses.medianOrNaN(),
        background = background,
        noise = noise,
        snr = snrs.medianOrNaN(),
    )
}

private fun List<Double>.medianOrNaN(): Double {
    if (isEmpty()) return Double.NaN
    val sorted = sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
}

/**
 * Smooth background (sigma clipped median of tiles, bilinearly interpolated) and noise (median of the tile noise).
 * Only the [isSample] pixels are used (interpolated pixels have less noise).
 */
internal class BackgroundModel(data: FloatArray, private val width: Int, private val height: Int, isSample: BooleanArray?) {
    val map: FloatArray
    val background: Double
    val noise: Double

    init {
        val tileSize = (min(width, height) / 8).coerceIn(16, 64)
        val tilesX = max(1, width / tileSize)
        val tilesY = max(1, height / tileSize)
        val tileWidth = width.toDouble() / tilesX
        val tileHeight = height.toDouble() / tilesY
        val tileBackground = DoubleArray(tilesX * tilesY)
        val tileNoise = DoubleArray(tilesX * tilesY)

        for (ty in 0 until tilesY) {
            for (tx in 0 until tilesX) {
                val x0 = (tx * tileWidth).toInt()
                val x1 = ((tx + 1) * tileWidth).toInt()
                val y0 = (ty * tileHeight).toInt()
                val y1 = ((ty + 1) * tileHeight).toInt()
                // with a color filter array every second pixel is a sample: step 3 keeps a regular subsample of them
                val step = if ((x1 - x0) * (y1 - y0) > 2048) (if (isSample != null) 3 else 2) else 1
                val values = FloatArray(((x1 - x0 + step - 1) / step) * ((y1 - y0 + step - 1) / step))
                var n = 0
                for (y in y0 until y1 step step) {
                    for (x in x0 until x1 step step) {
                        val index = y * width + x
                        if (isSample == null || isSample[index]) values[n++] = data[index]
                    }
                }
                val (median, sigma) = sigmaClippedMedian(values, n)
                tileBackground[ty * tilesX + tx] = median
                tileNoise[ty * tilesX + tx] = sigma
            }
        }

        background = tileBackground.sortedArray().let { it[it.size / 2] }
        noise = tileNoise.sortedArray().let { it[it.size / 2] }.coerceAtLeast(1e-9)

        map = FloatArray(width * height)
        for (y in 0 until height) {
            val fy = ((y + 0.5) / tileHeight - 0.5).coerceIn(0.0, tilesY - 1.0)
            val ty0 = fy.toInt().coerceAtMost(tilesY - 1)
            val ty1 = min(ty0 + 1, tilesY - 1)
            val wy = fy - ty0
            for (x in 0 until width) {
                val fx = ((x + 0.5) / tileWidth - 0.5).coerceIn(0.0, tilesX - 1.0)
                val tx0 = fx.toInt().coerceAtMost(tilesX - 1)
                val tx1 = min(tx0 + 1, tilesX - 1)
                val wx = fx - tx0
                val top = tileBackground[ty0 * tilesX + tx0] * (1 - wx) + tileBackground[ty0 * tilesX + tx1] * wx
                val bottom = tileBackground[ty1 * tilesX + tx0] * (1 - wx) + tileBackground[ty1 * tilesX + tx1] * wx
                map[y * width + x] = (top * (1 - wy) + bottom * wy).toFloat()
            }
        }
    }

}

/** Median and MAD based standard deviation, iteratively ignoring values beyond 3 sigma (stars). */
internal fun sigmaClippedMedian(values: FloatArray, count: Int): Pair<Double, Double> {
    var current = values.copyOf(count)
    var median = 0.0
    var sigma = 0.0
    repeat(3) {
        current.sort()
        if (current.isEmpty()) return Pair(median, sigma)
        median = current[current.size / 2].toDouble()
        val deviations = FloatArray(current.size) { kotlin.math.abs(current[it] - median).toFloat() }
        deviations.sort()
        sigma = 1.4826 * deviations[deviations.size / 2]
        if (sigma <= 0.0) return Pair(median, sigma)
        val low = median - 3.0 * sigma
        val high = median + 3.0 * sigma
        current = current.filter { it >= low && it <= high }.toFloatArray()
    }
    return Pair(median, sigma)
}

/**
 * Detects local maxima at least [sigma] times the [noise] above the [background].
 * Hot pixels and cosmic rays are rejected: at least [MIN_BRIGHT_NEIGHBOURS] of the 4 direct neighbours of a star
 * must be brighter than [NEIGHBOUR_FRACTION] of its amplitude (and than the noise).
 * For a color filter array the 4 [diagonalNeighbours] are used, because they are measured green pixels.
 */
internal fun detectStars(
    data: FloatArray,
    width: Int,
    height: Int,
    background: FloatArray,
    noise: Double,
    diagonalNeighbours: Boolean,
    sigma: Double = DETECTION_SIGMA,
): List<Candidate> {
    val neighbourOffsets = if (diagonalNeighbours) {
        intArrayOf(-width - 1, -width + 1, width - 1, width + 1)
    } else {
        intArrayOf(-1, 1, -width, width)
    }
    val candidates = mutableListOf<Candidate>()
    val detectionThreshold = sigma * noise
    for (y in 1 until height - 1) {
        for (x in 1 until width - 1) {
            val index = y * width + x
            val value = data[index]
            val bg = background[index]
            val amplitude = (value - bg).toDouble()
            if (amplitude < detectionThreshold) continue

            var isLocalMax = true
            loop@ for (dy in -1..1) {
                for (dx in -1..1) {
                    if (dx == 0 && dy == 0) continue
                    val neighbour = data[index + dy * width + dx]
                    // among equal values only the first in scan order is a maximum (saturated plateaus)
                    if (neighbour > value || (neighbour == value && (dy < 0 || (dy == 0 && dx < 0)))) {
                        isLocalMax = false
                        break@loop
                    }
                }
            }
            if (!isLocalMax) continue

            val neighbourThreshold = max(NEIGHBOUR_FRACTION * amplitude, noise)
            var brightNeighbours = 0
            for (offset in neighbourOffsets) {
                val neighbourIndex = index + offset
                if (data[neighbourIndex] - background[neighbourIndex] > neighbourThreshold) brightNeighbours++
            }
            if (brightNeighbours >= MIN_BRIGHT_NEIGHBOURS) {
                candidates += Candidate(x, y, amplitude, value.toDouble())
            }
        }
    }
    return candidates
}

/** A star is saturated if it has a flat top: at least 2 pixels around the peak are at the saturation level. */
private fun isSaturated(data: FloatArray, width: Int, candidate: Candidate, saturationLevel: Double): Boolean {
    if (candidate.peak < saturationLevel) return false
    var count = 0
    for (dy in -1..1) {
        for (dx in -1..1) {
            if (data[(candidate.y + dy) * width + candidate.x + dx] >= saturationLevel) count++
        }
    }
    return count >= 2
}

internal class CandidateGrid(candidates: List<Candidate>, width: Int, height: Int) {
    private val cellSize = 16
    private val cellsX = width / cellSize + 1
    private val cells = Array((height / cellSize + 1) * cellsX) { mutableListOf<Candidate>() }

    init {
        for (candidate in candidates) {
            cells[(candidate.y / cellSize) * cellsX + candidate.x / cellSize] += candidate
        }
    }

    fun hasBrightNeighbour(candidate: Candidate, radius: Double, minAmplitude: Double): Boolean {
        val cellRadius = ceil(radius / cellSize).toInt()
        val cellX = candidate.x / cellSize
        val cellY = candidate.y / cellSize
        val radius2 = radius * radius
        for (cy in cellY - cellRadius..cellY + cellRadius) {
            for (cx in cellX - cellRadius..cellX + cellRadius) {
                if (cx < 0 || cx >= cellsX || cy < 0 || cy * cellsX + cx >= cells.size) continue
                for (other in cells[cy * cellsX + cx]) {
                    if (other === candidate || other.amplitude < minAmplitude) continue
                    val dx = (other.x - candidate.x).toDouble()
                    val dy = (other.y - candidate.y).toDouble()
                    if (dx * dx + dy * dy < radius2) return true
                }
            }
        }
        return false
    }
}

/** Variance of a Gaussian with the half maximum width of the candidate along x and y. */
private fun initialVariance(data: FloatArray, width: Int, height: Int, background: FloatArray, candidate: Candidate): Double {
    val halfMax = candidate.amplitude / 2.0
    fun above(x: Int, y: Int): Boolean {
        val index = y * width + x
        return data[index] - background[index] > halfMax
    }
    var left = 0
    while (candidate.x - left - 1 >= 0 && above(candidate.x - left - 1, candidate.y) && left < 20) left++
    var right = 0
    while (candidate.x + right + 1 < width && above(candidate.x + right + 1, candidate.y) && right < 20) right++
    var up = 0
    while (candidate.y - up - 1 >= 0 && above(candidate.x, candidate.y - up - 1) && up < 20) up++
    var down = 0
    while (candidate.y + down + 1 < height && above(candidate.x, candidate.y + down + 1) && down < 20) down++
    // half maximum width (in pixels, +1 for the peak pixel) to Gaussian sigma
    val halfMaxWidth = (left + right + up + down) / 2.0 + 1.0
    val sigma = halfMaxWidth / GAUSSIAN_FWHM
    return (sigma * sigma).coerceIn(0.5, 50.0)
}

internal class StarShape(
    val centerX: Double,
    val centerY: Double,
    val cxx: Double,
    val cyy: Double,
    val cxy: Double,
    val fwhmPixels: Double,
    val flux: Double,
    val apertureSize: Int,
)

/**
 * Adaptive Gaussian weighted second moments: the weight is iteratively matched to the star,
 * then the star covariance is recovered from the weighted moments `M` and the weight covariance `S` as `(M⁻¹ - S⁻¹)⁻¹`.
 * This is exact for Gaussian stars and suppresses the noise of the outer pixels.
 */
internal fun measureStar(data: FloatArray, width: Int, height: Int, background: FloatArray, isSample: BooleanArray?, candidate: Candidate): StarShape? {
    var centerX = candidate.x.toDouble()
    var centerY = candidate.y.toDouble()
    var weightVariance = initialVariance(data, width, height, background, candidate)
    var widenings = 0
    var cxx = 0.0
    var cyy = 0.0
    var cxy = 0.0
    var converged = false

    for (iteration in 0 until 40) {
        // star times weight is below 1e-4 of its peak beyond 3 sigma
        val radius = ceil(3.0 * sqrt(weightVariance)).toInt().coerceIn(2, 30)
        val ix = centerX.roundToInt()
        val iy = centerY.roundToInt()
        if (ix - radius < 0 || iy - radius < 0 || ix + radius >= width || iy + radius >= height) return null

        var s0 = 0.0
        var sx = 0.0
        var sy = 0.0
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        val radius2 = (radius * radius).toDouble()
        for (y in iy - radius..iy + radius) {
            val dy = y - centerY
            for (x in ix - radius..ix + radius) {
                val dx = x - centerX
                val d2 = dx * dx + dy * dy
                if (d2 > radius2) continue
                val index = y * width + x
                if (isSample != null && !isSample[index]) continue
                val value = (data[index] - background[index]).toDouble()
                val weighted = value * exp(-d2 / (2.0 * weightVariance))
                s0 += weighted
                sx += weighted * dx
                sy += weighted * dy
                sxx += weighted * dx * dx
                syy += weighted * dy * dy
                sxy += weighted * dx * dy
            }
        }
        if (s0 <= 0.0) return null

        val mx = sx / s0
        val my = sy / s0
        val mxx = sxx / s0 - mx * mx
        val myy = syy / s0 - my * my
        val mxy = sxy / s0 - mx * my
        centerX += mx
        centerY += my
        if (kotlin.math.abs(centerX - candidate.x) > 3.0 || kotlin.math.abs(centerY - candidate.y) > 3.0) return null

        val detM = mxx * myy - mxy * mxy
        if (mxx <= 0.0 || detM <= 0.0) return null
        // A = M⁻¹ - S⁻¹
        val a11 = myy / detM - 1.0 / weightVariance
        val a22 = mxx / detM - 1.0 / weightVariance
        val a12 = -mxy / detM
        val detA = a11 * a22 - a12 * a12
        if (a11 <= 0.0 || detA <= 0.0) {
            // for a star the weighted moments are always smaller than the weight, this happens with noise or neighbours:
            // retry with a wider weight a few times
            widenings++
            if (widenings > 3) return null
            weightVariance *= 1.5
            continue
        }
        cxx = a22 / detA
        cyy = a11 / detA
        cxy = -a12 / detA

        // damped: recovering C from M is unstable while the weight is still far from the star size
        val newWeightVariance = ((cxx + cyy) / 2.0).coerceIn(weightVariance / 1.5, weightVariance * 1.5).coerceIn(0.25, 200.0)
        val change = kotlin.math.abs(newWeightVariance - weightVariance) / weightVariance
        weightVariance = newWeightVariance
        if (change < 1e-4 && kotlin.math.abs(mx) + kotlin.math.abs(my) < 1e-3) {
            converged = true
            break
        }
    }
    if (!converged) return null

    val sigma = sqrt(max(1e-9, sqrt(max(0.0, cxx * cyy - cxy * cxy))))
    val fwhmPixels = GAUSSIAN_FWHM * sigma
    val apertureRadius = max(2.0, 1.5 * fwhmPixels)
    val ix = centerX.roundToInt()
    val iy = centerY.roundToInt()
    val r = ceil(apertureRadius).toInt()
    var flux = 0.0
    var apertureSize = 0
    for (y in max(0, iy - r)..min(height - 1, iy + r)) {
        for (x in max(0, ix - r)..min(width - 1, ix + r)) {
            val dx = x - centerX
            val dy = y - centerY
            if (dx * dx + dy * dy > apertureRadius * apertureRadius) continue
            val index = y * width + x
            if (isSample != null && !isSample[index]) continue
            flux += data[index] - background[index]
            apertureSize++
        }
    }
    return StarShape(centerX, centerY, cxx, cyy, cxy, fwhmPixels, flux, apertureSize)
}
