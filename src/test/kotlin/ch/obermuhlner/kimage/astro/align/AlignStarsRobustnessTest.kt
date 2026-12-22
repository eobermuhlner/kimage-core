package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

class AlignStarsRobustnessTest {

    private fun star(x: Double, y: Double, brightness: Double = 0.5, fwhm: Double = 3.0) = Star(x, y, brightness, fwhm, fwhm)

    private fun randomField(seed: Int, count: Int, width: Int, height: Int): List<Star> {
        val random = Random(seed)
        return (0 until count).map { star(random.nextDouble(50.0, width - 50.0), random.nextDouble(50.0, height - 50.0), random.nextDouble(0.1, 0.9)) }
            .sortedByDescending { it.brightness }
    }

    /** Moves the stars like a frame that is rotated by [degrees] around the image center, scaled and shifted. */
    private fun moved(stars: List<Star>, width: Int, height: Int, degrees: Double, scaleX: Double = 1.0, scaleY: Double = 1.0, dx: Double = 0.0, dy: Double = 0.0): List<Star> {
        val cx = width / 2.0
        val cy = height / 2.0
        val a = degrees * PI / 180.0
        return stars.map {
            val x = (it.x - cx) * scaleX
            val y = (it.y - cy) * scaleY
            star(cx + x * cos(a) - y * sin(a) + dx, cy + x * sin(a) + y * cos(a) + dy, it.brightness)
        }
    }

    private fun fractionMatched(transform: ch.obermuhlner.kimage.core.matrix.Matrix, other: List<Star>, reference: List<Star>, width: Int, height: Int): Double =
        countInliers(applyTransformationToStars(other, transform, width, height), reference, 1.5).toDouble() / other.size

    // --- duplicates ---------------------------------------------------------------------------------------------

    @Test
    fun `deduplicate keeps the brightest star of each group`() {
        val stars = listOf(
            star(100.0, 100.0, 0.9),
            star(101.0, 100.5, 0.8),
            star(99.0, 99.0, 0.7),
            star(300.0, 300.0, 0.6),
            star(302.0, 301.0, 0.5),
        )

        val result = deduplicateStars(stars, 5.0)

        assertEquals(listOf(0.9, 0.6), result.map { it.brightness })
        assertEquals(100.0, result[0].x, 1e-9)
    }

    @Test
    fun `deduplicate keeps stars that are far enough apart and the brightness order`() {
        val stars = listOf(star(10.0, 10.0, 0.9), star(30.0, 10.0, 0.8), star(50.0, 10.0, 0.7))

        assertEquals(stars, deduplicateStars(stars, 5.0))
    }

    @Test
    fun `small neighbouring stars are not merged`() {
        // two real stars 2 px apart, both narrow: they are different stars
        val stars = listOf(star(100.0, 100.0, 0.9, fwhm = 1.0), star(102.0, 100.0, 0.8, fwhm = 1.0))

        assertEquals(2, deduplicateStars(stars, 10.0).size)
    }

    @Test
    fun `a wide saturated star merges its detections up to the maximum separation`() {
        val stars = listOf(
            star(100.0, 100.0, 0.9, fwhm = 30.0),
            star(109.0, 100.0, 0.8, fwhm = 30.0),   // inside the width of the bright star
            star(112.0, 100.0, 0.7, fwhm = 30.0),   // beyond the maximum separation of 10 px
        )

        val result = deduplicateStars(stars, 10.0)

        assertEquals(listOf(0.9, 0.7), result.map { it.brightness })
    }

    @Test
    fun `deduplicate sorts unsorted input by brightness`() {
        val stars = listOf(star(10.0, 10.0, 0.2), star(100.0, 100.0, 0.9), star(11.0, 10.0, 0.5))

        val result = deduplicateStars(stars, 5.0)

        assertEquals(listOf(0.9, 0.5), result.map { it.brightness })
    }

    @Test
    fun `a saturated star with a noisy plateau is found as several stars that deduplicate to one`() {
        val size = 120
        val random = Random(7)
        val matrix = DoubleMatrix(size, size) { row, col ->
            val r = hypot(col - 60.0, row - 60.0)
            if (r < 3.0) 0.98 + random.nextDouble(0.0, 0.02) else (0.05 + 0.9 * kotlin.math.exp(-r * r / 40.0)).coerceAtMost(1.0)
        }
        val image = MatrixImage(size, size, Channel.Gray to matrix)

        val found = findStars(image, 0.2)
        val distinct = deduplicateStars(found, 10.0)

        assertTrue(found.size > 1, "the noisy plateau must produce several local maxima, found ${found.size}")
        assertEquals(1, distinct.size)
    }

    @Test
    fun `the brightest stars of a saturated reference are not mostly duplicates`() {
        val width = 3000
        val height = 3000
        val distinctStars = randomField(1, 25, width, height)
        // every saturated star is found 4 times
        val duplicated = distinctStars.flatMap { s -> (0 until 4).map { star(s.x + it * 0.3, s.y - it * 0.2, s.brightness) } }
        val faint = randomField(2, 80, width, height).map { star(it.x, it.y, it.brightness * 0.05) }
        val found = (duplicated + faint).sortedByDescending { it.brightness }

        val used = deduplicateStars(found, 10.0).take(100)

        assertEquals(25, used.count { it.brightness >= 0.1 }, "every saturated star must be used once")
    }

    // --- transformation -------------------------------------------------------------------------------------------

    @Test
    fun `a frame rotated by 180 degrees is aligned`() {
        val width = 3000
        val height = 3000
        val reference = randomField(3, 80, width, height)
        val other = moved(reference, width, height, 180.0, dx = 37.0, dy = -12.0).sortedByDescending { it.brightness }

        val transform = calculateTransformationMatrix(reference, other, width, height, positionTolerance = 2.0)

        assertNotNull(transform)
        assertTrue(fractionMatched(transform!!, other, reference, width, height) > 0.95)
    }

    @Test
    fun `a frame rotated by an arbitrary angle with a slight anisotropy is aligned`() {
        val width = 3000
        val height = 3000
        val reference = randomField(4, 80, width, height)
        val other = moved(reference, width, height, 37.0, scaleX = 0.999, scaleY = 1.002, dx = -20.0, dy = 45.0).sortedByDescending { it.brightness }

        val transform = calculateTransformationMatrix(reference, other, width, height, positionTolerance = 2.0)

        assertNotNull(transform)
        assertTrue(fractionMatched(transform!!, other, reference, width, height) > 0.95)
    }

    @Test
    fun `a transformation with an implausible scale is rejected`() {
        val width = 3000
        val height = 3000
        val reference = randomField(5, 80, width, height)
        val other = moved(reference, width, height, 5.0, scaleX = 1.08, scaleY = 1.08).sortedByDescending { it.brightness }

        assertNull(calculateTransformationMatrix(reference, other, width, height, positionTolerance = 2.0, minScale = 0.99, maxScale = 1.01))
    }

    @Test
    fun `a frame of another star field is not aligned`() {
        val width = 3000
        val height = 3000
        val reference = randomField(6, 80, width, height)
        val other = randomField(7, 80, width, height)

        val transform = calculateTransformationMatrix(reference, other, width, height, positionTolerance = 2.0, minScale = 0.99, maxScale = 1.01)

        if (transform != null) {
            assertTrue(alignmentMatchQuality(transform, reference, other, width, height, 2.0).fraction < 0.3)
        }
    }

    // --- match quality ----------------------------------------------------------------------------------------------

    @Test
    fun `the match quality of a correct alignment is one`() {
        val reference = randomField(8, 60, 2000, 2000)
        val other = moved(reference, 2000, 2000, 0.0, dx = 10.0, dy = 5.0)
        val transform = DoubleMatrix.matrixOf(3, 3, 1.0, 0.0, -10.0, 0.0, 1.0, -5.0, 0.0, 0.0, 1.0)

        val quality = alignmentMatchQuality(transform, reference, other, 2000, 2000, 2.0)

        assertEquals(60, quality.matched)
        assertEquals(1.0, quality.fraction, 1e-9)
    }

    @Test
    fun `the match quality of unrelated frames is low`() {
        val reference = randomField(9, 100, 2000, 2000)
        val other = randomField(10, 100, 2000, 2000)

        val quality = alignmentMatchQuality(DoubleMatrix.identity(3), reference, other, 2000, 2000, 2.0)

        assertTrue(quality.fraction < 0.1, "fraction ${quality.fraction}")
    }

    @Test
    fun `the match quality only counts stars that are inside the reference frame`() {
        val reference = randomField(11, 100, 2000, 2000)
        // the other frame sees 50 more stars, which are outside the reference frame after the transformation
        val outside = (0 until 50).map { star(2100.0 + 15.0 * it, 500.0 + 20.0 * it, 0.3) }
        val other = (reference + outside).sortedByDescending { it.brightness }

        val quality = alignmentMatchQuality(DoubleMatrix.identity(3), reference, other, 2000, 2000, 2.0)

        assertEquals(100, quality.candidates)
        assertEquals(100, quality.matched)
        assertEquals(1.0, quality.fraction, 1e-9)
    }

    @Test
    fun `a shallow reference with fewer stars does not lower the match quality`() {
        val sharp = randomField(12, 100, 2000, 2000)
        // the reference is out of focus and only shows its 40 brightest stars
        val reference = sharp.take(40)

        val quality = alignmentMatchQuality(DoubleMatrix.identity(3), reference, sharp, 2000, 2000, 2.0)

        assertEquals(40, quality.candidates)
        assertEquals(1.0, quality.fraction, 1e-9)
    }

    @Test
    fun `the match quality without candidate stars is zero`() {
        val quality = alignmentMatchQuality(DoubleMatrix.identity(3), emptyList(), emptyList(), 100, 100, 2.0)

        assertEquals(0.0, quality.fraction, 0.0)
        assertEquals(0, quality.candidates)
    }
}
