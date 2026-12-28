package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.matrix.Matrix
import ch.obermuhlner.kimage.util.parallelMapOrdered
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CalculateTransformationConcurrencyTest {

    private fun values(matrix: Matrix): List<Double> = (0 until matrix.rows).flatMap { r -> (0 until matrix.cols).map { c -> matrix[r, c] } }

    @Test
    fun `concurrent calls give the same result as one sequential call`() {
        val random = Random(7)
        val reference = List(60) { Star(random.nextDouble(5.0, 195.0), random.nextDouble(5.0, 195.0), random.nextDouble(0.2, 1.0), 2.0, 2.0) }
        val other = reference.map { Star(it.x + 4.3, it.y - 2.1, it.brightness, it.fwhmX, it.fwhmY) } +
            List(10) { Star(random.nextDouble(5.0, 195.0), random.nextDouble(5.0, 195.0), random.nextDouble(0.2, 1.0), 2.0, 2.0) }

        val expected = calculateTransformationMatrix(reference, other, 200, 200)
        assertNotNull(expected)

        val results = (1..8).toList().parallelMapOrdered(8) { _, _ -> calculateTransformationMatrix(reference, other, 200, 200) }

        for (result in results) {
            assertNotNull(result)
            assertEquals(values(expected!!), values(result!!))
        }
    }
}
