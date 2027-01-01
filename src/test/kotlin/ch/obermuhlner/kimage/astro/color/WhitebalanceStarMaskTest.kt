package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Star based white balance with a coverage mask: the empty area must not change the sky level or the gains. */
class WhitebalanceStarMaskTest {

    private val coveredWidth = 192
    private val fullWidth = 320
    private val height = 260
    private val stars = syntheticStars(40, 320, redToGreen = 1.04, blueToGreen = 0.51)
    private val settings = StarColorSettings(minStars = 5)

    private fun alone(): Image = syntheticStarField(stars, width = coveredWidth, height = height)

    private fun withEmptyArea(): Image {
        val field = syntheticStarField(stars, width = fullWidth, height = height)
        return MatrixImage(fullWidth, height, field.channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { y, x -> if (x < coveredWidth) field[x, y, channel].toFloat() else 0f }
        }
    }

    private fun mask(): Matrix = FloatMatrix(height, fullWidth) { _, x -> if (x < coveredWidth) 1f else 0f }

    private fun assertSameOnCovered(expected: Image, actual: Image) {
        for (channel in expected.channels) for (y in 0 until height) for (x in 0 until coveredWidth) {
            assertEquals(expected[x, y, channel], actual[x, y, channel], 0.002, "$channel at $x, $y")
        }
    }

    @Test
    fun `star colors of a masked image give the result of the sky alone`() {
        val expected = alone().calibrateStarColors(settings)
        val actual = withEmptyArea().calibrateStarColors(settings, mask())
        assertSameOnCovered(expected, actual)
    }

    @Test
    fun `gains above the sky of a masked image use the sky level of the covered area`() {
        val gains = ColorGains(1.0, 1.04, 2.0)
        val expected = alone().applyGainsAboveSky(gains)
        val actual = withEmptyArea().applyGainsAboveSky(gains, mask = mask())
        assertSameOnCovered(expected, actual)
    }
}
