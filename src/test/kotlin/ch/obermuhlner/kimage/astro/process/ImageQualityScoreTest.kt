package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImageQualityScoreTest {

    @Test
    fun `better focus scores higher than worse focus with same star count`() {
        val sharpFocus = calculateQualityScore(fwhm = 1.5, starCount = 100, laplacianStddev = 0.02, medianValue = 0.08)
        val blurryFocus = calculateQualityScore(fwhm = 6.0, starCount = 100, laplacianStddev = 0.02, medianValue = 0.08)
        assertTrue(sharpFocus > blurryFocus, "Sharp focus ($sharpFocus) should outscore blurry focus ($blurryFocus)")
    }

    @Test
    fun `more stars scores higher than fewer stars with same focus`() {
        val manyStar = calculateQualityScore(fwhm = 2.5, starCount = 400, laplacianStddev = 0.02, medianValue = 0.08)
        val fewStars = calculateQualityScore(fwhm = 2.5, starCount = 20, laplacianStddev = 0.02, medianValue = 0.08)
        assertTrue(manyStar > fewStars, "More stars ($manyStar) should outscore fewer stars ($fewStars)")
    }

    @Test
    fun `good focus beats bad focus even when bad focus has 10x more stars`() {
        val goodFocus = calculateQualityScore(fwhm = 2.0, starCount = 100, laplacianStddev = 0.02, medianValue = 0.08)
        val badFocus = calculateQualityScore(fwhm = 6.0, starCount = 1000, laplacianStddev = 0.02, medianValue = 0.08)
        assertTrue(goodFocus > badFocus, "Good focus ($goodFocus) should outscore bad focus with 10x stars ($badFocus)")
    }

    @Test
    fun `score is bounded between 0 and 1`() {
        val extremeGood = calculateQualityScore(fwhm = 0.5, starCount = 10000, laplacianStddev = 1.0, medianValue = 0.5)
        val extremeBad = calculateQualityScore(fwhm = 100.0, starCount = 0, laplacianStddev = 0.0, medianValue = 0.0)
        assertTrue(extremeGood <= 1.0, "Max score ($extremeGood) should be <= 1.0")
        assertTrue(extremeBad >= 0.0, "Min score ($extremeBad) should be >= 0.0")
    }
}
