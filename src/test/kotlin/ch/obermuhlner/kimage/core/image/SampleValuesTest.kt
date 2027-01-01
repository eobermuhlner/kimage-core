package ch.obermuhlner.kimage.core.image

import ch.obermuhlner.kimage.astro.color.stretchAutoSTF
import ch.obermuhlner.kimage.core.image.values.sampleValues
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.math.medianAndMedianAbsoluteDeviation
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class SampleValuesTest {

    private fun rampImage(width: Int, height: Int): Image = MatrixImage(
        width, height,
        Channel.Red to DoubleMatrix.matrixOf(height, width) { row, col -> (row * width + col).toDouble() / (width * height) },
        Channel.Green to DoubleMatrix.matrixOf(height, width) { row, col -> 0.5 * (row * width + col).toDouble() / (width * height) },
        Channel.Blue to DoubleMatrix.matrixOf(height, width) { row, col -> 0.25 + 0.5 * col.toDouble() / width },
    )

    @Test
    fun smallImageReturnsAllValuesOfAllChannels() {
        val image = rampImage(4, 3)

        val values = image.sampleValues(1000)

        assertEquals(4 * 3 * 3, values.size)
        assertEquals(image[Channel.Red][0, 0], values[0], 0.0)
    }

    @Test
    fun largeImageIsSampledEvenlyAcrossAllChannels() {
        val image = rampImage(200, 100)

        val values = image.sampleValues(3000)

        assertTrue(values.size in 2000..3000, "size ${values.size}")
        // every channel is represented, the green channel never exceeds 0.5 and the blue channel is never below 0.25
        assertTrue(values.any { it > 0.9 }, "red reaches the maximum")
        assertTrue(values.count { it in 0.25..0.75 } > values.size / 4)
    }

    @Test
    fun sampleIsDeterministic() {
        val image = rampImage(200, 100)

        assertArrayEquals(image.sampleValues(500), image.sampleValues(500))
    }

    @Test
    fun medianAndMadOfDoubleArrayMatchesIterable() {
        val data = doubleArrayOf(0.9, 0.1, 0.4, 0.35, 0.8, 0.2, 0.55)

        val fromArray = data.medianAndMedianAbsoluteDeviation()
        val fromIterable = data.asIterable().medianAndMedianAbsoluteDeviation()

        assertEquals(fromIterable.first, fromArray.first, 1e-12)
        assertEquals(fromIterable.second, fromArray.second, 1e-12)
        assertEquals(listOf(0.9, 0.1, 0.4, 0.35, 0.8, 0.2, 0.55), data.toList(), "the input is not modified")
    }

    @Test
    fun autoStretchOfSampledStatisticsMatchesExactStatistics() {
        val image = rampImage(240, 120)

        val exact = image.stretchAutoSTF(maxSamples = Int.MAX_VALUE)
        val sampled = image.stretchAutoSTF(maxSamples = 2000)

        var maxDifference = 0.0
        for (channel in image.channels) {
            for (i in 0 until image[channel].size step 97) {
                maxDifference = maxOf(maxDifference, abs(exact[channel][i] - sampled[channel][i]))
            }
        }
        assertTrue(maxDifference < 0.02, "difference $maxDifference")
    }

    @Test
    fun maskedSampleContainsOnlyCoveredValues() {
        val image = rampImage(20, 10)
        val mask = DoubleMatrix.matrixOf(10, 20) { row, _ -> if (row < 4) 1.0 else 0.0 }

        val values = image.sampleValues(100000, mask = mask)

        assertEquals(4 * 20 * 3, values.size)
        val rows = 0 until 4
        val expected = image.channels.flatMap { c -> rows.flatMap { r -> (0 until 20).map { col -> image[c][r, col] } } }
        assertArrayEquals(expected.toDoubleArray(), values)
    }

    @Test
    fun maskedSampleRespectsTheCapOnCoveredPixels() {
        val image = rampImage(200, 100)
        val mask = DoubleMatrix.matrixOf(100, 200) { row, _ -> if (row < 30) 1.0 else 0.0 }

        val values = image.sampleValues(3000, mask = mask)

        assertTrue(values.size in 2000..3000, "size ${values.size}")
        assertTrue(values.all { it < 0.31 || it > 0.24 }, "only covered values")
    }

    @Test
    fun maskedSampleOfAnEmptyMaskIsEmpty() {
        val image = rampImage(20, 10)

        assertEquals(0, image.sampleValues(100, mask = DoubleMatrix.matrixOf(10, 20) { _, _ -> 0.0 }).size)
    }
}
