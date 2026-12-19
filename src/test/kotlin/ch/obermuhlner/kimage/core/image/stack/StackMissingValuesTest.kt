package ch.obermuhlner.kimage.core.image.stack

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * NaN pixels mark missing data (e.g. pixels outside an aligned frame) and must be ignored by stacking.
 */
class StackMissingValuesTest {

    /** 3x1 images: pixel 0 is missing (NaN) in the last image, pixel 2 is missing in all images. */
    private fun images(values: List<Double>): List<() -> Image> = values.mapIndexed { index, value ->
        {
            val m = DoubleMatrix(1, 3) { _, col ->
                when {
                    col == 2 -> Double.NaN
                    col == 0 && index == values.size - 1 -> Double.NaN
                    else -> value
                }
            }
            MatrixImage(3, 1, Channel.Red to m, Channel.Green to m, Channel.Blue to m)
        }
    }

    private val values = listOf(0.2, 0.4, 0.6, 0.8, 0.1)

    private fun assertPixel(expected: Double, image: Image, x: Int, message: String) {
        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            assertEquals(expected, image[x, 0, channel], 1e-6, "$message $channel")
        }
    }

    @Test
    fun `average ignores missing values`() {
        val result = stack(images(values), StackConfig(algorithm = StackAlgorithm.Average))

        assertPixel((0.2 + 0.4 + 0.6 + 0.8) / 4, result, 0, "partially missing pixel")
        assertPixel(values.average(), result, 1, "complete pixel")
    }

    @Test
    fun `median ignores missing values`() {
        val result = stack(images(values), StackConfig(algorithm = StackAlgorithm.Median))

        assertPixel(listOf(0.2, 0.4, 0.6, 0.8).sorted().let { (it[1] + it[2]) / 2 }, result, 0, "partially missing pixel")
        assertPixel(0.4, result, 1, "complete pixel")
    }

    @Test
    fun `sigma clip average ignores missing values`() {
        val result = stack(images(values), StackConfig(algorithm = StackAlgorithm.SigmaClipAverage, kappa = 3.0))

        assertPixel((0.2 + 0.4 + 0.6 + 0.8) / 4, result, 0, "partially missing pixel")
    }

    @Test
    fun `pixel missing in all images stacks to zero`() {
        for (algorithm in StackAlgorithm.entries.filter { it != StackAlgorithm.Drizzle }) {
            val result = stack(images(values), StackConfig(algorithm = algorithm))

            assertPixel(0.0, result, 2, "$algorithm all missing")
        }
    }

    @Test
    fun `tile based stacking ignores missing values`() {
        val result = stack(images(values), StackConfig(algorithm = StackAlgorithm.Average, maxDiskSpaceBytes = 0L))

        assertPixel((0.2 + 0.4 + 0.6 + 0.8) / 4, result, 0, "partially missing pixel")
        assertPixel(0.0, result, 2, "all missing")
    }
}
