package ch.obermuhlner.kimage.core.image.stack

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class StackWeightsTest {

    private fun gray(value: Double): Image =
        MatrixImage(2, 2, listOf(Channel.Gray)) { _, _, _ -> FloatMatrix(2, 2) { _, _ -> value.toFloat() } }

    private fun stacked(algorithm: StackAlgorithm, values: List<Double>, weights: List<Double>, kappa: Double = 2.0): Double {
        val suppliers = values.map { value -> { gray(value) } }
        return stack(suppliers, StackConfig(algorithm = algorithm, kappa = kappa, weights = weights))[Channel.Gray][0, 0]
    }

    @Test
    fun `weighted average`() {
        assertEquals(0.35, stacked(StackAlgorithm.Average, listOf(0.2, 0.8), listOf(3.0, 1.0)), 1e-6)
    }

    @Test
    fun `missing values do not shift the weights`() {
        val suppliers = listOf(0.4, Double.NaN, 0.8).map { value -> { gray(value) } }
        val result = stack(suppliers, StackConfig(algorithm = StackAlgorithm.Average, weights = listOf(1.0, 100.0, 3.0)))
        assertEquals(0.7, result[Channel.Gray][0, 0], 1e-6)
    }

    @Test
    fun `sigma clip average rejects outliers and weights the remaining values`() {
        val values = listOf(0.9, 0.20, 0.21, 0.22, 0.20, 0.21, 0.22)
        val weights = listOf(100.0, 3.0, 1.0, 1.0, 1.0, 1.0, 1.0)
        val expected = (0.20 * 3 + 0.21 + 0.22 + 0.20 + 0.21 + 0.22) / 8
        assertEquals(expected, stacked(StackAlgorithm.SigmaClipAverage, values, weights), 1e-6)
    }

    @Test
    fun `equal weights give the unweighted result`() {
        val values = listOf(0.9, 0.20, 0.25, 0.22, 0.19, 0.21, 0.30)
        for (algorithm in StackAlgorithm.entries.filter { it.supportsWeights && it != StackAlgorithm.Drizzle }) {
            val unweighted = stack(values.map { v -> { gray(v) } }, StackConfig(algorithm = algorithm))[Channel.Gray][0, 0]
            assertEquals(unweighted, stacked(algorithm, values, List(values.size) { 1.0 }), 1e-6, algorithm.name)
        }
    }

    @Test
    fun `median does not support weights`() {
        assertThrows<IllegalArgumentException> { stacked(StackAlgorithm.Median, listOf(0.2, 0.8), listOf(3.0, 1.0)) }
    }

    @Test
    fun `drizzle weights the frames`() {
        for (rejection in DrizzleRejection.entries) {
            val frames = listOf(0.2, 0.8).map { value -> gray(value) to DoubleMatrix.identity(3) }
            val result = drizzle(
                frames.map { (image, transform) -> ({ image } to transform) },
                DrizzleConfig(scale = 1.0, pixfrac = 1.0, rejection = rejection, kappa = 2.0),
                weights = listOf(3.0, 1.0),
            )
            assertEquals(0.35, result[Channel.Gray][0, 0], 1e-6, rejection.name)
        }
    }
}
