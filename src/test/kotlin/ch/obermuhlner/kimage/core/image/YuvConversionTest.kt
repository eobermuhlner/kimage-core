package ch.obermuhlner.kimage.core.image

import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class YuvConversionTest {

    @Test
    fun `RGB to YUV and back returns the same colors`() {
        for ((r, g, b) in listOf(Triple(0.2, 0.4, 0.8), Triple(0.9, 0.3, 0.1), Triple(0.0, 0.0, 1.0), Triple(0.5, 0.5, 0.5))) {
            val rgb = MatrixImage(DoubleMatrix(1, 1) { _, _ -> r }, DoubleMatrix(1, 1) { _, _ -> g }, DoubleMatrix(1, 1) { _, _ -> b })
            val yuv = MatrixImage(1, 1, Channel.Y to rgb[Channel.Y], Channel.U to rgb[Channel.U], Channel.V to rgb[Channel.V])

            assertEquals(r, yuv[Channel.Red][0, 0], 0.005, "red of $r $g $b")
            assertEquals(g, yuv[Channel.Green][0, 0], 0.005, "green of $r $g $b")
            assertEquals(b, yuv[Channel.Blue][0, 0], 0.005, "blue of $r $g $b")
        }
    }
}
