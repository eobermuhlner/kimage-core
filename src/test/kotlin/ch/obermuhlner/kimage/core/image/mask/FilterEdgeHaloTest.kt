package ch.obermuhlner.kimage.core.image.mask

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.filter.gaussianBlur3Filter
import ch.obermuhlner.kimage.core.image.filter.richardsonLucyDeconvolution
import ch.obermuhlner.kimage.core.image.filter.sharpenFilter
import ch.obermuhlner.kimage.core.image.filter.unsharpMaskFilter
import ch.obermuhlner.kimage.core.image.filter.wienerDeconvolution
import ch.obermuhlner.kimage.core.image.noise.reduceNoiseUsingMultiScaleMedianTransformOverAllChannels
import ch.obermuhlner.kimage.core.image.noise.tgvDenoise
import ch.obermuhlner.kimage.core.image.noise.thresholdSoft
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

/** Spatial filters run on the filled image must not leave a halo or ringing next to the hole. */
class FilterEdgeHaloTest {
    private val size = 96

    private fun sky(noiseSeed: Int): Image {
        val random = Random(noiseSeed)
        return MatrixImage(size, size, listOf(Channel.Red, Channel.Green, Channel.Blue)) { channel, rows, cols ->
            val offset = when (channel) { Channel.Red -> 0.0; Channel.Green -> 0.02; else -> 0.04 }
            FloatMatrix(rows, cols) { row, col -> (0.15 + offset + 0.0008 * col + 0.0005 * row + 0.001 * (random.nextDouble() - 0.5)).toFloat() }
        }
    }

    private fun covered(x: Int, y: Int) = !(x in 38..62 && y in 30..66)

    /** Distance (Chebyshev) of a covered pixel to the hole. */
    private fun distance(x: Int, y: Int): Int {
        val dx = maxOf(38 - x, x - 62, 0)
        val dy = maxOf(30 - y, y - 66, 0)
        return max(dx, dy)
    }

    private fun check(name: String, filter: (Image) -> Image) {
        val reference = sky(1)
        val mask: Matrix = FloatMatrix(size, size) { row, col -> if (covered(col, row)) 1f else 0f }
        val holed = MatrixImage(size, size, reference.channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> if (covered(col, row)) reference[channel][row, col].toFloat() else 0f }
        }
        val expected = filter(reference)
        val actual = applyMask(filter(fillUncovered(holed, mask)), mask)

        var farWorst = 0.0
        var nearWorst = 0.0
        for (channel in reference.channels) for (y in 0 until size) for (x in 0 until size) {
            if (!covered(x, y)) continue
            val d = distance(x, y)
            val deviation = abs(actual[channel][y, x] - expected[channel][y, x])
            if (d in 1..2) nearWorst = max(nearWorst, deviation) else if (d >= 3) farWorst = max(farWorst, deviation)
        }
        assertTrue(farWorst <= 0.01, "$name: deviation at 3 pixels or more $farWorst")
        assertTrue(nearWorst <= 0.03, "$name: deviation within 3 pixels $nearWorst")
    }

    @Test
    fun `blur leaves no halo`() = check("blur") { it.gaussianBlur3Filter() }

    @Test
    fun `sharpen leaves no halo`() = check("sharpen") { it.sharpenFilter() }

    @Test
    fun `unsharp mask leaves no halo`() = check("unsharp") { it.unsharpMaskFilter(3, 1.0) }

    @Test
    fun `reduce noise leaves no halo`() = check("reduceNoise") {
        it.reduceNoiseUsingMultiScaleMedianTransformOverAllChannels(listOf(0.0001)) { v, t -> thresholdSoft(v, t) }
    }

    @Test
    fun `tgv denoise leaves no halo`() = check("tgv") { it.tgvDenoise(100.0, 1.0, 2.0, 100) }

    @Test
    fun `richardson lucy deconvolution leaves no halo`() = check("richardsonLucy") { it.richardsonLucyDeconvolution(1.5, 10) }

    @Test
    fun `wiener deconvolution leaves no halo`() = check("wiener") { it.wienerDeconvolution(1.5, 10, 0.01) }
}
