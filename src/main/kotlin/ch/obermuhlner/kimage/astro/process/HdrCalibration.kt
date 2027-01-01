package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.stretchAutoSTF
import ch.obermuhlner.kimage.astro.color.stretchLinearPercentile
import ch.obermuhlner.kimage.astro.color.stretch
import ch.obermuhlner.kimage.astro.color.stretchSigmoidLike
import ch.obermuhlner.kimage.core.huge.HugeMultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.huge.MultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.huge.SimpleMultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.hdr.highDynamicRange
import ch.obermuhlner.kimage.core.image.mask.COVERED_THRESHOLD
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh

/** Sky and object brightness of an image, ignoring stars. */
data class ChainLevels(val sky: Double, val obj: Double)

/** The chain is solved on every n-th pixel, so that its longer side has about this size. */
private const val SAMPLE_SIZE = 200
private const val STAR_BLOCK = 4
private const val SKY_PERCENTILE = 0.05
private const val MODE_BINS = 400
private const val OBJECT_PERCENTILE = 0.998
private const val SKY_TOLERANCE = 0.005
private const val CORRECTIONS = 2

private val AUTO_STRETCH_RANGE = 0.002 to 0.5
private const val BISECTIONS = 8
private const val OBJECT_TOLERANCE = 0.02

/** The sigmoid midpoint is never lowered below this. */
private const val MIDPOINT_LOWEST = 0.03

/** The sky of the first exposure stays below this fraction of the sky target. */
private const val FIRST_SKY_FRACTION = 0.5

/**
 * The median of every block of pixels, which ignores stars, sorted by brightness.
 * With a [mask] the blocks that touch the uncovered area are left out.
 */
private fun sortedBlockMedians(image: Image, mask: Matrix? = null): DoubleArray {
    val matrices = image.channels.map { image[it] }
    val block = minOf(STAR_BLOCK, image.width, image.height)
    val values = DoubleArray(block * block)
    val blocks = DoubleArray((image.width / block) * (image.height / block))
    var index = 0
    for (y in 0 until image.height / block) {
        for (x in 0 until image.width / block) {
            if (mask != null && !blockCovered(mask, x * block, y * block, block)) continue
            for (dy in 0 until block) {
                for (dx in 0 until block) {
                    values[dy * block + dx] = matrices.sumOf { it[y * block + dy, x * block + dx] } / matrices.size
                }
            }
            values.sort()
            blocks[index++] = values[values.size / 2]
        }
    }
    return blocks.copyOf(index).also { it.sort() }
}

private fun blockCovered(mask: Matrix, x: Int, y: Int, block: Int): Boolean {
    for (dy in 0 until block) for (dx in 0 until block) if (mask[y + dy, x + dx] <= COVERED_THRESHOLD) return false
    return true
}

fun hdrChainLevels(image: Image, mask: Matrix? = null): ChainLevels {
    val blocks = sortedBlockMedians(image, mask)
    if (blocks.isEmpty()) return ChainLevels(0.0, 0.0)
    fun percentile(p: Double) = blocks[((blocks.size - 1) * p).toInt()]
    return ChainLevels(percentile(SKY_PERCENTILE), percentile(OBJECT_PERCENTILE))
}

/**
 * The brightness of the sky as the peak of the brightness histogram, ignoring stars.
 * Unlike a low percentile this is not fooled by a darker vignetted corner or by noise below the sky.
 */
fun hdrSkyMode(image: Image, mask: Matrix? = null): Double {
    val blocks = sortedBlockMedians(image, mask)
    if (blocks.isEmpty()) return 0.0
    val counts = IntArray(MODE_BINS)
    for (value in blocks) counts[(value * MODE_BINS).toInt().coerceIn(0, MODE_BINS - 1)]++
    // the peak of the histogram smoothed over three bins
    var best = 0
    var bestCount = -1
    for (bin in 0 until MODE_BINS) {
        val count = (counts.getOrElse(bin - 1) { 0 }) + counts[bin] + (counts.getOrElse(bin + 1) { 0 })
        if (count > bestCount) {
            best = bin
            bestCount = count
        }
    }
    val low = (best - 1).coerceAtLeast(0).toDouble() / MODE_BINS
    val high = (best + 2).coerceAtMost(MODE_BINS).toDouble() / MODE_BINS
    val inside = blocks.filter { it >= low && it < high }
    return if (inside.isEmpty()) (best + 0.5) / MODE_BINS else inside.average()
}

/**
 * The array that holds all exposures while they are combined: in the heap (fast, the solver combines them many times),
 * or in a file if it would take more than a quarter of the [maxMemory], so that the exposures of a mosaic fit.
 */
fun hdrArraySupplier(maxMemory: Long = Runtime.getRuntime().maxMemory()): (Int, Int, Int) -> MultiDimensionalFloatArray = { d1, d2, d3 ->
    if (d1.toLong() * d2 * d3 * Float.SIZE_BYTES > maxMemory / 4) {
        HugeMultiDimensionalFloatArray(d1, d2, d3)
    } else {
        SimpleMultiDimensionalFloatArray(d1, d2, d3)
    }
}

/** Combines the exposures with the weights of the configuration. */
fun combineHighDynamicRange(
    exposures: List<Image>,
    config: HighDynamicRangeConfig,
    multiDimensionalFloatArraySupplier: ((Int, Int, Int) -> MultiDimensionalFloatArray)? = null,
    mask: Matrix? = null,
): Image = highDynamicRange(
    exposures.map { exposure -> { exposure } },
    saturationBlurRadius = config.saturationBlurRadius,
    contrastWeight = config.contrastWeight,
    saturationWeight = config.saturationWeight,
    exposureWeight = config.exposureWeight,
    multiDimensionalFloatArraySupplier = multiDimensionalFloatArraySupplier
        ?: { d1, d2, d3 -> HugeMultiDimensionalFloatArray(d1, d2, d3) },
    mask = mask,
)

/**
 * Spreads the combined result linearly so that its sky (the peak of the brightness histogram) lands on the
 * finalSky and its object on the finalObject.
 * A finalGamma changes the mid-tones in between, without moving sky and object.
 */
fun applyHdrLevels(image: Image, config: HighDynamicRangeConfig, mask: Matrix? = null): Image {
    val finalSky = config.finalSky ?: return image
    val finalObject = config.finalObject ?: return image
    require(finalSky >= 0.0 && finalSky < finalObject && finalObject <= 1.0) { "finalSky must be below finalObject, both between 0 and 1" }
    require(config.finalGamma > 0.0) { "finalGamma must be positive: ${config.finalGamma}" }
    val levels = ChainLevels(hdrSkyMode(image, mask), hdrChainLevels(image, mask).obj)
    if (levels.obj <= levels.sky) return image

    val range = finalObject - finalSky
    val scale = range / (levels.obj - levels.sky)
    val gamma = config.finalGamma
    val shoulder = config.finalShoulder
    require(shoulder == null || shoulder in 0.0..1.0) { "finalShoulder must be between 0 and 1: $shoulder" }
    val knee = if (shoulder == null) 1.0 else finalObject - shoulder * range
    return image.stretch { v ->
        val t = (v - levels.sky) * scale / range
        val shaped = if (t > 0.0) t.pow(gamma) else t
        val level = finalSky + shaped * range
        // above the knee the curve bends smoothly towards white, with the slope of the straight part at the knee
        val rolled = if (level > knee) knee + (1.0 - knee) * tanh((level - knee) / (1.0 - knee)) else level
        rolled.coerceIn(0.0, 1.0)
    }
}

/** Runs the stretches of an HDR chain like the enhancement pipeline does. */
fun applyHdrChain(image: Image, steps: List<EnhanceStepConfig>, mask: Matrix? = null): Image = runHdrChain(image, steps, mask).second

/** The exposures an HDR chain produces, in the order they are combined. */
fun hdrChainExposures(image: Image, steps: List<EnhanceStepConfig>, mask: Matrix? = null): List<Image> = runHdrChain(image, steps, mask).first

private fun runHdrChain(image: Image, steps: List<EnhanceStepConfig>, mask: Matrix? = null): Pair<List<Image>, Image> {
    var current = image
    val exposures = mutableListOf<Image>()
    for (step in steps.filter { it.enabled }) {
        current = when (step.type) {
            EnhanceStepType.LinearPercentile ->
                current.stretchLinearPercentile(step.linearPercentile!!.minPercentile, step.linearPercentile!!.maxPercentile, mask = mask)
            EnhanceStepType.AutoStretch ->
                current.stretchAutoSTF(step.autoStretch!!.shadowClipping, step.autoStretch!!.targetBackground, step.autoStretch!!.perChannel, mask = mask)
            EnhanceStepType.Sigmoid -> current.stretchSigmoidLike(step.sigmoid!!.midpoint, step.sigmoid!!.strength)
            EnhanceStepType.HighDynamicRange -> combineHighDynamicRange(exposures, step.highDynamicRange!!, hdrArraySupplier(), mask)
            else -> throw IllegalArgumentException("highDynamicRange with skyTarget does not support the step ${step.type} between its exposures")
        }
        if (step.addToHighDynamicRange) exposures.add(current)
    }
    return exposures to current
}

private fun sampleStep(image: Image) = (maxOf(image.width, image.height) + SAMPLE_SIZE - 1) / SAMPLE_SIZE

private fun sampleMask(image: Image, mask: Matrix?): Matrix? {
    mask ?: return null
    val step = sampleStep(image)
    if (step <= 1) return mask
    return FloatMatrix(image.height / step, image.width / step).also { matrix ->
        matrix.applyEach { row, col, _ -> mask[row * step, col * step] }
    }
}

private fun sample(image: Image): Image {
    val step = sampleStep(image)
    if (step <= 1) return image
    return MatrixImage(image.width / step, image.height / step, image.channels) { channel, _, _ ->
        val source = image[channel]
        FloatMatrix(image.height / step, image.width / step).also { matrix ->
            matrix.applyEach { row, col, _ -> source[row * step, col * step] }
        }
    }
}

/**
 * Bisects a parameter on a log scale between [low] and [high], until [metric] reaches [target].
 * [increasing] tells if the metric grows with the parameter.
 */
private fun bisect(low: Double, high: Double, increasing: Boolean, target: Double, metric: (Double) -> Double): Double {
    var lower = low
    var upper = high
    repeat(BISECTIONS) {
        val middle = sqrt(lower * upper)
        if ((metric(middle) < target) == increasing) lower = middle else upper = middle
    }
    return sqrt(lower * upper)
}

/**
 * Calculates the settings of an HDR chain from the image: [steps] start with the first exposure and end with
 * the highDynamicRange step, which defines the targets.
 *
 * The exposures start under-exposed and end over-exposed:
 * - the targetBackground of the autoStretch is solved so that the object in the first exposure lands on the
 *   darkObjectTarget (but its sky must stay dark, below half of the skyTarget)
 * - the midpoint of the sigmoids is solved so that the sky of the combined result lands on the skyTarget
 */
fun solveHdrChain(image: Image, steps: List<EnhanceStepConfig>, mask: Matrix? = null): List<EnhanceStepConfig> {
    val config = steps.last().highDynamicRange ?: return steps
    val skyTarget = config.skyTarget ?: return steps
    require(skyTarget > 0.0 && skyTarget < 1.0) { "skyTarget must be between 0 and 1: $skyTarget" }
    val autoStretchIndex = steps.indexOfFirst { it.enabled && it.autoStretch != null }
    require(autoStretchIndex >= 0) { "highDynamicRange with skyTarget needs an autoStretch step among its exposures" }
    val configuredMidpoint = steps.firstOrNull { it.enabled && it.sigmoid != null }?.sigmoid?.midpoint
    val darkObjectTarget = config.darkObjectTarget

    fun chain(background: Double, midpoint: Double?) = steps.mapIndexed { index, step ->
        when {
            index == autoStretchIndex -> step.copy(autoStretch = step.autoStretch!!.copy(targetBackground = background))
            step.sigmoid != null && midpoint != null -> step.copy(sigmoid = step.sigmoid!!.copy(midpoint = midpoint))
            else -> step
        }
    }

    /** The levels of the exposure the autoStretch produces. */
    fun firstLevels(source: Image, background: Double, sourceMask: Matrix?): ChainLevels {
        val candidate = chain(background, null)
        val exposureIndex = candidate.take(autoStretchIndex + 1).count { it.enabled && it.addToHighDynamicRange }
        return hdrChainLevels(hdrChainExposures(source, candidate, sourceMask)[exposureIndex - 1], sourceMask)
    }

    fun solveBackground(source: Image, sourceMask: Matrix?, objectTarget: Double): Double {
        val configured = steps[autoStretchIndex].autoStretch!!.targetBackground
        if (darkObjectTarget == null) return configured
        val byObject = bisect(AUTO_STRETCH_RANGE.first, AUTO_STRETCH_RANGE.second, true, objectTarget) { firstLevels(source, it, sourceMask).obj }
        // a faint object needs a bright stretch to reach its target, which must not lift the sky
        val skyLimit = skyTarget * FIRST_SKY_FRACTION
        return if (firstLevels(source, byObject, sourceMask).sky <= skyLimit) byObject
        else bisect(AUTO_STRETCH_RANGE.first, AUTO_STRETCH_RANGE.second, true, skyLimit) { firstLevels(source, it, sourceMask).sky }
    }

    fun solveMidpoint(source: Image, sourceMask: Matrix?, background: Double, sampleTarget: Double): Double? {
        configuredMidpoint ?: return null
        // the lower the midpoint, the brighter the sigmoids
        return bisect(MIDPOINT_LOWEST, configuredMidpoint, false, sampleTarget) {
            hdrChainLevels(applyHdrChain(source, chain(background, it), sourceMask), sourceMask).sky
        }
    }

    fun solve(source: Image, sourceMask: Matrix?, objectTarget: Double, skyTargetHere: Double): Pair<Double, Double?> {
        val background = solveBackground(source, sourceMask, objectTarget)
        return background to solveMidpoint(source, sourceMask, background, skyTargetHere)
    }

    val small = sample(image)
    val smallMask = sampleMask(image, mask)
    val objectTarget = darkObjectTarget ?: 0.0
    var (background, midpoint) = solve(small, smallMask, objectTarget, skyTarget)
    if (small === image) return chain(background, midpoint)

    // the sample does not predict the full image exactly (noise and neighbourhood weights differ)
    var sampleObjectTarget = objectTarget
    var sampleSkyTarget = skyTarget
    repeat(CORRECTIONS) {
        val full = chain(background, midpoint)
        val actualSky = hdrChainLevels(applyHdrChain(image, full, mask), mask).sky
        val actualObject = if (darkObjectTarget != null) firstLevels(image, background, mask).obj else objectTarget
        val skyOk = abs(actualSky - skyTarget) <= SKY_TOLERANCE || actualSky <= 0.0
        val objectOk = darkObjectTarget == null || abs(actualObject - darkObjectTarget) <= OBJECT_TOLERANCE || actualObject <= 0.0
        if (skyOk && objectOk) return full
        if (!skyOk) sampleSkyTarget *= skyTarget / actualSky
        if (!objectOk) sampleObjectTarget *= darkObjectTarget!! / actualObject
        val corrected = solve(small, smallMask, sampleObjectTarget, sampleSkyTarget)
        background = corrected.first
        midpoint = corrected.second
    }
    return chain(background, midpoint)
}
