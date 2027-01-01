package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.crop.crop
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** The stretches measure only covered pixels: a large empty area gives the same stretch as the sky alone. */
class StretchMaskTest {

    private val skyHeight = 100
    private val width = 120
    private val channels = listOf(Channel.Red, Channel.Green, Channel.Blue)

    /** Sky with noise and a brighter band, in the top rows of [skyHeight] rows. */
    private fun sky(): Image {
        val random = Random(7)
        return MatrixImage(width, skyHeight, channels) { channel, _, _ ->
            val offset = 0.01 * channels.indexOf(channel)
            DoubleMatrix(skyHeight, width) { row, col ->
                val object_ = if (row in 40..50 && col in 40..80) 0.3 else 0.0
                0.05 + offset + object_ + (random.nextDouble() - 0.5) * 0.01
            }
        }
    }

    /** The sky in the top rows, below it an empty (black) area of [emptyHeight] rows. */
    private fun withEmptyArea(sky: Image, emptyHeight: Int): Pair<Image, Matrix> {
        val height = skyHeight + emptyHeight
        val image = MatrixImage(width, height, channels) { channel, _, _ ->
            DoubleMatrix(height, width) { row, col -> if (row < skyHeight) sky[channel][row, col] else 0.0 }
        }
        val mask = DoubleMatrix(height, width) { row, _ -> if (row < skyHeight) 1.0 else 0.0 }
        return Pair(image, mask)
    }

    private fun assertSkyEquals(expected: Image, actual: Image, message: String) {
        for (channel in channels) for (row in 0 until skyHeight) for (col in 0 until width) {
            assertEquals(expected[channel][row, col], actual[channel][row, col], 1e-12, "$message $channel ($col, $row)")
        }
    }

    private fun assertSkyDiffers(expected: Image, actual: Image, message: String) {
        var maxDifference = 0.0
        for (channel in channels) for (row in 0 until skyHeight) for (col in 0 until width) {
            maxDifference = maxOf(maxDifference, kotlin.math.abs(expected[channel][row, col] - actual[channel][row, col]))
        }
        assertTrue(maxDifference > 1e-3, "$message: no difference to the old behaviour ($maxDifference)")
    }

    @Test
    fun `auto stretch of a masked image equals the stretch of the sky alone`() {
        val sky = sky()
        for (emptyHeight in listOf(50, 150, 400)) {
            val (image, mask) = withEmptyArea(sky, emptyHeight)
            assertSkyEquals(sky.stretchAutoSTF(), image.stretchAutoSTF(mask = mask), "empty $emptyHeight")
        }
    }

    @Test
    fun `auto stretch per channel of a masked image equals the stretch of the sky alone`() {
        val sky = sky()
        val (image, mask) = withEmptyArea(sky, 150)
        assertSkyEquals(sky.stretchAutoSTF(perChannel = true), image.stretchAutoSTF(perChannel = true, mask = mask), "per channel")
    }

    @Test
    fun `auto stretch without mask still measures the empty area`() {
        val sky = sky()
        val (image, _) = withEmptyArea(sky, 150)
        assertSkyDiffers(sky.stretchAutoSTF(), image.stretchAutoSTF(), "auto stretch")
    }

    @Test
    fun `auto stretch sets the covered median to the target background with 60 percent uncovered`() {
        val sky = sky()
        val (image, mask) = withEmptyArea(sky, 150) // 60 percent of the canvas
        val stretched = image.stretchAutoSTF(targetBackground = 0.1, mask = mask)
        val covered = channels.flatMap { c -> (0 until skyHeight * width).map { stretched[c][it / width, it % width] } }.sorted()
        assertEquals(0.1, covered[covered.size / 2], 0.001)
    }

    @Test
    fun `linear percentile of a masked image equals the stretch of the sky alone`() {
        val sky = sky()
        for (emptyHeight in listOf(50, 400)) {
            val (image, mask) = withEmptyArea(sky, emptyHeight)
            assertSkyEquals(
                sky.stretchLinearPercentile(0.001, 0.999),
                image.stretchLinearPercentile(0.001, 0.999, mask = mask),
                "empty $emptyHeight"
            )
        }
    }

    @Test
    fun `linear percentile without mask still measures the empty area`() {
        val sky = sky()
        val (image, _) = withEmptyArea(sky, 150)
        assertSkyDiffers(sky.stretchLinearPercentile(0.001, 0.999), image.stretchLinearPercentile(0.001, 0.999), "linear percentile")
    }

    @Test
    fun `histogram of a measure region ignores uncovered pixels`() {
        val sky = sky()
        val (image, mask) = withEmptyArea(sky, 150)
        // region reaching into the empty area
        val region = image.crop(10, 50, 100, 120).histogram(mask.crop(50, 10, 120, 100))
        val skyRegion = sky.crop(10, 50, 100, 50).histogram()
        assertEquals(skyRegion.n, region.n)
        for (i in skyRegion.indices) assertEquals(skyRegion[i], region[i], "bin $i")
    }

    @Test
    fun `target stretch of a masked image equals the stretch of the sky alone`() {
        val sky = sky()
        val expected = sky.stretchToTarget(0.12, 0.85)
        for (emptyHeight in listOf(50, 400)) {
            val (image, mask) = withEmptyArea(sky, emptyHeight)
            val actual = image.stretchToTarget(0.12, 0.85, mask = mask)
            assertEquals(expected.asinhStrength, actual.asinhStrength, 1e-12, "strength, empty $emptyHeight")
            assertEquals(expected.midtones, actual.midtones, 1e-12, "midtones, empty $emptyHeight")
            assertSkyEquals(expected.image, actual.image, "empty $emptyHeight")
        }
    }

    @Test
    fun `target stretch without mask still measures the empty area`() {
        val sky = sky()
        val (image, _) = withEmptyArea(sky, 400)
        assertNotEquals(sky.stretchToTarget(0.12, 0.85).midtones, image.stretchToTarget(0.12, 0.85).midtones)
    }

    @Test
    fun `sigmoid GHS and arcsinh are pointwise and do not depend on the empty area`() {
        val sky = sky()
        val (image, _) = withEmptyArea(sky, 400)
        assertSkyEquals(sky.stretchSigmoidLike(0.1, 5.0), image.stretchSigmoidLike(0.1, 5.0), "sigmoid")
        assertSkyEquals(sky.stretchGHS(3.0, 2.0, 0.1), image.stretchGHS(3.0, 2.0, 0.1), "ghs")
        assertSkyEquals(sky.stretchAsinh(5.0), image.stretchAsinh(5.0), "arcsinh")
    }
}
