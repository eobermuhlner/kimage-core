package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.bayer
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.exp

class ImageAnalysisTest {

    private fun createRgbImageWithStars(width: Int, height: Int): MatrixImage {
        val starPositions = listOf(
            Triple(25, 25, 0.9),
            Triple(75, 25, 0.85),
            Triple(25, 75, 0.8),
            Triple(75, 75, 0.75),
            Triple(50, 50, 0.7),
        )

        fun makeMatrix(channelScale: Double): DoubleMatrix {
            return DoubleMatrix(height, width) { row, col ->
                var v = 0.05
                for ((sx, sy, brightness) in starPositions) {
                    val dx = col - sx
                    val dy = row - sy
                    v += brightness * channelScale * exp(-(dx * dx + dy * dy).toDouble() / (2.0 * 2.25))
                }
                v.coerceIn(0.0, 1.0)
            }
        }

        return MatrixImage(width, height,
            Channel.Red to makeMatrix(1.0),
            Channel.Green to makeMatrix(0.9),
            Channel.Blue to makeMatrix(0.8),
        )
    }

    @Test
    fun `analyzeImageQuality without debayer finds stars and returns valid scores`() {
        val image = createRgbImageWithStars(100, 100)

        val result = analyzeImageQuality(image, DebayerConfig(enabled = false))

        assertTrue(result.starCount >= 1, "Should detect at least one star, got ${result.starCount}")
        assertTrue(result.qualityScore in 0.0..1.0, "Quality score must be in [0,1], got ${result.qualityScore}")
        assertTrue(result.medianFwhm > 0.0, "Median FWHM must be positive, got ${result.medianFwhm}")
        assertTrue(result.medianValue > 0.0, "Median value must be positive")
    }

    @Test
    fun `analyzeImageQuality with debayer enabled finds stars`() {
        val rgbImage = createRgbImageWithStars(100, 100)
        val bayerImage = rgbImage.bayer(BayerPattern.RGGB)

        val result = analyzeImageQuality(
            bayerImage,
            DebayerConfig(enabled = true, cleanupBadPixels = false, bayerPattern = BayerPattern.RGGB),
        )

        assertTrue(result.starCount >= 1, "Should detect at least one star after debayer, got ${result.starCount}")
        assertTrue(result.qualityScore in 0.0..1.0, "Quality score must be in [0,1], got ${result.qualityScore}")
        assertTrue(result.medianFwhm > 0.0, "FWHM must be positive in full-pixel units, got ${result.medianFwhm}")
    }

    @Test
    fun `analyzeImageQuality with debayer reports FWHM in full-pixel units`() {
        val rgbImage = createRgbImageWithStars(100, 100)
        val bayerImage = rgbImage.bayer(BayerPattern.RGGB)

        val resultNoDebayer = analyzeImageQuality(rgbImage, DebayerConfig(enabled = false))
        val resultDebayer = analyzeImageQuality(
            bayerImage,
            DebayerConfig(enabled = true, cleanupBadPixels = false, bayerPattern = BayerPattern.RGGB),
        )

        if (resultNoDebayer.starCount > 0 && resultDebayer.starCount > 0) {
            // FWHM from debayered (SuperPixelHalf) image must be scaled back to full-pixel units.
            // If unscaled it would be ~half the no-debayer value; with correct scaling it should be >= 2.0.
            assertTrue(resultDebayer.medianFwhm >= 2.0,
                "Debayered FWHM should be in full-pixel units (>= 2.0), got ${resultDebayer.medianFwhm}")
        }
    }
}
