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

    @Test
    fun translatedSmallFrameWithNoisyStarsIsAligned() {
        // Small noisy frames (like debayered 50x50 test frames): positional noise and brightness jitter
        // break quad matching, but the frames only differ by a translation.
        val width = 50
        val height = 50
        for (seed in 1..10) {
            val random = kotlin.random.Random(seed)
            val referenceStars = (0 until 40).map { star(random.nextDouble(0.0, 50.0), random.nextDouble(0.0, 50.0), random.nextDouble(0.1, 0.9)) }
            val dx = random.nextDouble(-3.0, 3.0)
            val dy = random.nextDouble(-3.0, 3.0)
            val otherStars = referenceStars.map {
                star(it.x + dx + random.nextDouble(-0.5, 0.5), it.y + dy + random.nextDouble(-0.5, 0.5), (it.brightness + random.nextDouble(-0.2, 0.2)).coerceIn(0.0, 1.0))
            }.sortedByDescending { it.brightness }

            val transform = calculateTransformationMatrix(referenceStars.sortedByDescending { it.brightness }, otherStars, width, height, positionTolerance = 2.0)
            requireNotNull(transform) { "seed $seed: no transformation found" }
            val components = decomposeTransformationMatrix(transform)

            assertEquals(0.0, components.rotation, 1.0, "seed $seed rotation")
            assertEquals(1.0, components.scaleX, 0.03, "seed $seed scaleX")
            assertEquals(1.0, components.scaleY, 0.03, "seed $seed scaleY")
            assertEquals(-dx, components.translationX, 0.5, "seed $seed translationX")
            assertEquals(-dy, components.translationY, 0.5, "seed $seed translationY")
        }
    }

    @Test
    fun transformationIsRefinedUsingAllMatchedStars() {
        // A transformation fitted from only 3 noisy stars is imprecise; refining with all matched stars averages the noise.
        val width = 1000
        val height = 1000
        for (seed in 1..5) {
            val random = java.util.Random(seed.toLong())
            val referenceStars = (0 until 60).map { star(50.0 + random.nextDouble() * 900.0, 50.0 + random.nextDouble() * 900.0, 0.1 + 0.8 * random.nextDouble()) }
                .sortedByDescending { it.brightness }
            val otherStars = referenceStars.map { star(it.x + 7.3 + 0.3 * random.nextGaussian(), it.y - 4.6 + 0.3 * random.nextGaussian(), it.brightness) }

            val transform = calculateTransformationMatrix(referenceStars, otherStars, width, height, positionTolerance = 2.0)!!
            val components = decomposeTransformationMatrix(transform)

            assertEquals(-7.3, components.translationX, 0.1, "seed $seed translationX")
            assertEquals(4.6, components.translationY, 0.1, "seed $seed translationY")
            assertEquals(1.0, components.scaleX, 0.002, "seed $seed scaleX")
            assertEquals(0.0, components.rotation, 0.1, "seed $seed rotation")
        }
    }
}
