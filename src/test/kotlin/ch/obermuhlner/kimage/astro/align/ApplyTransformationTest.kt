package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.math.cos
import kotlin.math.sin
import org.junit.jupiter.api.Test

class ApplyTransformationTest {

    private fun uniformImage(width: Int, height: Int, value: Double = 0.5): MatrixImage {
        val m = DoubleMatrix.matrixOf(height, width) { _, _ -> value }
        return MatrixImage(width, height, Channel.Red to m, Channel.Green to m, Channel.Blue to m)
    }

    @Test
    fun `applyTransformationToImage with identity matrix preserves last column and row`() {
        val width = 10
        val height = 10
        val image = uniformImage(width, height)

        val identity = DoubleMatrix.matrixOf(3, 3,
            1.0, 0.0, 0.0,
            0.0, 1.0, 0.0,
            0.0, 0.0, 1.0
        )
        val result = applyTransformationToImage(image, identity)

        for (y in 0 until height) {
            assertEquals(0.5, result[width - 1, y, Channel.Red], 1e-5,
                "Last column at y=$y should not be black")
        }
        for (x in 0 until width) {
            assertEquals(0.5, result[x, height - 1, Channel.Red], 1e-5,
                "Last row at x=$x should not be black")
        }
    }

    @Test
    fun `applyTransformationToImage interior pixels are preserved by identity`() {
        val width = 10
        val height = 10
        val image = uniformImage(width, height)
        val identity = DoubleMatrix.matrixOf(3, 3,
            1.0, 0.0, 0.0,
            0.0, 1.0, 0.0,
            0.0, 0.0, 1.0
        )
        val result = applyTransformationToImage(image, identity)

        for (y in 0 until height - 1) {
            for (x in 0 until width - 1) {
                assertEquals(0.5, result[x, y, Channel.Red], 1e-5, "Pixel [$x,$y] should be 0.5")
            }
        }
    }

    @Test
    fun `applyTransformationToImage translation with floating point noise keeps first valid column and row`() {
        val width = 50
        val height = 50
        val image = uniformImage(width, height)

        // Translation by (1, 2) as produced by least squares fitting, with rounding noise in the scale.
        // The source coordinate of the first valid column/row lands at about -3.5e-15 instead of 0.
        val noisyTranslation = DoubleMatrix.matrixOf(3, 3,
            0.9999999999999999, 0.0, 1.0,
            0.0, 0.9999999999999999, 2.0,
            0.0, 0.0, 1.0
        )
        val result = applyTransformationToImage(image, noisyTranslation)

        for (y in 2 until height) {
            assertEquals(0.5, result[1, y, Channel.Red], 1e-5, "First valid column at y=$y should not be black")
        }
        for (x in 1 until width) {
            assertEquals(0.5, result[x, 2, Channel.Red], 1e-5, "First valid row at x=$x should not be black")
        }
        for (y in 0 until height) {
            assertEquals(0.0, result[0, y, Channel.Red], 1e-5, "Column 0 maps outside the source and stays black")
        }
        for (x in 0 until width) {
            assertEquals(0.0, result[x, 1, Channel.Red], 1e-5, "Row 1 maps outside the source and stays black")
        }
    }

    private fun transforms() = listOf(
        "identity" to DoubleMatrix.identity(3),
        "translation" to DoubleMatrix.matrixOf(3, 3, 1.0, 0.0, 2.6, 0.0, 1.0, -3.3, 0.0, 0.0, 1.0),
        "noisy translation" to DoubleMatrix.matrixOf(3, 3, 0.9999999999999999, 0.0, 1.0, 0.0, 0.9999999999999999, 2.0, 0.0, 0.0, 1.0),
        "rotation" to DoubleMatrix.matrixOf(3, 3, cos(0.3), -sin(0.3), 1.5, sin(0.3), cos(0.3), -0.7, 0.0, 0.0, 1.0),
        "scale" to DoubleMatrix.matrixOf(3, 3, 1.1, 0.0, 0.0, 0.0, 1.1, 0.0, 0.0, 0.0, 1.0),
    )

    @Test
    fun `coverageMask marks exactly the pixels filled by applyTransformationToImage`() {
        val width = 30
        val height = 20
        val image = uniformImage(width, height, 1.0)
        for ((name, transform) in transforms()) {
            val transformed = applyTransformationToImage(image, transform)
            val coverage = coverageMask(width, height, transform)

            for (y in 0 until height) {
                for (x in 0 until width) {
                    val filled = transformed[x, y, Channel.Red] > 0.0
                    assertEquals(if (filled) 1.0 else 0.0, coverage[y, x], "$name at ($x, $y)")
                }
            }
        }
    }

    @Test
    fun `coverageMask of a translation leaves the uncovered border`() {
        val coverage = coverageMask(10, 10, DoubleMatrix.matrixOf(3, 3, 1.0, 0.0, 2.0, 0.0, 1.0, -1.0, 0.0, 0.0, 1.0))

        for (y in 0 until 10) {
            for (x in 0 until 10) {
                val expected = x >= 2 && y < 9
                assertEquals(if (expected) 1.0 else 0.0, coverage[y, x], "($x, $y)")
            }
        }
    }

    @Test
    fun `maskUncovered sets uncovered pixels to NaN without modifying the input`() {
        val image = uniformImage(10, 10, 0.5)
        val coverage = coverageMask(10, 10, DoubleMatrix.matrixOf(3, 3, 1.0, 0.0, 2.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0))

        val masked = image.maskUncovered(coverage)

        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            assertTrue(masked[0, 5, channel].isNaN(), "uncovered $channel")
            assertTrue(masked[1, 5, channel].isNaN(), "uncovered $channel")
            assertEquals(0.5, masked[2, 5, channel], 1e-9, "covered $channel")
            assertEquals(0.5, image[0, 5, channel], 1e-9, "input unchanged $channel")
        }
    }
}
