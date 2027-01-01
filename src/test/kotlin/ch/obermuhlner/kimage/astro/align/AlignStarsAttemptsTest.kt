package ch.obermuhlner.kimage.astro.align

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The 100 brightest stars of real frames of M16: a dense star field, in which the frames of different nights have few of the
 * brightest stars in common, so that 1000 random star patterns can miss all patterns that exist in both frames.
 */
class AlignStarsAttemptsTest {

    private val size = 3008
    private val reference = stars("m16-reference-503mm")

    private fun stars(name: String): List<Star> =
        checkNotNull(javaClass.getResourceAsStream("/align-stars/$name.csv")) { "$name not found" }.bufferedReader().readLines().drop(1)
            .map { line -> line.split(",").map { it.toDouble() } }
            .map { (x, y, brightness) -> Star(x, y, brightness, 3.0, 3.0) }

    private fun align(stars: List<Star>, maxAttempts: Int) = calculateTransformationMatrix(
        reference, stars, size, size, positionTolerance = 2.0, minScale = 0.55, maxScale = 1.45, maxAttempts = maxAttempts,
    )

    @Test
    fun `more attempts align the frames that a single attempt misses`() {
        for ((name, scale) in listOf("m16-frame-535mm" to 0.939, "m16-frame-368mm-a" to 1.367, "m16-frame-368mm-b" to 1.366, "m16-frame-368mm-c" to 1.367)) {
            val stars = stars(name)
            assertNull(align(stars, maxAttempts = 1), "$name is not a test for several attempts")
            val transformation = align(stars, maxAttempts = 20)
            assertNotNull(transformation, name)
            assertEquals(scale, decomposeTransformationMatrix(transformation!!).scaleX, 0.002, name)
            assertTrue(alignmentMatchQuality(transformation, reference, stars, size, size, 2.0).fraction > 0.8, name)
        }
    }

    @Test
    fun `a frame of another field is not aligned`() {
        val mirrored = stars("m16-frame-535mm").map { it.copy(x = size - it.x) }
        val transformation = align(mirrored, maxAttempts = 20)
        if (transformation != null) {
            val quality = alignmentMatchQuality(transformation, reference, mirrored, size, size, 2.0)
            assertTrue(quality.fraction < 0.3, "wrong match with fraction ${quality.fraction}")
        }
    }
}
