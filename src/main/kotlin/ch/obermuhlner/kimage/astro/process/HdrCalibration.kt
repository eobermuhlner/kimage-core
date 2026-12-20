package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.stretchAutoSTF
import ch.obermuhlner.kimage.astro.color.stretchLinearPercentile
import ch.obermuhlner.kimage.astro.color.stretchSigmoidLike
import ch.obermuhlner.kimage.core.huge.HugeMultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.huge.MultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.huge.SimpleMultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.hdr.highDynamicRange
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import kotlin.math.abs
import kotlin.math.sqrt

/** Sky and object brightness of an image, ignoring stars. */
data class ChainLevels(val sky: Double, val obj: Double)

/** The chain is solved on every n-th pixel, so that its longer side has about this size. */
private const val SAMPLE_SIZE = 200
private const val STAR_BLOCK = 4
private const val SKY_PERCENTILE = 0.05
private const val OBJECT_PERCENTILE = 0.998
private const val SKY_TOLERANCE = 0.005
private const val CORRECTIONS = 2

private val AUTO_STRETCH_RANGE = 0.002 to 0.5
/** Factors for the configured sigmoid strengths, tried from the strongest down. */
private val STRENGTH_FACTORS = listOf(1.0, 0.95, 0.9, 0.85, 0.8, 0.75, 0.7)
private const val OBJECT_TOLERANCE = 0.01

/** Weaker sigmoids lift the sky, beyond this deviation from the target the sky can no longer be corrected. */
private const val SKY_REACH = 0.02

fun hdrChainLevels(image: Image): ChainLevels {
    val matrices = image.channels.map { image[it] }
    val block = minOf(STAR_BLOCK, image.width, image.height)
    val values = DoubleArray(block * block)
    val blocks = DoubleArray((image.width / block) * (image.height / block))
    var index = 0
    for (y in 0 until image.height / block) {
        for (x in 0 until image.width / block) {
            for (dy in 0 until block) {
                for (dx in 0 until block) {
                    values[dy * block + dx] = matrices.sumOf { it[y * block + dy, x * block + dx] } / matrices.size
                }
            }
            values.sort()
            blocks[index++] = values[values.size / 2]
        }
    }
    blocks.sort()
    fun percentile(p: Double) = blocks[((blocks.size - 1) * p).toInt()]
    return ChainLevels(percentile(SKY_PERCENTILE), percentile(OBJECT_PERCENTILE))
}

/** Combines the exposures with the weights of the configuration. */
fun combineHighDynamicRange(
    exposures: List<Image>,
    config: HighDynamicRangeConfig,
    multiDimensionalFloatArraySupplier: ((Int, Int, Int) -> MultiDimensionalFloatArray)? = null,
): Image = highDynamicRange(
    exposures.map { exposure -> { exposure } },
    saturationBlurRadius = config.saturationBlurRadius,
    contrastWeight = config.contrastWeight,
    saturationWeight = config.saturationWeight,
    exposureWeight = config.exposureWeight,
    multiDimensionalFloatArraySupplier = multiDimensionalFloatArraySupplier
        ?: { d1, d2, d3 -> HugeMultiDimensionalFloatArray(d1, d2, d3) },
)

/** Runs the stretches of an HDR chain like the enhancement pipeline does. */
fun applyHdrChain(image: Image, steps: List<EnhanceStepConfig>): Image {
    var current = image
    val exposures = mutableListOf<Image>()
    for (step in steps.filter { it.enabled }) {
        current = when (step.type) {
            EnhanceStepType.LinearPercentile ->
                current.stretchLinearPercentile(step.linearPercentile!!.minPercentile, step.linearPercentile!!.maxPercentile)
            EnhanceStepType.AutoStretch ->
                current.stretchAutoSTF(step.autoStretch!!.shadowClipping, step.autoStretch!!.targetBackground, step.autoStretch!!.perChannel)
            EnhanceStepType.Sigmoid -> current.stretchSigmoidLike(step.sigmoid!!.midpoint, step.sigmoid!!.strength)
            EnhanceStepType.HighDynamicRange -> combineHighDynamicRange(
                exposures,
                step.highDynamicRange!!,
            ) { d1, d2, d3 -> SimpleMultiDimensionalFloatArray(d1, d2, d3) }
            else -> throw IllegalArgumentException("highDynamicRange with skyTarget does not support the step ${step.type} between its exposures")
        }
        if (step.addToHighDynamicRange) exposures.add(current)
    }
    return current
}

private fun sample(image: Image): Image {
    val step = (maxOf(image.width, image.height) + SAMPLE_SIZE - 1) / SAMPLE_SIZE
    if (step <= 1) return image
    return MatrixImage(image.width / step, image.height / step, image.channels) { channel, _, _ ->
        val source = image[channel]
        FloatMatrix(image.height / step, image.width / step).also { matrix ->
            matrix.applyEach { row, col, _ -> source[row * step, col * step] }
        }
    }
}

/**
 * Calculates the settings of an HDR chain from the image: [steps] start with the first exposure and end with
 * the highDynamicRange step, which defines the targets.
 *
 * The targetBackground of the autoStretch is solved so that the sky of the result lands on the skyTarget.
 * With an objectTarget the sigmoids are weakened as far as needed to keep the object from getting brighter than that.
 */
fun solveHdrChain(image: Image, steps: List<EnhanceStepConfig>): List<EnhanceStepConfig> {
    val config = steps.last().highDynamicRange ?: return steps
    val skyTarget = config.skyTarget ?: return steps
    require(skyTarget > 0.0 && skyTarget < 1.0) { "skyTarget must be between 0 and 1: $skyTarget" }
    val autoStretchIndex = steps.indexOfFirst { it.enabled && it.autoStretch != null }
    require(autoStretchIndex >= 0) { "highDynamicRange with skyTarget needs an autoStretch step among its exposures" }

    val small = sample(image)

    fun chain(background: Double, factor: Double) = steps.mapIndexed { index, step ->
        when {
            index == autoStretchIndex -> step.copy(autoStretch = step.autoStretch!!.copy(targetBackground = background))
            step.sigmoid != null && factor != 1.0 -> step.copy(sigmoid = step.sigmoid!!.copy(strength = step.sigmoid!!.strength * factor))
            else -> step
        }
    }

    fun solve(factor: Double, sampleTarget: Double): Pair<List<EnhanceStepConfig>, ChainLevels> {
        var (low, high) = AUTO_STRETCH_RANGE
        repeat(8) {
            val middle = sqrt(low * high)
            if (hdrChainLevels(applyHdrChain(small, chain(middle, factor))).sky < sampleTarget) low = middle else high = middle
        }
        val solved = chain(sqrt(low * high), factor)
        return solved to hdrChainLevels(applyHdrChain(small, solved))
    }

    // the strongest sigmoids which keep the object within its limit
    val objectLimit = config.objectTarget
    var factor = STRENGTH_FACTORS.first()
    var best = solve(factor, skyTarget)
    if (objectLimit != null) {
        for (candidate in STRENGTH_FACTORS.drop(1)) {
            if (best.second.obj <= objectLimit + OBJECT_TOLERANCE) break
            val weaker = solve(candidate, skyTarget)
            if (abs(weaker.second.sky - skyTarget) > SKY_REACH) break
            factor = candidate
            best = weaker
        }
    }
    if (small === image) return best.first

    // the sample does not predict the full image exactly (noise and neighbourhood weights differ)
    var sampleTarget = skyTarget
    repeat(CORRECTIONS) {
        val actual = hdrChainLevels(applyHdrChain(image, best.first)).sky
        if (abs(actual - skyTarget) <= SKY_TOLERANCE || actual <= 0.0) return best.first
        sampleTarget *= skyTarget / actual
        best = solve(factor, sampleTarget)
    }
    return best.first
}
