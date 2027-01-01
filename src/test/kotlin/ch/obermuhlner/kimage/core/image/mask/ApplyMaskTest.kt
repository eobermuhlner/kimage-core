package ch.obermuhlner.kimage.core.image.mask

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ApplyMaskTest {

    @Test
    fun `uncovered pixels are exactly zero in every channel and covered pixels are unchanged`() {
        val image = MatrixImage(8, 6, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> 0.1f + 0.01f * row + 0.02f * col }
        }
        val mask = FloatMatrix(6, 8) { row, col -> if (col < 3 || row == 4) 0f else 1f }

        val result = applyMask(image, mask)

        for (channel in image.channels) for (y in 0 until 6) for (x in 0 until 8) {
            val expected = if (x < 3 || y == 4) 0.0 else image.getPixel(x, y, channel)
            assertEquals(expected, result.getPixel(x, y, channel), 0.0)
        }
    }
}
