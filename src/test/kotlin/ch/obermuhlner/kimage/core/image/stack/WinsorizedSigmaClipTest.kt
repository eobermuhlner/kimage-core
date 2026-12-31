package ch.obermuhlner.kimage.core.image.stack

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.math.huberWinsorizedSigmaClip
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.sqrt

/** A satellite trail in a few of many frames must neither stay visible nor cause that good values are rejected. */
class WinsorizedSigmaClipTest {

    private val size = 40
    private val sigma = 0.01

    private fun noiseFrames(count: Int, level: Double, random: Random): List<Image> = List(count) {
        MatrixImage(size, size, listOf(Channel.Gray)) { _, rows, cols ->
            FloatMatrix(rows, cols) { _, _ -> (level + sigma * random.nextGaussian()).toFloat() }
        }
    }

    private fun trailFrames(count: Int, level: Double): List<Image> = List(count) {
        MatrixImage(size, size, listOf(Channel.Gray)) { _, rows, cols -> FloatMatrix(rows, cols) { _, _ -> level.toFloat() } }
    }

    private fun stacked(frames: List<Image>, algorithm: StackAlgorithm, weighted: Boolean): DoubleArray {
        val weights = if (weighted) List(frames.size) { 1.0 + it % 2 } else null
        val matrix = stack(frames.map { { it } }, StackConfig(algorithm = algorithm, weights = weights))[Channel.Gray]
        return DoubleArray(size * size) { matrix[it] }
    }

    private fun rms(values: DoubleArray, center: Double) = sqrt(values.sumOf { (it - center) * (it - center) } / values.size)

    @Test
    fun `one trail does not increase the noise of the average`() {
        val frames = noiseFrames(200, 0.2, Random(1)) + trailFrames(1, 0.5)
        for (weighted in listOf(false, true)) {
            val ideal = rms(stacked(frames.dropLast(1), StackAlgorithm.Average, weighted), 0.2)
            val actual = rms(stacked(frames, StackAlgorithm.WinsorizedSigmaClipAverage, weighted), 0.2)
            assertTrue(actual < 1.1 * ideal, "weighted=$weighted: noise $actual, without trail $ideal")
        }
    }

    @Test
    fun `trails in some frames leave no line`() {
        val frames = noiseFrames(190, 0.2, Random(2)) + trailFrames(10, 0.5)
        for (weighted in listOf(false, true)) {
            val mean = stacked(frames, StackAlgorithm.WinsorizedSigmaClipAverage, weighted).average()
            assertEquals(0.2, mean, 0.01 * sigma, "weighted=$weighted")
        }
    }

    @Test
    fun `one trail leaves no line if the nights have different levels`() {
        val random = Random(3)
        val nights = noiseFrames(134, 0.2, random) + noiseFrames(66, 0.225, random)
        for (weighted in listOf(false, true)) {
            val beside = stacked(nights, StackAlgorithm.WinsorizedSigmaClipAverage, weighted).average()
            val onTrail = stacked(nights + trailFrames(1, 0.5), StackAlgorithm.WinsorizedSigmaClipAverage, weighted).average()
            assertEquals(beside, onTrail, 0.05 * sigma, "weighted=$weighted")
        }
    }

    @Test
    fun `rejects the outlier and keeps the original values in their order`() {
        val values = doubleArrayOf(0.22, 0.9, 0.20, 0.25, 0.19, 0.21, 0.23)
        assertArrayEquals(doubleArrayOf(0.22, 0.20, 0.25, 0.19, 0.21, 0.23), values.huberWinsorizedSigmaClip(2.0))
        val floats = FloatArray(values.size) { values[it].toFloat() }
        assertArrayEquals(floatArrayOf(0.22f, 0.20f, 0.25f, 0.19f, 0.21f, 0.23f), floats.huberWinsorizedSigmaClip(2f))
    }

    @Test
    fun `keeps identical values`() {
        assertArrayEquals(doubleArrayOf(0.3, 0.3, 0.3), doubleArrayOf(0.3, 0.3, 0.3).huberWinsorizedSigmaClip(2.0))
        assertArrayEquals(doubleArrayOf(0.3), doubleArrayOf(0.3).huberWinsorizedSigmaClip(2.0))
        assertArrayEquals(doubleArrayOf(0.3, 0.3, 0.3), doubleArrayOf(0.3, 0.9, 0.3, 0.3).huberWinsorizedSigmaClip(2.0))
    }
}
