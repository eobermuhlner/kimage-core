package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.mask.applyMask
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.util.Random
import kotlin.math.exp
import kotlin.math.hypot

/** The high dynamic range chain and combination measure and blend only covered pixels. */
class HdrMaskTest {

    private val size = 200

    /** Sky and a glowing object (right of the hole), with a little noise. */
    private fun sky(noise: Double): Image {
        val random = Random(3)
        val matrix = FloatMatrix(size, size)
        matrix.applyEach { row, col, _ ->
            val radius = hypot(col - 140.0, row - 100.0)
            0.02 + 0.5 * exp(-radius / 15.0) + random.nextGaussian() * noise
        }
        return MatrixImage(size, size, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, _, _ -> matrix.copy() }
    }

    /** A hole of 60 x 80 pixels at the left. */
    private fun mask(): Matrix = FloatMatrix(size, size).also { m -> m.applyEach { row, col, _ -> if (col in 20 until 80 && row in 60 until 140) 0.0 else 1.0 } }

    private fun isCovered(mask: Matrix, x: Int, y: Int) = mask[y, x] > 0.5

    private fun chain(hdr: String) = listOf(
        "autoStretch: { targetBackground: 0.1 }\naddToHighDynamicRange: true",
        "sigmoid: { midpoint: 0.4, strength: 1.1 }\naddToHighDynamicRange: true",
        "sigmoid: { midpoint: 0.3, strength: 1.1 }\naddToHighDynamicRange: true",
        "highDynamicRange: $hdr",
    ).map { Yaml().loadAs(it, EnhanceStepConfig::class.java) }

    @Test
    fun `the sky level of a mosaic with a hole is the sky level of the sky alone`() {
        val base = sky(0.002)
        val mask = mask()
        val withHole = applyMask(base, mask)

        assertTrue(hdrChainLevels(withHole).sky < 0.001, "without the mask the black hole is the sky")
        assertEquals(hdrSkyMode(base), hdrSkyMode(withHole, mask), 0.003)
        assertEquals(hdrChainLevels(base).obj, hdrChainLevels(withHole, mask).obj, 0.02)
    }

    @Test
    fun `the exposures of a mosaic with a hole equal the exposures of the sky alone on covered pixels`() {
        val base = sky(0.002)
        val mask = mask()
        val withHole = applyMask(base, mask)
        val steps = chain("{}")

        // the statistics of the sky alone are measured on the same covered pixels
        val expected = hdrChainExposures(base, steps, mask)
        val actual = hdrChainExposures(withHole, steps, mask)

        assertEquals(expected.size, actual.size)
        for (i in expected.indices) for (y in 0 until size) for (x in 0 until size) {
            if (isCovered(mask, x, y)) assertEquals(expected[i][Channel.Red][y, x], actual[i][Channel.Red][y, x], 1e-5, "exposure $i ($x, $y)")
        }
    }

    @Test
    fun `the combination of a mosaic with a hole equals the combination of the sky alone on covered pixels and is black elsewhere`() {
        // noise free: the fill of the hole is exactly the sky, so that the weights at the edge are the same
        val base = sky(0.0)
        val mask = mask()
        val exposures = hdrChainExposures(base, chain("{}"))
        val config = HighDynamicRangeConfig()

        val expected = combineHighDynamicRange(exposures, config)
        val actual = combineHighDynamicRange(exposures, config, mask = mask)

        for (channel in expected.channels) for (y in 0 until size) for (x in 0 until size) {
            if (isCovered(mask, x, y)) assertEquals(expected[channel][y, x], actual[channel][y, x], 1e-6, "($x, $y)")
            else assertEquals(0.0, actual[channel][y, x], 0.0, "uncovered ($x, $y)")
        }
    }

    @Test
    fun `the combination in a file gives the same result with a mask`() {
        val base = sky(0.0)
        val mask = mask()
        val exposures = hdrChainExposures(base, chain("{}"))
        val config = HighDynamicRangeConfig()

        val inMemory = combineHighDynamicRange(exposures, config, hdrArraySupplier(maxMemory = Long.MAX_VALUE / 8), mask)
        val inFile = combineHighDynamicRange(exposures, config, hdrArraySupplier(maxMemory = 1), mask)

        for (y in 0 until size) for (x in 0 until size) {
            assertEquals(inMemory[Channel.Red][y, x], inFile[Channel.Red][y, x], 1e-6, "($x, $y)")
        }
    }

    @Test
    fun `the solved chain of a mosaic with a hole puts the sky of the sky alone on the target`() {
        val base = sky(0.002)
        val mask = mask()
        val withHole = applyMask(base, mask)

        val solved = solveHdrChain(withHole, chain("{ skyTarget: 0.12 }"), mask)

        assertEquals(0.12, hdrChainLevels(applyHdrChain(base, solved)).sky, 0.02)
    }

    @Test
    fun `the final levels ignore the uncovered area`() {
        val base = sky(0.002)
        val mask = mask()
        val withHole = applyMask(base, mask)
        val config = HighDynamicRangeConfig(finalSky = 0.1, finalObject = 0.9)

        val expected = applyHdrLevels(base, config)
        val actual = applyHdrLevels(withHole, config, mask)

        assertEquals(expected[Channel.Red][100, 120], actual[Channel.Red][100, 120], 0.02)
    }
}
