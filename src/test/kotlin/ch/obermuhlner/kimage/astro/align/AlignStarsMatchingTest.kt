package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AlignStarsMatchingTest {

    private fun star(x: Double, y: Double, brightness: Double = 0.5) = Star(x, y, brightness, 3.0, 3.0)

    @Test
    fun countInliersMatchesEachReferenceStarOnlyOnce() {
        val referenceStars = listOf(star(50.0, 50.0))
        // A collapsed transformation maps many stars onto the same reference star.
        val transformedStars = listOf(star(50.0, 50.0), star(50.5, 50.0), star(50.0, 50.5), star(49.5, 50.0))

        assertEquals(1, countInliers(transformedStars, referenceStars, 2.0))
    }

    @Test
    fun scoreMatchesEachReferenceStarOnlyOnce() {
        val referenceStars = listOf(star(50.0, 50.0))
        val transformedStars = listOf(star(50.0, 50.0), star(50.0, 50.0), star(50.0, 50.0))

        assertEquals(1.0, calculateScore(transformedStars, referenceStars, 2.0), 1e-9)
    }

    @Test
    fun collapsedTransformationIsRejectedForDenseReferenceCluster() {
        val random = kotlin.random.Random(42)
        val width = 1000
        val height = 1000
        // Sparse field stars spread across the image
        val field = (0 until 40).map { star(random.nextDouble(50.0, 950.0), random.nextDouble(50.0, 950.0), random.nextDouble(0.3, 0.9)) }
        // Dense cluster of detections (e.g. nebula core of M42)
        val cluster = (0 until 60).map { star(500.0 + random.nextDouble(-30.0, 30.0), 300.0 + random.nextDouble(-30.0, 30.0), random.nextDouble(0.3, 0.9)) }
        val referenceStars = (field + cluster).sortedByDescending { it.brightness }
        val otherStars = referenceStars.map { star(it.x + 7.0, it.y - 4.0, it.brightness) }

        val transform = calculateTransformationMatrix(referenceStars, otherStars, width, height, positionTolerance = 2.0)!!
        val components = decomposeTransformationMatrix(transform)

        assertEquals(1.0, components.scaleX, 0.01)
        assertEquals(1.0, components.scaleY, 0.01)
        assertEquals(-7.0, components.translationX, 0.5)
        assertEquals(4.0, components.translationY, 0.5)
    }

    @Test
    fun defaultScaleBoundsRejectCollapsedTransformation() {
        val collapsed = DoubleMatrix.matrixOf(3, 3,
            0.03, 0.0, 10.0,
            0.0, 0.03, -240.0,
            0.0, 0.0, 1.0)
        assertTrue(!isPlausibleScale(decomposeTransformationMatrix(collapsed), DEFAULT_MIN_SCALE, DEFAULT_MAX_SCALE))
        assertTrue(isPlausibleScale(decomposeTransformationMatrix(DoubleMatrix.identity(3)), DEFAULT_MIN_SCALE, DEFAULT_MAX_SCALE))
    }
}
