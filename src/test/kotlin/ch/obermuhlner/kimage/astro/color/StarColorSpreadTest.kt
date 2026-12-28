package ch.obermuhlner.kimage.astro.color

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.pow

/**
 * A dual-band filter passes two narrow lines: blue and green both see the same line, so blue/green is almost the same
 * for every star, while red/green still changes with the star.
 * Broadband stars change both ratios with their temperature.
 */
class StarColorSpreadTest {

    private fun field(stars: List<SyntheticStar>) = syntheticStarField(stars, width = 600, height = 500, sky = listOf(0.02, 0.02, 0.02))

    private fun stars(count: Int, redSpread: Double, blueSpread: Double): List<SyntheticStar> {
        val base = syntheticStars(count, width = 600, redToGreen = 1.0, blueToGreen = 0.5)
        return base.mapIndexed { i, star ->
            // deterministic spread on the logarithm, independent for both ratios
            val r = ((i * 37) % 101) / 50.0 - 1.0
            val b = ((i * 53) % 103) / 51.0 - 1.0
            SyntheticStar(star.x, star.y, star.peak, (1.0 + redSpread).pow(r), 0.5 * (1.0 + blueSpread).pow(b))
        }
    }

    @Test
    fun `the spread of the colour ratios is measured for each ratio`() {
        val spread = measureStarColorSpread(field(stars(150, redSpread = 0.6, blueSpread = 0.05)), StarColorSettings())

        assertTrue(spread.usedStars >= 30, "stars ${spread.usedStars}")
        assertTrue(spread.redToGreen > 4 * spread.blueToGreen, "red ${spread.redToGreen} blue ${spread.blueToGreen}")
    }

    @Test
    fun `stars with a constant blue to green ratio and varying red look dual band`() {
        val spread = measureStarColorSpread(field(stars(150, redSpread = 0.6, blueSpread = 0.02)), StarColorSettings())

        assertTrue(spread.looksDualBand(), "$spread")
    }

    @Test
    fun `stars that vary in both ratios look broadband`() {
        val spread = measureStarColorSpread(field(stars(150, redSpread = 0.4, blueSpread = 0.4)), StarColorSettings())

        assertFalse(spread.looksDualBand(), "$spread")
    }

    @Test
    fun `stars that scatter widely in both ratios look dual band`() {
        // single raw frames: a dual-band filter leaves little continuum light in red and blue, so both ratios are noisy
        val spread = measureStarColorSpread(field(stars(150, redSpread = 4.0, blueSpread = 4.0)), StarColorSettings())

        assertTrue(spread.looksDualBand(), "$spread")
    }

    @Test
    fun `stars that scatter moderately in both ratios look broadband`() {
        val spread = measureStarColorSpread(field(stars(150, redSpread = 0.7, blueSpread = 0.7)), StarColorSettings())

        assertFalse(spread.looksDualBand(), "$spread")
    }

    @Test
    fun `an image with all stars of the same colour does not look dual band`() {
        val spread = measureStarColorSpread(field(stars(150, redSpread = 0.0, blueSpread = 0.0)), StarColorSettings())

        assertFalse(spread.looksDualBand(), "$spread")
    }

    @Test
    fun `too few stars never look dual band`() {
        val spread = measureStarColorSpread(field(stars(12, redSpread = 0.6, blueSpread = 0.02)), StarColorSettings())

        assertFalse(spread.looksDualBand(), "$spread")
    }

    @Test
    fun `the colours of the stars are not clipped by the outlier rejection of the calibration`() {
        val widely = measureStarColorSpread(field(stars(150, redSpread = 2.0, blueSpread = 0.02)), StarColorSettings())

        assertTrue(widely.redToGreen > 0.8, "red ${widely.redToGreen}")
        assertEquals(0.0, widely.blueToGreen, 0.15)
    }
}
