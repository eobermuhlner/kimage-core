package ch.obermuhlner.kimage.astro.quality

import ch.obermuhlner.kimage.astro.background.fitWithRejection
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.writeAtomically
import ch.obermuhlner.kimage.core.matrix.Matrix
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Version of the measurement: a stored match of another version is not used. */
const val FRAME_MATCH_VERSION = 1

/**
 * Corrected value = (value - ([offset] + [slopeX] * x + [slopeY] * y)) / [scale], in the geometry of the reference.
 *
 * @property measuredScale brightness of the stars relative to the reference. The [scale] is 1 instead if only the background is matched.
 */
data class ChannelMatch(
    val scale: Double,
    val offset: Double,
    val slopeX: Double = 0.0,
    val slopeY: Double = 0.0,
    val measuredScale: Double = scale,
)

/**
 * The difference in brightness between an aligned frame and the reference frame.
 *
 * @property starCount number of stars used to measure the transparency, 0 if the scales are [estimated]
 * @property transparency scale of the green (or gray) channel, relative to the reference: it can be larger than 1
 * @property estimated the frame has too few stars, the scales come from other frames
 */
data class FrameMatch(
    val channels: Map<Channel, ChannelMatch>,
    val starCount: Int,
    val transparency: Double,
    val estimated: Boolean = false,
) {
    /**
     * Returns the aligned frame with the brightness and background of the reference, limited to 0..1.
     *
     * Pixels of clipped star cores keep their value. No other pixel gets brighter than the saturation level,
     * so that such a core never becomes darker than its surroundings.
     */
    fun applyToAligned(image: Image): Image = MatrixImage(image.width, image.height, image.channels) { channel, _, _ ->
        val matrix = image[channel].copy()
        val match = channels[channel]
        if (match != null) {
            val saturation = saturationLevel(matrix)
            val limit = saturation ?: 1.0
            matrix.applyEach { y, x, value ->
                if (saturation != null && value >= saturation) {
                    value
                } else {
                    val background = match.offset + match.slopeX * x + match.slopeY * y
                    ((value - background) / match.scale).coerceIn(0.0, limit)
                }
            }
        }
        matrix
    }

    /**
     * Same as [applyToAligned] for a frame that is not aligned yet: the background is taken at the position in the reference.
     *
     * @param transform moves the frame to the reference, relative to the image center like in `drizzle` and `applyTransformationToImage`
     */
    fun applyToUnaligned(image: Image, transform: Matrix): Image {
        val centerX = image.width / 2.0
        val centerY = image.height / 2.0
        // position in the reference of the pixel (0, 0) of the frame
        val originX = transform[0, 2] + centerX - transform[0, 0] * centerX - transform[0, 1] * centerY
        val originY = transform[1, 2] + centerY - transform[1, 0] * centerX - transform[1, 1] * centerY
        return copy(channels = channels.mapValues { (_, match) ->
            match.copy(
                offset = match.offset + match.slopeX * originX + match.slopeY * originY,
                slopeX = match.slopeX * transform[0, 0] + match.slopeY * transform[1, 0],
                slopeY = match.slopeX * transform[0, 1] + match.slopeY * transform[1, 1],
            )
        }).applyToAligned(image)
    }
}

private const val MIN_SATURATION = 0.8
private const val FLAT_FRACTION = 0.98

/**
 * Pixels of 3x3 that are at most 2% darker than the brightest one. An unsaturated star only has so many
 * if its FWHM is larger than 11 pixels, wherever its center lies in the pixel.
 */
private const val FLAT_PIXELS = 5

/**
 * Returns the value above which the pixels of the channel are saturated, or `null` if the frame has no clipped star:
 * the maximum must be at least 0.8 and be reached by a flat star core.
 */
private fun saturationLevel(matrix: Matrix): Double? {
    var maximum = 0.0
    for (index in 0 until matrix.rows * matrix.cols) maximum = max(maximum, matrix[index])
    if (maximum < MIN_SATURATION) return null
    val level = FLAT_FRACTION * maximum
    for (y in 1 until matrix.rows - 1) {
        for (x in 1 until matrix.cols - 1) {
            if (matrix[y, x] < level) continue
            var count = 0
            for (dy in -1..1) for (dx in -1..1) if (matrix[y + dy, x + dx] >= level) count++
            if (count >= FLAT_PIXELS) return level
        }
    }
    return null
}

/** The channel that represents the transparency, [FrameQuality.noise] is measured on the same one. */
private fun transparencyChannel(channels: List<Channel>): Channel = when {
    Channel.Green in channels -> Channel.Green
    Channel.Gray in channels -> Channel.Gray
    else -> channels.first()
}

/**
 * Measures how the brightness of aligned frames differs from the [reference] frame.
 *
 * The stars are detected once on the reference. Their light is measured at the same positions in every aligned frame,
 * the scale of a channel is the sigma clipped median of the ratios. Instances can be used by several threads.
 *
 * @param minStars number of usable stars needed for a measurement
 * @param scale whether the brightness is corrected. It is always measured, because the background of a frame
 * can only be compared with the reference if the light of a nebula is reduced to the same brightness.
 * @param gradient whether the difference of the background is removed as a tilted plane, otherwise only its level
 */
class FrameMatcher(
    reference: Image,
    private val minStars: Int,
    private val scale: Boolean = true,
    private val gradient: Boolean = false,
) {

    private class ReferenceStar(val x: Double, val y: Double)

    /** One channel of a frame in the geometry of the reference. */
    private class Plane(val data: FloatArray, val saturation: Double?)

    private class Measurement(val scale: Double, val starCount: Int)

    private val width = reference.width
    private val height = reference.height
    private val channels = reference.channels
    private val transparencyChannel = transparencyChannel(channels)
    private val planes: Map<Channel, Plane> = channels.associateWith { plane(reference[it]) }
    private val stars: List<ReferenceStar> = findReferenceStars(planes.getValue(transparencyChannel))
    private val allCovered = BooleanArray(width * height) { true }
    private val fwhms: Map<Channel, Double> = channels.associateWith { medianFwhm(planes.getValue(it), allCovered, 0.0) }

    private val tileSize = (min(width, height) / 8).coerceIn(16, 64)
    private val tilesX = max(1, width / tileSize)
    private val tilesY = max(1, height / tileSize)
    private val tileMedians: Map<Channel, DoubleArray> = channels.associateWith { channel ->
        DoubleArray(tilesX * tilesY) { tile -> tileMedian(planes.getValue(channel).data, null, tile) }
    }

    /** Channels of the reference with too few stars, they get the scale of the transparency. */
    val channelsWithoutStars: List<Channel>

    /** Whether the reference has enough stars: without them, no frame can be measured. */
    val canMeasure: Boolean

    init {
        val measurable = channels.filter { measure(it, planes.getValue(it), allCovered) != null }
        canMeasure = transparencyChannel in measurable
        channelsWithoutStars = channels - measurable.toSet()
    }

    /**
     * Measures the [aligned] frame, using only the pixels where [coverage] is not 0.
     *
     * @return `null` if the frame (or the reference) has too few usable stars
     */
    fun match(aligned: Image, coverage: Matrix): FrameMatch? {
        if (!canMeasure) return null
        val covered = covered(coverage)
        val alignedPlanes = channels.associateWith { plane(aligned[it]) }
        val transparency = measure(transparencyChannel, alignedPlanes.getValue(transparencyChannel), covered) ?: return null
        val matches = channels.associateWith { channel ->
            val measurement = when (channel) {
                transparencyChannel -> transparency
                in channelsWithoutStars -> transparency
                else -> measure(channel, alignedPlanes.getValue(channel), covered) ?: transparency
            }
            channelMatch(channel, alignedPlanes.getValue(channel), covered, measurement.scale)
        }
        return FrameMatch(matches, transparency.starCount, transparency.scale)
    }

    /** Returns a match with the given [scales] (1 if missing) for a frame that cannot be measured, only the background is fitted. */
    fun estimate(aligned: Image, coverage: Matrix, scales: Map<Channel, Double>): FrameMatch {
        val covered = covered(coverage)
        val matches = channels.associateWith { channel ->
            channelMatch(channel, plane(aligned[channel]), covered, scales[channel] ?: 1.0)
        }
        return FrameMatch(matches, 0, matches.getValue(transparencyChannel).measuredScale, estimated = true)
    }

    private fun plane(matrix: Matrix) = Plane(
        FloatArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (y < matrix.rows && x < matrix.cols) matrix[y, x].toFloat() else 0.0f
        },
        saturationLevel(matrix),
    )

    private fun covered(coverage: Matrix) = BooleanArray(width * height) { index ->
        val x = index % width
        val y = index / width
        y < coverage.rows && x < coverage.cols && coverage[y, x] != 0.0
    }

    /** The brightest isolated stars that are not saturated. */
    private fun findReferenceStars(plane: Plane): List<ReferenceStar> {
        val background = BackgroundModel(plane.data, width, height, null)
        val candidates = detectStars(plane.data, width, height, background.map, background.noise, diagonalNeighbours = false)
        val grid = CandidateGrid(candidates, width, height)
        val result = mutableListOf<ReferenceStar>()
        for (candidate in candidates.sortedByDescending { it.amplitude }) {
            if (result.size >= MAX_STARS) break
            if (isSaturated(plane, candidate.x, candidate.y, 1)) continue
            val shape = measureStar(plane.data, width, height, background.map, null, candidate) ?: continue
            if (shape.fwhmPixels < 1.0) continue // hot pixel or cosmic ray
            val isolationRadius = max(MIN_APERTURE_RADIUS, ISOLATION_FWHMS * shape.fwhmPixels)
            if (grid.hasBrightNeighbour(candidate, isolationRadius, MAX_NEIGHBOUR_BRIGHTNESS * candidate.amplitude)) continue
            if (shape.flux < MIN_REFERENCE_SNR * background.noise * sqrt(shape.apertureSize.toDouble())) continue
            result += ReferenceStar(shape.centerX, shape.centerY)
        }
        return result
    }

    /** Whether a pixel within the [radius] is at the saturation level, or the center is as flat as a clipped star. */
    private fun isSaturated(plane: Plane, x: Int, y: Int, radius: Int): Boolean {
        if (plane.saturation != null) {
            for (row in max(0, y - radius)..min(height - 1, y + radius)) {
                for (col in max(0, x - radius)..min(width - 1, x + radius)) {
                    if (plane.data[row * width + col] >= plane.saturation) return true
                }
            }
        }
        // clipped stars can be darker than the maximum of the frame, because the vignette was corrected after they were clipped
        if (x < 1 || y < 1 || x >= width - 1 || y >= height - 1) return true
        val core = FloatArray(9) { plane.data[(y - 1 + it / 3) * width + x - 1 + it % 3] }
        val peak = core.max()
        return peak >= MIN_CLIPPED_PEAK && core.count { it >= FLAT_FRACTION * peak } >= FLAT_PIXELS
    }

    /** Median and noise of the ring around a star, `null` if it is not completely covered. */
    private fun localBackground(plane: Plane, covered: BooleanArray, star: ReferenceStar, fwhm: Double): Pair<Double, Double>? {
        val inner = max(MIN_APERTURE_RADIUS + 1.0, RING_INNER_FWHMS * fwhm)
        val outer = max(inner + 3.0, RING_OUTER_FWHMS * fwhm)
        val radius = ceil(outer).toInt()
        val centerX = star.x.roundToInt()
        val centerY = star.y.roundToInt()
        if (centerX < radius || centerY < radius || centerX + radius >= width || centerY + radius >= height) return null
        val values = FloatArray((2 * radius + 1) * (2 * radius + 1))
        var count = 0
        for (y in centerY - radius..centerY + radius) {
            for (x in centerX - radius..centerX + radius) {
                val index = y * width + x
                if (!covered[index]) return null
                val distance2 = (x - star.x) * (x - star.x) + (y - star.y) * (y - star.y)
                if (distance2 >= inner * inner && distance2 <= outer * outer) values[count++] = plane.data[index]
            }
        }
        return sigmaClippedMedian(values, count)
    }

    /** Median FWHM of the brightest stars, [default] if it cannot be measured. */
    private fun medianFwhm(plane: Plane, covered: BooleanArray, default: Double): Double {
        val result = mutableListOf<Double>()
        for (star in stars) {
            if (result.size >= MAX_FWHM_STARS) break
            val centerX = star.x.roundToInt()
            val centerY = star.y.roundToInt()
            if (isSaturated(plane, centerX, centerY, 1)) continue
            val (background, noise) = localBackground(plane, covered, star, if (default > 0.0) default else TYPICAL_FWHM) ?: continue

            val x0 = max(0, centerX - PATCH_RADIUS)
            val y0 = max(0, centerY - PATCH_RADIUS)
            val patchWidth = min(width - 1, centerX + PATCH_RADIUS) - x0 + 1
            val patchHeight = min(height - 1, centerY + PATCH_RADIUS) - y0 + 1
            val patch = FloatArray(patchWidth * patchHeight) { plane.data[(y0 + it / patchWidth) * width + x0 + it % patchWidth] }
            val patchBackground = FloatArray(patch.size) { background.toFloat() }
            val peak = plane.data[centerY * width + centerX].toDouble()
            if (peak - background < 3.0 * noise) continue
            val candidate = Candidate(centerX - x0, centerY - y0, peak - background, peak)
            val shape = measureStar(patch, patchWidth, patchHeight, patchBackground, null, candidate) ?: continue
            if (shape.fwhmPixels >= 1.0) result += shape.fwhmPixels
        }
        if (result.size < 3) return default
        return result.sorted()[result.size / 2]
    }

    /** Light of a star in a circle above the [background]. */
    private fun flux(plane: Plane, star: ReferenceStar, radius: Double, background: Double): Double {
        val r = ceil(radius).toInt()
        var sum = 0.0
        for (y in star.y.roundToInt() - r..star.y.roundToInt() + r) {
            for (x in star.x.roundToInt() - r..star.x.roundToInt() + r) {
                val dx = x - star.x
                val dy = y - star.y
                if (dx * dx + dy * dy <= radius * radius) sum += plane.data[y * width + x] - background
            }
        }
        return sum
    }

    private class StarRatio(val ratio: Double, val snrAtScale1: Double)

    /** Measures the scale of a channel, `null` if there are too few usable stars. */
    private fun measure(channel: Channel, frame: Plane, covered: BooleanArray): Measurement? {
        val reference = planes.getValue(channel)
        val referenceFwhm = fwhms.getValue(channel)
        if (referenceFwhm <= 0.0) return null
        val fwhm = max(referenceFwhm, medianFwhm(frame, covered, referenceFwhm)).coerceAtMost(3.0 * referenceFwhm)
        // the same circle in both frames: it contains nearly all light of the larger stars
        val radius = max(MIN_APERTURE_RADIUS, APERTURE_FWHMS * fwhm)
        val pixelCount = Math.PI * radius * radius

        val ratios = stars.mapNotNull { star ->
            val x = star.x.roundToInt()
            val y = star.y.roundToInt()
            val (frameBackground, frameNoise) = localBackground(frame, covered, star, fwhm) ?: return@mapNotNull null
            val (referenceBackground, referenceNoise) = localBackground(reference, allCovered, star, fwhm) ?: return@mapNotNull null
            if (isSaturated(reference, x, y, ceil(radius).toInt()) || isSaturated(frame, x, y, ceil(radius).toInt())) return@mapNotNull null
            val referenceFlux = flux(reference, star, radius, referenceBackground)
            if (referenceFlux <= 0.0 || referenceFlux < MIN_REFERENCE_SNR * referenceNoise * sqrt(pixelCount)) return@mapNotNull null
            val snr = referenceFlux / (max(frameNoise, 1e-9) * sqrt(pixelCount))
            StarRatio(flux(frame, star, radius, frameBackground) / referenceFlux, snr)
        }
        // The stars that should be visible are selected from their light in the reference:
        // a selection by their light in the frame would prefer stars that are too bright because of the noise.
        val roughScale = ratios.map { it.ratio }.clippedMedian() ?: return null
        val usable = ratios.filter { roughScale * it.snrAtScale1 >= MIN_FRAME_SNR }
        if (usable.size < minStars) return null
        val scale = usable.map { it.ratio }.clippedMedian() ?: return null
        return if (scale > 0.0) Measurement(scale, usable.size) else null
    }

    /** Background levels of a tile in the frame and the reference, ([x], [y]) is the center of its covered pixels. */
    private class TileLevels(val x: Double, val y: Double, val frame: Double, val reference: Double)

    /** Fits the background of the frame that is left after subtracting the reference with the [measuredScale]. */
    private fun channelMatch(channel: Channel, frame: Plane, covered: BooleanArray, measuredScale: Double): ChannelMatch {
        val tiles = tileLevels(channel, frame, covered)
        val level = tiles.map { it.frame - measuredScale * it.reference }.clippedMedian() ?: 0.0
        val fit = if (gradient) fitPlane(tiles, measuredScale) else null
        val offset = fit?.get(0) ?: level
        val slopeX = fit?.get(1) ?: 0.0
        val slopeY = fit?.get(2) ?: 0.0
        if (scale) return ChannelMatch(measuredScale, offset, slopeX, slopeY, measuredScale)

        // Without scaling, the sky of the reference would be left with the measured scale: raise it to the original level.
        // Its gradient stays reduced, because it cannot be distinguished from a nebula.
        val referenceLevel = tileMedians.getValue(channel).toList().clippedMedian() ?: 0.0
        return ChannelMatch(1.0, offset - (1.0 - measuredScale) * referenceLevel, slopeX, slopeY, measuredScale)
    }

    private fun tileLevels(channel: Channel, frame: Plane, covered: BooleanArray): List<TileLevels> {
        val reference = planes.getValue(channel)
        return (0 until tilesX * tilesY).mapNotNull { tile ->
            var count = 0
            var total = 0
            var sumX = 0L
            var sumY = 0L
            forEachTilePixel(tile, 1) { index ->
                total++
                if (covered[index]) {
                    count++
                    sumX += index % width
                    sumY += index / width
                }
            }
            val coverage = count.toDouble() / total
            when {
                coverage == 1.0 -> TileLevels(sumX.toDouble() / count, sumY.toDouble() / count,
                    tileMedian(frame.data, null, tile), tileMedians.getValue(channel)[tile])
                coverage >= 0.5 -> TileLevels(sumX.toDouble() / count, sumY.toDouble() / count,
                    tileMedian(frame.data, covered, tile), tileMedian(reference.data, covered, tile))
                else -> null
            }
        }
    }

    /**
     * Fits a plane to the differences between the frame and the scaled reference, ignoring tiles that are clipped to black.
     *
     * @return offset at (0, 0) and slopes, `null` if the area is too small for a reliable plane
     */
    private fun fitPlane(tiles: List<TileLevels>, scale: Double): DoubleArray? {
        val used = tiles.filter { it.frame > 0.0 && it.reference > 0.0 }
        if (used.isEmpty()) return null
        if (used.maxOf { it.x } - used.minOf { it.x } < MIN_PLANE_EXTENT * width) return null
        if (used.maxOf { it.y } - used.minOf { it.y } < MIN_PLANE_EXTENT * height) return null
        // coordinates from -1 to 1 keep the equations well conditioned
        val terms = used.map { doubleArrayOf(1.0, 2.0 * it.x / width - 1.0, 2.0 * it.y / height - 1.0) }
        val samples = DoubleArray(used.size) { used[it].frame - scale * used[it].reference }
        val (center, x, y) = fitWithRejection(terms, samples, PLANE_KAPPA) ?: return null
        return doubleArrayOf(center - x - y, 2.0 * x / width, 2.0 * y / height)
    }

    private inline fun forEachTilePixel(tile: Int, step: Int, action: (index: Int) -> Unit) {
        val tileX = tile % tilesX
        val tileY = tile / tilesX
        for (y in height * tileY / tilesY until height * (tileY + 1) / tilesY step step) {
            for (x in width * tileX / tilesX until width * (tileX + 1) / tilesX step step) action(y * width + x)
        }
    }

    /** Clipped median of the [covered] pixels of a tile (all pixels if `null`). */
    private fun tileMedian(data: FloatArray, covered: BooleanArray?, tile: Int): Double {
        val values = FloatArray((width / tilesX + 2) * (height / tilesY + 2))
        var count = 0
        forEachTilePixel(tile, if (tileSize > 32) 2 else 1) { index ->
            if (covered == null || covered[index]) values[count++] = data[index]
        }
        return sigmaClippedMedian(values, count).first
    }

    companion object {
        private const val MAX_STARS = 200
        private const val MAX_FWHM_STARS = 50
        private const val TYPICAL_FWHM = 3.0
        private const val APERTURE_FWHMS = 1.5
        private const val MIN_APERTURE_RADIUS = 2.0
        private const val ISOLATION_FWHMS = 3.0
        private const val MAX_NEIGHBOUR_BRIGHTNESS = 0.1
        private const val RING_INNER_FWHMS = 2.5
        private const val RING_OUTER_FWHMS = 4.0
        private const val MIN_REFERENCE_SNR = 10.0
        private const val MIN_FRAME_SNR = 5.0
        private const val MIN_CLIPPED_PEAK = 0.5
        private const val PLANE_KAPPA = 3.0
        /** Fraction of the width and height that must be covered to fit a plane. */
        private const val MIN_PLANE_EXTENT = 0.25
        /** Larger than the largest radius used by [measureStar], including the movement of the center. */
        private const val PATCH_RADIUS = 34
    }
}

/** Median, iteratively ignoring values beyond 3 sigma (sigma from the median deviation). */
private fun List<Double>.clippedMedian(): Double? {
    if (isEmpty()) return null
    fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle]
    }
    var current = this
    repeat(5) {
        val center = median(current)
        val sigma = 1.4826 * median(current.map { abs(it - center) })
        val kept = if (sigma > 0.0) current.filter { abs(it - center) <= 3.0 * sigma } else current
        if (kept.size == current.size) return center
        current = kept
    }
    return median(current)
}

/** Stores a match in a text file. The [settings] describe what it was computed from. */
fun writeFrameMatch(file: File, match: FrameMatch, settings: String) {
    val lines = listOf(settings, "stars\t${match.starCount}", "transparency\t${match.transparency}", "estimated\t${match.estimated}") +
        match.channels.map { (channel, value) -> "channel\t$channel\t${value.scale}\t${value.offset}\t${value.slopeX}\t${value.slopeY}\t${value.measuredScale}" }
    writeAtomically(file) { it.writeText(lines.joinToString("\n", postfix = "\n")) }
}

/** Returns the stored match, or `null` if it is missing, damaged or was computed with other [settings]. */
fun readFrameMatch(file: File, settings: String): FrameMatch? {
    if (!file.exists()) return null
    val lines = file.readLines()
    if (lines.firstOrNull() != settings) return null
    val rows = lines.drop(1).map { it.split("\t") }.groupBy { it.first() }
    return try {
        fun value(name: String) = rows.getValue(name).single()[1]
        FrameMatch(
            channels = rows.getValue("channel").associate { row ->
                val values = row.drop(2).map { it.toDouble() }
                Channel.valueOf(row[1]) to ChannelMatch(values[0], values[1], values[2], values[3], values[4])
            },
            starCount = value("stars").toInt(),
            transparency = value("transparency").toDouble(),
            estimated = value("estimated").toBooleanStrict(),
        )
    } catch (e: RuntimeException) {
        null
    }
}
