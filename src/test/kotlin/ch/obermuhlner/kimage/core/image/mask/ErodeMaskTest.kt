package ch.obermuhlner.kimage.core.image.mask

import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ErodeMaskTest {

    private fun maskOf(width: Int, height: Int, covered: (x: Int, y: Int) -> Boolean): Matrix =
        FloatMatrix(height, width) { row, col -> if (covered(col, row)) 1f else 0f }

    @Test
    fun `the named constant is 2`() {
        assertEquals(2, COVERAGE_EDGE_ERODE_PIXELS)
    }

    @Test
    fun `the black band at a straight edge has exactly the requested width`() {
        val mask = maskOf(40, 20) { x, _ -> x >= 15 }
        for (pixels in listOf(1, 2, 3)) {
            val eroded = erodeMask(mask, pixels)
            for (y in 0 until 20) for (x in 0 until 40) {
                val expected = x >= 15 + pixels
                assertEquals(expected, eroded[y, x] > COVERED_THRESHOLD, "pixels $pixels at ($x, $y)")
            }
        }
    }

    @Test
    fun `the result is binary and the input is not modified`() {
        val mask = maskOf(30, 30) { x, y -> (x - 15) * (x - 15) + (y - 15) * (y - 15) < 100 }
        val before = FloatMatrix(30, 30) { row, col -> mask[row, col].toFloat() }
        val eroded = erodeMask(mask, 2)
        for (index in 0 until 900) {
            assertTrue(eroded[index] == 0.0 || eroded[index] == 1.0, "value ${eroded[index]}")
            assertEquals(before[index], mask[index], 0.0)
            if (eroded[index] == 1.0) assertEquals(1.0, mask[index], 0.0)
        }
        assertTrue((0 until 900).any { eroded[it] == 0.0 && mask[it] == 1.0 })
    }

    @Test
    fun `zero pixels returns an equal mask`() {
        val mask = maskOf(10, 10) { x, _ -> x > 3 }
        val eroded = erodeMask(mask, 0)
        for (index in 0 until 100) assertEquals(mask[index], eroded[index], 0.0)
    }

    @Test
    fun `empty and full masks stay empty and full, the image border is not an edge`() {
        val empty = erodeMask(maskOf(12, 9) { _, _ -> false }, 2)
        val full = erodeMask(maskOf(12, 9) { _, _ -> true }, 2)
        for (index in 0 until 12 * 9) {
            assertEquals(0.0, empty[index], 0.0)
            assertEquals(1.0, full[index], 0.0)
        }
    }
}
