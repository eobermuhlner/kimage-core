package ch.obermuhlner.kimage.astro.quality

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FrameWeightsTest {

    private fun quality(fwhm: Double = 2.0, roundness: Double = 1.0, noise: Double = 0.01, measured: Int = 20) =
        FrameQuality(
            starCount = measured,
            measuredStarCount = measured,
            fwhm = fwhm,
            roundness = roundness,
            background = 0.1,
            noise = noise,
            snr = 10.0,
        )

    private fun assertWeights(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size)
        expected.indices.forEach { assertEquals(expected[it], actual[it], 1e-9, "weight $it of $actual") }
    }

    @Test
    fun `noise weights are the inverse variance with a mean of one`() {
        assertWeights(listOf(1.6, 0.4), frameWeights(listOf(quality(noise = 0.01), quality(noise = 0.02)), FrameWeighting.Noise))
    }

    @Test
    fun `fwhm weights prefer sharp stars`() {
        assertWeights(listOf(1.6, 0.4), frameWeights(listOf(quality(fwhm = 2.0), quality(fwhm = 4.0)), FrameWeighting.Fwhm))
    }

    @Test
    fun `quality weights combine sharpness, roundness and noise`() {
        val weights = frameWeights(listOf(quality(), quality(fwhm = 4.0), quality(roundness = 0.5), quality(noise = 0.02)), FrameWeighting.Quality)
        // relative weights 1, 1/4, 1/4, 1/4
        assertWeights(listOf(16.0 / 7, 4.0 / 7, 4.0 / 7, 4.0 / 7), weights)
    }

    @Test
    fun `frame without measurable stars gets the lowest weight`() {
        val weights = frameWeights(listOf(quality(fwhm = 2.0), quality(fwhm = 4.0), quality(fwhm = Double.NaN, measured = 0)), FrameWeighting.Fwhm)
        assertWeights(listOf(2.0, 0.5, 0.5), weights)
    }

    @Test
    fun `equal weights if nothing can be measured or weighting is disabled`() {
        assertWeights(listOf(1.0, 1.0), frameWeights(listOf(quality(measured = 0), quality(measured = 0)), FrameWeighting.Fwhm))
        assertWeights(listOf(1.0, 1.0), frameWeights(listOf(quality(noise = 0.01), quality(noise = 0.02)), FrameWeighting.None))
    }
}
