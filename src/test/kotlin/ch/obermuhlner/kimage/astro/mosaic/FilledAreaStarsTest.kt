package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.findStars
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.mask.fillUncovered
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** ExtractStars and RemoveStars look for stars in the filled image: the filled area must not contain any. */
class FilledAreaStarsTest {

    @Test
    fun `no stars are found in the filled area`() {
        val field = syntheticStarField(syntheticStars(60, 320, 0.8, 0.7, maxPeak = 0.4), 320, 260, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false)
        fun inHole(x: Double, y: Double, margin: Double) = x > 100 - margin && x < 220 + margin && y > 60 - margin && y < 200 + margin
        val mask = FloatMatrix(260, 320) { row, col -> if (inHole(col.toDouble(), row.toDouble(), 0.0)) 0f else 1f }
        val holed = MatrixImage(320, 260, field.channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> if (mask[row, col] > 0.5) field[channel][row, col].toFloat() else 0f }
        }

        val before = findStars(field, 0.2)
        assertTrue(before.count { inHole(it.x, it.y, 0.0) } >= 3, "the hole contains stars in the source: ${before.count { inHole(it.x, it.y, 0.0) }}")

        val filled = fillUncovered(holed, mask)
        val after = findStars(filled, 0.2)
        assertTrue(after.isNotEmpty(), "the covered stars are still found")
        val inside = after.filter { inHole(it.x, it.y, -4.0) }
        assertTrue(inside.isEmpty(), "stars in the filled area: $inside")
    }
}
