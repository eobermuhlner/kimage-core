package ch.obermuhlner.kimage.core.image.mask

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class FillUncoveredTest {

    private fun skyImage(width: Int, height: Int, sky: (x: Int, y: Int) -> Double): Image =
        MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue)) { channel, rows, cols ->
            val offset = when (channel) { Channel.Red -> 0.0; Channel.Green -> 0.1; else -> 0.2 }
            FloatMatrix(rows, cols) { row, col -> (sky(col, row) + offset).toFloat() }
        }

    private fun maskOf(width: Int, height: Int, covered: (x: Int, y: Int) -> Boolean): Matrix =
        FloatMatrix(height, width) { row, col -> if (covered(col, row)) 1f else 0f }

    @Test
    fun `covered pixels are returned unchanged`() {
        val image = skyImage(40, 30) { x, y -> 0.2 + 0.005 * x + 0.003 * y }
        val mask = maskOf(40, 30) { x, _ -> x < 25 }
        val filled = fillUncovered(image, mask)

        for (channel in image.channels) for (y in 0 until 30) for (x in 0 until 25) {
            assertEquals(image.getPixel(x, y, channel), filled.getPixel(x, y, channel), 0.0)
        }
    }

    @Test
    fun `the filled area continues a smooth sky without a step at the border`() {
        val image = skyImage(64, 64) { x, y -> 0.3 + 0.002 * x + 0.001 * y }
        val mask = maskOf(64, 64) { x, _ -> x < 40 }
        val filled = fillUncovered(image, mask)

        for (y in 0 until 64) {
            val step = abs(filled.getPixel(40, y, Channel.Red) - filled.getPixel(39, y, Channel.Red))
            assertTrue(step < 0.03, "step $step at row $y")
            for (x in 40 until 64) {
                val value = filled.getPixel(x, y, Channel.Red)
                assertTrue(value in 0.25..0.6, "filled value $value at ($x, $y)")
            }
        }
    }

    @Test
    fun `a large hole fades towards the median of the covered pixels`() {
        val image = skyImage(200, 200) { _, _ -> 0.4 }
        // covered: a small stripe only, everything else is a large hole
        val mask = maskOf(200, 200) { x, _ -> x < 10 }
        val filled = fillUncovered(image, mask)

        assertEquals(0.4, filled.getPixel(190, 100, Channel.Red), 0.01)
        assertEquals(0.5, filled.getPixel(190, 100, Channel.Green), 0.01)
        assertEquals(0.6, filled.getPixel(100, 190, Channel.Blue), 0.01)
    }

    @Test
    fun `the median ignores the values of the uncovered pixels`() {
        val image = skyImage(100, 100) { x, _ -> if (x < 20) 0.3 else 0.9 }
        val mask = maskOf(100, 100) { x, _ -> x < 20 }
        val filled = fillUncovered(image, mask)

        assertEquals(0.3, filled.getPixel(90, 50, Channel.Red), 0.01)
    }

    @Test
    fun `an all covered image is unchanged`() {
        val image = skyImage(20, 20) { x, y -> 0.1 + 0.01 * x - 0.002 * y }
        val filled = fillUncovered(image, maskOf(20, 20) { _, _ -> true })

        for (channel in image.channels) for (y in 0 until 20) for (x in 0 until 20) {
            assertEquals(image.getPixel(x, y, channel), filled.getPixel(x, y, channel), 0.0)
        }
    }

    @Test
    fun `an all empty image gets no values from nowhere`() {
        val image = skyImage(20, 20) { _, _ -> 0.5 }
        val filled = fillUncovered(image, maskOf(20, 20) { _, _ -> false })

        for (channel in image.channels) for (y in 0 until 20) for (x in 0 until 20) {
            assertEquals(0.0, filled.getPixel(x, y, channel), 0.0)
        }
    }

    @Test
    fun `the input image is not modified`() {
        val image = skyImage(20, 20) { _, _ -> 0.5 }
        fillUncovered(image, maskOf(20, 20) { x, _ -> x < 5 })
        assertEquals(0.5, image.getPixel(15, 3, Channel.Red), 1e-6)
    }
}
