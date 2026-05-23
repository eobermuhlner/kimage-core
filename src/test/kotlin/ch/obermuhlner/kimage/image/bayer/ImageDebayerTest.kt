package ch.obermuhlner.kimage.image.bayer

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.DebayerInterpolation
import ch.obermuhlner.kimage.core.image.bayer.bayer
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.values.asXY
import ch.obermuhlner.kimage.core.matrix.values.values
import ch.obermuhlner.kimage.image.AbstractImageProcessingTest
import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImageDebayerTest : AbstractImageProcessingTest() {
    @Test
    fun `should debayer image with bayer pattern and interpolation`() {
        val image = readTestImage()
        assertReferenceImage("default", image.bayer().debayer())

        for (bayerPattern in BayerPattern.entries) {
            val bayerImage = image.bayer(bayerPattern)
            for (interpolation in DebayerInterpolation.entries) {
                val debayerImage = bayerImage.debayer(bayerPattern, interpolation)
                assertReferenceImage("${bayerPattern.name}_${interpolation.name}", debayerImage)
            }
        }
    }

    @Test
    fun `should debayer image with rgb factors`() {
        val bayerImage = readTestImage().bayer()

        assertReferenceImage("r0", bayerImage.debayer(red = 0.0))
        assertReferenceImage("g0", bayerImage.debayer(green = 0.0))
        assertReferenceImage("b0", bayerImage.debayer(blue = 0.0))
        assertReferenceImage("rgb0.5", bayerImage.debayer(red = 0.5, green = 0.5, blue = 0.5))
        assertReferenceImage("r2", bayerImage.debayer(red = 2.0))
        assertReferenceImage("g2", bayerImage.debayer(green = 2.0))
        assertReferenceImage("b2", bayerImage.debayer(blue = 2.0))
    }

    @Test
    fun `should debayer with AMaZE interpolation`() {
        val image = readTestImage()
        for (bayerPattern in BayerPattern.entries) {
            val debayered = image.bayer(bayerPattern).debayer(bayerPattern, DebayerInterpolation.AMaZE)
            assertReferenceImage("amaze_${bayerPattern.name}", debayered)
        }
    }

    @Test
    fun `should VNG debayer produce non-trivial output`() {
        val image = readTestImage()
        val bayerImage = image.bayer(BayerPattern.RGGB)
        val vngImage = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.VNG)

        val greenValues = vngImage[Channel.Green].values().toList()
        assertTrue(greenValues.any { it > 0.01 }, "VNG should produce non-zero output")
        assertReferenceImage("vng_rggb", vngImage)
    }

    @Test
    fun `should PPG debayer produce non-trivial output`() {
        val image = readTestImage()
        val bayerImage = image.bayer(BayerPattern.RGGB)
        val ppgImage = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.PPG)

        val greenValues = ppgImage[Channel.Green].values().toList()
        assertTrue(greenValues.any { it > 0.01 }, "PPG should produce non-zero output")
        assertReferenceImage("ppg_rggb", ppgImage)
    }

    @Test
    fun `should RCD debayer respect gain multipliers`() {
        val image = readTestImage()
        val bayerImage = image.bayer(BayerPattern.RGGB)

        val rcd1 = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.RCD, red = 1.0)
        val rcd2red = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.RCD, red = 2.0)
        val rcd2blue = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.RCD, blue = 2.0)

        val redMean1 = rcd1[Channel.Red].values().average()
        val redMean2 = rcd2red[Channel.Red].values().average()
        assertTrue(redMean2 > redMean1, "RCD red=2.0 red-mean $redMean2 should be > red=1.0 red-mean $redMean1")

        val blueMean1 = rcd1[Channel.Blue].values().average()
        val blueMean2 = rcd2blue[Channel.Blue].values().average()
        assertTrue(blueMean2 > blueMean1, "RCD blue=2.0 blue-mean $blueMean2 should be > blue=1.0 blue-mean $blueMean1")
    }

    @Test
    fun `should RCD debayer be stable with near-zero green signal`() {
        val width = 20
        val height = 20
        val grayMatrix = DoubleMatrix(height, width)
        for (y in 0 until height) {
            for (x in 0 until width) {
                grayMatrix[y, x] = when {
                    x % 2 == 0 && y % 2 == 0 -> 0.2 + 0.6 * x / (width - 1).toDouble()
                    x % 2 == 1 && y % 2 == 1 -> 0.2 + 0.6 * x / (width - 1).toDouble()
                    else -> 0.0
                }
            }
        }
        val narrowbandMosaic = MatrixImage(width, height, Channel.Gray to grayMatrix)

        val debayered = narrowbandMosaic.debayer(BayerPattern.RGGB, DebayerInterpolation.RCD)

        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            val vals = debayered[channel].values().toList()
            assertFalse(vals.any { it.isNaN() }, "Channel $channel must not contain NaN")
            assertFalse(vals.any { it.isInfinite() }, "Channel $channel must not contain Infinity")
            assertTrue(vals.all { it in 0.0..1.0 }, "Channel $channel must be in [0.0, 1.0]")
        }

        val redMean = debayered[Channel.Red].values().average()
        val blueMean = debayered[Channel.Blue].values().average()
        assertTrue(redMean > 0.1, "RCD Red channel mean $redMean should be > 0.1 with near-zero Green signal")
        assertTrue(blueMean > 0.1, "RCD Blue channel mean $blueMean should be > 0.1 with near-zero Green signal")

        assertReferenceImage("rcd_narrowband_stability", debayered)
    }

    @Test
    fun `should RCD debayer not produce colored halos between two bright stars`() {
        // Two bright R sites at (4,2) and (8,2) flank a dim R site at (6,2) in RGGB.
        // The Laplacian term: gh = (G_avg) + (2*R_dim - R_bright1 - R_bright2)/4
        // = 0.05 + (0.1 - 1.8)/4 = -0.375  →  clamped to 0.
        // Without the fix, gPlane=0 at R(6,2), rRatio explodes to ~5000,
        // and G(7,2) gets red=clamp(5000*0.05, 0, 1) = 1.0 — a bright colored halo.
        val width = 20
        val height = 10
        val grayMatrix = DoubleMatrix(height, width)
        val background = 0.05
        for (y in 0 until height) {
            for (x in 0 until width) {
                grayMatrix[y, x] = background
            }
        }
        grayMatrix[2, 4] = 0.9  // bright star R site
        grayMatrix[2, 8] = 0.9  // bright star R site (4 pixels away = pL2/pR2 of R(6,2))

        val bayerImage = MatrixImage(width, height, Channel.Gray to grayMatrix)
        val debayered = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.RCD)

        // G(7,2) is the G pixel between the two stars; it must not be a bright red halo
        val redAtHalo = debayered[Channel.Red].asXY()[7, 2]
        assertTrue(redAtHalo < 0.5, "RCD halo: red at G(7,2) is $redAtHalo, expected < 0.5")
    }

    @Test
    fun `should VNG debayer uniform gray to same value in all channels`() {
        // For a uniform-value mosaic every gradient is 0, so every direction estimate equals
        // the center value. All channels must reproduce that value exactly.
        val value = 0.5
        val width = 8
        val height = 8
        val grayMatrix = DoubleMatrix(height, width)
        for (y in 0 until height) {
            for (x in 0 until width) {
                grayMatrix[y, x] = value
            }
        }
        val bayerImage = MatrixImage(width, height, Channel.Gray to grayMatrix)

        for (pattern in BayerPattern.entries) {
            val result = bayerImage.debayer(pattern, DebayerInterpolation.VNG)
            for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
                val matrixXY = result[channel].asXY()
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        assertEquals(value, matrixXY[x, y], 1e-6,
                            "VNG $pattern: $channel at ($x,$y)")
                    }
                }
            }
        }
    }

    @Test
    fun `should VNG debayer produce valid range and no NaN for all Bayer patterns`() {
        val image = readTestImage()
        for (pattern in BayerPattern.entries) {
            val result = image.bayer(pattern).debayer(pattern, DebayerInterpolation.VNG)
            for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
                val vals = result[channel].values().toList()
                assertFalse(vals.any { it.isNaN() }, "VNG $pattern $channel must not contain NaN")
                assertFalse(vals.any { it.isInfinite() }, "VNG $pattern $channel must not contain Inf")
                assertTrue(vals.all { it in 0.0..1.0 }, "VNG $pattern $channel must be in [0,1]")
            }
        }
    }

    @Test
    fun `should VNG debayer gradient image match reference for all Bayer patterns`() {
        val image = createGradientTestImage(16, 16)
        for (pattern in BayerPattern.entries) {
            val result = image.bayer(pattern).debayer(pattern, DebayerInterpolation.VNG)
            assertReferenceImage("vng_gradient_${pattern.name}", result)
        }
    }

    @Test
    fun `should GLI debayer edge pixels without artifacts`() {
        val grayMatrix = DoubleMatrix(6, 6)
        for (y in 0 until 6) {
            for (x in 0 until 6) {
                grayMatrix[y, x] = (x + y * 6 + 1).toDouble() / 36.0
            }
        }
        val bayerImage = MatrixImage(6, 6, Channel.Gray to grayMatrix)

        val debayered = bayerImage.debayer(BayerPattern.RGGB, DebayerInterpolation.GLI)

        val allRedPixels = debayered[Channel.Red].values().toList()
        val allGreenPixels = debayered[Channel.Green].values().toList()
        val allBluePixels = debayered[Channel.Blue].values().toList()

        val minRed = allRedPixels.minOrNull() ?: 0.0
        val minGreen = allGreenPixels.minOrNull() ?: 0.0
        val minBlue = allBluePixels.minOrNull() ?: 0.0

        assertAll(
            { assertTrue(minRed > 0.0, "Red channel has edge artifacts near 0") },
            { assertTrue(minGreen > 0.0, "Green channel has edge artifacts near 0") },
            { assertTrue(minBlue > 0.0, "Blue channel has edge artifacts near 0") }
        )
    }

}