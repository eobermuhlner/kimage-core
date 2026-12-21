package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.hypot

class HdrCalibrationTest {

    private val size = 256

    /** Sky and a glowing object, optionally with uneven nebulosity filling all but a strip at the left. */
    private fun image(sky: Double, core: Double, filled: Boolean): Image {
        val random = Random(1)
        val matrix = FloatMatrix(size, size)
        matrix.applyEach { row, col, _ ->
            val radius = hypot(col - size / 2.0, row - size / 2.0)
            val nebula = if (filled && col >= 40) 0.02 * (col - 40) / size * (1.0 + sin(row / 20.0)) else 0.0
            sky + nebula + core * exp(-radius / 20.0) + random.nextGaussian() * 0.001
        }
        return MatrixImage(size, size, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, _, _ -> matrix.copy() }
    }

    private fun chain(hdr: String) = listOf(
        "linearPercentile: { minPercentile: 0.0001, maxPercentile: 0.9999 }\naddToHighDynamicRange: true",
        "autoStretch: { targetBackground: 0.1 }\naddToHighDynamicRange: true",
        "sigmoid: { midpoint: 0.4, strength: 1.1 }\naddToHighDynamicRange: true",
        "sigmoid: { midpoint: 0.4, strength: 1.1 }\naddToHighDynamicRange: true",
        "sigmoid: { midpoint: 0.4, strength: 1.1 }\naddToHighDynamicRange: true",
        "sigmoid: { midpoint: 0.4, strength: 1.1 }\naddToHighDynamicRange: true",
        "highDynamicRange: $hdr",
    ).map { Yaml().loadAs(it, EnhanceStepConfig::class.java) }

    private fun result(image: Image, steps: List<EnhanceStepConfig>) = hdrChainLevels(applyHdrChain(image, steps))

    @Test
    fun `the sky lands on its target whatever the image looks like`() {
        for (image in listOf(image(0.01, 0.5, false), image(0.05, 0.3, true), image(0.002, 0.05, false))) {
            val solved = solveHdrChain(image, chain("{ skyTarget: 0.12 }"))

            assertEquals(0.12, result(image, solved).sky, 0.02)
        }
    }

    /** The exposures of the chain, which start with the one produced by the autoStretch. */
    private fun exposures(image: Image, steps: List<EnhanceStepConfig>) = hdrChainExposures(image, steps).drop(1).map { hdrChainLevels(it) }

    @Test
    fun `the first exposure is under-exposed and the last one over-exposed`() {
        val image = image(0.01, 0.5, false)

        val solved = solveHdrChain(image, chain("{ skyTarget: 0.12, darkObjectTarget: 0.45 }"))
        val levels = exposures(image, solved)

        assertEquals(0.45, levels.first().obj, 0.05)
        assertTrue(levels.last().obj > 0.9, "last exposure object ${levels.last().obj}")
        assertEquals(0.12, result(image, solved).sky, 0.02)
    }

    @Test
    fun `the sigmoids lift the dark exposure until the sky reaches its target`() {
        val image = image(0.01, 0.5, false)

        val solved = solveHdrChain(image, chain("{ skyTarget: 0.12, darkObjectTarget: 0.45 }"))

        assertTrue(solved[2].sigmoid!!.midpoint < 0.4, "midpoint ${solved[2].sigmoid!!.midpoint}")
        assertEquals(solved[2].sigmoid!!.midpoint, solved[5].sigmoid!!.midpoint, 1e-9)
        assertEquals(1.1, solved[2].sigmoid!!.strength, 1e-9)
    }

    @Test
    fun `the first exposure of a faint object keeps its sky dark`() {
        val faint = image(0.01, 0.03, false)

        val solved = solveHdrChain(faint, chain("{ skyTarget: 0.12, darkObjectTarget: 0.45 }"))
        val levels = exposures(faint, solved)

        assertTrue(levels.first().sky <= 0.12 * 0.5 + 0.01, "first exposure sky ${levels.first().sky}")
        assertEquals(0.12, result(faint, solved).sky, 0.02)
    }

    @Test
    fun `without targets the chain stays as configured`() {
        val steps = chain("{}")

        assertEquals(steps, solveHdrChain(image(0.01, 0.5, false), steps))
    }
}
