package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin

class AutoCropTest {

    private fun translation(dx: Double, dy: Double): Matrix =
        DoubleMatrix.matrixOf(3, 3, 1.0, 0.0, dx, 0.0, 1.0, dy, 0.0, 0.0, 1.0)

    private val identity = translation(0.0, 0.0)

    @Test
    fun `without frames or shifts the full image is kept`() {
        assertEquals(CropRectangle(0, 0, 100, 80), coveredRectangle(100, 80, emptyList()))
        assertEquals(CropRectangle(0, 0, 100, 80), coveredRectangle(100, 80, listOf(identity, identity)))
    }

    @Test
    fun `shifted frames crop the uncovered borders`() {
        assertEquals(CropRectangle(10, 5, 90, 75), coveredRectangle(100, 80, listOf(identity, translation(10.0, 5.0))))
        assertEquals(CropRectangle(10, 0, 84, 80), coveredRectangle(100, 80, listOf(translation(10.0, 0.0), translation(-6.0, 0.0))))
    }

    @Test
    fun `minCoverage keeps pixels covered by enough frames`() {
        val transforms = listOf(identity, identity, translation(10.0, 0.0))

        assertEquals(CropRectangle(10, 0, 90, 80), coveredRectangle(100, 80, transforms, 1.0))
        assertEquals(CropRectangle(0, 0, 100, 80), coveredRectangle(100, 80, transforms, 0.6))
    }

    @Test
    fun `rotated frames give a rectangle where every pixel is covered`() {
        val angle = Math.toRadians(10.0)
        val rotation = DoubleMatrix.matrixOf(3, 3, cos(angle), -sin(angle), 0.0, sin(angle), cos(angle), 0.0, 0.0, 0.0, 1.0)

        val rectangle = coveredRectangle(100, 80, listOf(identity, rotation))!!

        val coverage = coverageMask(100, 80, rotation)
        for (y in rectangle.y until rectangle.y + rectangle.height) {
            for (x in rectangle.x until rectangle.x + rectangle.width) {
                assertEquals(1.0, coverage[y, x], "($x, $y)")
            }
        }
        assertTrue(rectangle.width * rectangle.height > 100 * 80 / 2, "$rectangle")
    }

    @Test
    fun `no rectangle if the frames do not overlap`() {
        assertNull(coveredRectangle(100, 80, listOf(identity, translation(200.0, 0.0))))
    }
}
