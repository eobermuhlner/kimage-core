package ch.obermuhlner.kimage.astro.quality

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.bayer
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class FrameQualityTest {

    private val gaussianFwhm = 2.0 * sqrt(2.0 * kotlin.math.ln(2.0))

    private data class StarSpec(val x: Double, val y: Double, val amplitude: Double)

    private fun starPositions(width: Int, height: Int, count: Int, seed: Int, minAmplitude: Double = 0.05, maxAmplitude: Double = 0.6): List<StarSpec> {
        val random = Random(seed)
        val stars = mutableListOf<StarSpec>()
        var attempts = 0
        while (stars.size < count && attempts < 100000) {
            attempts++
            val x = random.nextDouble(15.0, width - 15.0)
            val y = random.nextDouble(15.0, height - 15.0)
            if (stars.any { (it.x - x) * (it.x - x) + (it.y - y) * (it.y - y) < 25.0 * 25.0 }) continue
            stars += StarSpec(x, y, random.nextDouble(minAmplitude, maxAmplitude))
        }
        return stars
    }

    /** Linear frame with elliptical Gaussian stars on a background gradient with Gaussian noise. */
    private fun syntheticFrame(
        width: Int = 400,
        height: Int = 300,
        sigmaX: Double = 1.5,
        sigmaY: Double = sigmaX,
        angleDegrees: Double = 0.0,
        stars: List<StarSpec> = starPositions(width, height, 60, seed = 1),
        background: Double = 0.1,
        gradient: Double = 0.05,
        noise: Double = 0.005,
        hotPixels: Int = 0,
        seed: Int = 2,
    ): Matrix {
        val random = Random(seed)
        val angle = Math.toRadians(angleDegrees)
        val cosA = cos(angle)
        val sinA = sin(angle)
        val matrix = FloatMatrix(height, width) { row, col ->
            var v = background + gradient * col / width + noise * random.nextGaussian()
            for (star in stars) {
                val dx = col - star.x
                val dy = row - star.y
                if (dx * dx + dy * dy > 400.0) continue
                val u = dx * cosA + dy * sinA
                val w = -dx * sinA + dy * cosA
                v += star.amplitude * exp(-0.5 * (u * u / (sigmaX * sigmaX) + w * w / (sigmaY * sigmaY)))
            }
            v.coerceIn(0.0, 1.0).toFloat()
        }
        repeat(hotPixels) {
            matrix[random.nextInt(height), random.nextInt(width)] = 1.0
        }
        return matrix
    }

    private fun Random.nextGaussian(): Double {
        var u: Double
        var v: Double
        var s: Double
        do {
            u = 2.0 * nextDouble() - 1.0
            v = 2.0 * nextDouble() - 1.0
            s = u * u + v * v
        } while (s >= 1.0 || s == 0.0)
        return u * sqrt(-2.0 * kotlin.math.ln(s) / s)
    }

    @Test
    fun `measures FWHM of round stars with sub-pixel precision`() {
        for (sigma in listOf(1.2, 1.5, 2.5)) {
            val quality = analyzeFrameQuality(syntheticFrame(sigmaX = sigma))
            assertEquals(gaussianFwhm * sigma, quality.fwhm, gaussianFwhm * sigma * 0.03, "FWHM for sigma $sigma")
            assertEquals(1.0, quality.roundness, 0.05, "roundness for sigma $sigma")
        }
    }

    @Test
    fun `distinguishes small differences in FWHM`() {
        val sharp = analyzeFrameQuality(syntheticFrame(sigmaX = 1.5))
        val softer = analyzeFrameQuality(syntheticFrame(sigmaX = 1.6))
        assertEquals(gaussianFwhm * 0.1, softer.fwhm - sharp.fwhm, 0.08)
    }

    @Test
    fun `measures roundness of elongated stars`() {
        val quality = analyzeFrameQuality(syntheticFrame(sigmaX = 2.0, sigmaY = 1.2, angleDegrees = 30.0))
        assertEquals(1.2 / 2.0, quality.roundness, 0.05)
        assertEquals(gaussianFwhm * sqrt(2.0 * 1.2), quality.fwhm, gaussianFwhm * sqrt(2.0 * 1.2) * 0.03)
    }

    @Test
    fun `estimates background and noise`() {
        val quality = analyzeFrameQuality(syntheticFrame(background = 0.1, gradient = 0.05, noise = 0.005))
        assertEquals(0.125, quality.background, 0.005)
        assertEquals(0.005, quality.noise, 0.0005)
    }

    @Test
    fun `counts stars but not noise or hot pixels`() {
        val stars = starPositions(400, 300, 60, seed = 1)
        val quality = analyzeFrameQuality(syntheticFrame(stars = stars, hotPixels = 300))
        assertTrue(quality.starCount in (stars.size - 3)..stars.size, "star count ${quality.starCount} for ${stars.size} stars")
        assertEquals(gaussianFwhm * 1.5, quality.fwhm, gaussianFwhm * 1.5 * 0.03)

        val empty = analyzeFrameQuality(syntheticFrame(stars = emptyList(), hotPixels = 300))
        assertTrue(empty.starCount <= 2, "star count ${empty.starCount} for noise only")
    }

    @Test
    fun `saturated stars do not distort the FWHM`() {
        val faint = starPositions(400, 300, 40, seed = 1)
        val saturated = starPositions(400, 300, 60, seed = 1).drop(40).map { it.copy(amplitude = 3.0) }
        val quality = analyzeFrameQuality(syntheticFrame(stars = faint + saturated))
        assertEquals(gaussianFwhm * 1.5, quality.fwhm, gaussianFwhm * 1.5 * 0.03)
    }

    @Test
    fun `works on very small frames`() {
        val quality = analyzeFrameQuality(syntheticFrame(width = 50, height = 50, stars = starPositions(50, 50, 3, seed = 3, minAmplitude = 0.3)))
        assertTrue(quality.starCount in 1..3, "star count ${quality.starCount} $quality")
        assertTrue(quality.fwhm.isFinite(), "$quality")
    }

    @Test
    fun `color filter array frame reports FWHM and roundness in full resolution pixels`() {
        val width = 600
        val height = 400
        val sigma = 2.0
        for (pattern in BayerPattern.entries) {
            val stars = starPositions(width, height, 60, seed = 1)
            val luminance = syntheticFrame(width, height, sigmaX = sigma, stars = stars)
            val rgb = MatrixImage(width, height, Channel.Red to luminance, Channel.Green to luminance, Channel.Blue to luminance)
            val mosaic = rgb.bayer(pattern)

            val quality = analyzeFrameQuality(mosaic, pattern)

            assertEquals(gaussianFwhm * sigma, quality.fwhm, gaussianFwhm * sigma * 0.04, "FWHM for $pattern")
            assertEquals(1.0, quality.roundness, 0.05, "roundness for $pattern")
        }
    }

    @Test
    fun `undersampled color filter array frame keeps stars round`() {
        val width = 600
        val height = 400
        for (sigma in listOf(1.0, 1.2, 1.5)) {
            val stars = starPositions(width, height, 60, seed = 1)
            val luminance = syntheticFrame(width, height, sigmaX = sigma, stars = stars)
            val rgb = MatrixImage(width, height, Channel.Red to luminance, Channel.Green to luminance, Channel.Blue to luminance)

            val quality = analyzeFrameQuality(rgb.bayer(BayerPattern.RGGB), BayerPattern.RGGB)

            assertTrue(quality.measuredStarCount >= 30, "measured ${quality.measuredStarCount} stars for sigma $sigma")
            assertEquals(gaussianFwhm * sigma, quality.fwhm, gaussianFwhm * sigma * 0.1, "FWHM for sigma $sigma")
            assertTrue(quality.roundness > 0.85, "roundness ${quality.roundness} for sigma $sigma")
        }
    }

    @Test
    fun `RGB frame is analyzed on the green channel`() {
        val luminance = syntheticFrame(sigmaX = 1.5)
        val dark = FloatMatrix(300, 400)
        val rgb = MatrixImage(400, 300, Channel.Red to dark, Channel.Green to luminance, Channel.Blue to dark)

        val quality = analyzeFrameQuality(rgb)

        assertEquals(gaussianFwhm * 1.5, quality.fwhm, gaussianFwhm * 1.5 * 0.03)
    }

    @Test
    fun `background is measured without analyzing the stars`() {
        val rgb = MatrixImage(
            400, 300,
            Channel.Red to syntheticFrame(background = 0.3),
            Channel.Green to syntheticFrame(background = 0.1, gradient = 0.0),
            Channel.Blue to syntheticFrame(background = 0.2),
        )
        assertEquals(0.1, measureBackground(rgb), 0.001)
        assertEquals(analyzeFrameQuality(rgb).background, measureBackground(rgb))
        for (pattern in BayerPattern.entries) {
            val mosaic = rgb.bayer(pattern)
            assertEquals(0.1, measureBackground(mosaic, pattern), 0.001, "$pattern")
            assertEquals(analyzeFrameQuality(mosaic, pattern).background, measureBackground(mosaic, pattern), "$pattern")
        }
    }

    @Test
    fun `score prefers sharper and rounder stars`() {
        val sharp = analyzeFrameQuality(syntheticFrame(sigmaX = 1.5))
        val soft = analyzeFrameQuality(syntheticFrame(sigmaX = 2.0))
        val elongated = analyzeFrameQuality(syntheticFrame(sigmaX = 1.8, sigmaY = 1.25))
        assertTrue(sharp.score > soft.score, "sharp ${sharp.score} > soft ${soft.score}")
        assertTrue(sharp.score > elongated.score, "sharp ${sharp.score} > elongated ${elongated.score}")
    }

    private fun quality(fwhm: Double, roundness: Double = 1.0, starCount: Int = 100, snr: Double = 50.0) =
        FrameQuality(starCount = starCount, measuredStarCount = minOf(starCount, 50), fwhm = fwhm, roundness = roundness, background = 0.1, noise = 0.01, snr = snr)

    @Test
    fun `best frame has the best score`() {
        assertEquals(2, selectBestFrame(listOf(quality(3.0), quality(2.8), quality(2.5), quality(2.9))))
        assertEquals(0, selectBestFrame(listOf(quality(2.6, roundness = 0.95), quality(2.5, roundness = 0.7))))
    }

    @Test
    fun `best frame must have at least half of the stars of the frame with most stars`() {
        // a sharp frame with few stars is usually affected by clouds or haze
        assertEquals(1, selectBestFrame(listOf(quality(2.0, starCount = 40), quality(2.5, starCount = 100), quality(2.6, starCount = 90))))
    }

    @Test
    fun `frames without measured stars are never selected unless there is no other frame`() {
        val noStars = FrameQuality(starCount = 0, measuredStarCount = 0, fwhm = Double.NaN, roundness = Double.NaN, background = 0.1, noise = 0.01, snr = Double.NaN)
        assertEquals(1, selectBestFrame(listOf(noStars, quality(3.0))))
        assertEquals(0, selectBestFrame(listOf(noStars, noStars)))
    }

    private val criteria = RejectionCriteria(maxFwhmRatio = 1.3, minRoundnessRatio = 0.8, minStarCountRatio = 0.5)

    @Test
    fun `frames close to the median are accepted`() {
        val reasons = rejectFrames(listOf(quality(3.0), quality(3.3), quality(3.6), quality(3.2), quality(3.4)), criteria)
        assertEquals(listOf<String?>(null, null, null, null, null), reasons)
    }

    @Test
    fun `soft frames are rejected`() {
        // median FWHM 3.0, limit 3.9
        val reasons = rejectFrames(listOf(quality(3.0), quality(2.9), quality(4.0), quality(3.1), quality(3.0)), criteria)
        assertEquals(listOf(false, false, true, false, false), reasons.map { it != null })
        assertTrue(reasons[2]!!.contains("FWHM"), reasons[2])
    }

    @Test
    fun `trailed frames are rejected`() {
        // median roundness 0.9, limit 0.72
        val reasons = rejectFrames(listOf(quality(3.0, roundness = 0.9), quality(3.0, roundness = 0.7), quality(3.0, roundness = 0.92), quality(3.0, roundness = 0.88)), criteria)
        assertEquals(listOf(false, true, false, false), reasons.map { it != null })
        assertTrue(reasons[1]!!.contains("roundness"), reasons[1])
    }

    @Test
    fun `frames with few stars are rejected`() {
        // median star count 200, limit 100
        val reasons = rejectFrames(listOf(quality(3.0, starCount = 200), quality(3.0, starCount = 210), quality(3.0, starCount = 90), quality(3.0, starCount = 190)), criteria)
        assertEquals(listOf(false, false, true, false), reasons.map { it != null })
        assertTrue(reasons[2]!!.contains("stars"), reasons[2])
    }

    @Test
    fun `frames with little signal are rejected even if they are sharp and have enough stars`() {
        // clouds dim the stars: median SNR 40, limit 20
        val reasons = rejectFrames(listOf(quality(3.0, snr = 40.0), quality(2.8, snr = 6.0), quality(3.0, snr = 45.0), quality(3.0, snr = 21.0), quality(3.0, snr = 42.0)))
        assertEquals(listOf(false, true, false, false, false), reasons.map { it != null })
        assertTrue(reasons[1]!!.contains("SNR"), reasons[1])
    }

    @Test
    fun `slightly soft frames with good signal are accepted by default`() {
        // median FWHM 3.0, default limit 5.4
        val reasons = rejectFrames(listOf(quality(3.0), quality(2.9), quality(5.3), quality(3.1), quality(3.0), quality(5.6)))
        assertEquals(listOf(false, false, false, false, false, true), reasons.map { it != null })
    }

    @Test
    fun `the SNR limit can be disabled`() {
        val qualities = listOf(quality(3.0, snr = 40.0), quality(3.0, snr = 6.0), quality(3.0, snr = 45.0))
        assertEquals(listOf<String?>(null, null, null), rejectFrames(qualities, RejectionCriteria(minSnrRatio = 0.0)))
    }

    private val darkNight = List(5) { quality(3.0, starCount = 1000 + it, snr = 50.0 + it) }
    private val moonlitNight = List(5) { quality(3.0, starCount = 400 + it, snr = 20.0 + it) }

    /** The reasons for the frames of the sessions "dark" and "moon" (in this order). */
    private fun rejectSessions(dark: List<FrameQuality>, moon: List<FrameQuality>): Pair<List<String?>, List<String?>> {
        val reasons = rejectFrames(dark + moon, sessions = dark.map { "dark" } + moon.map { "moon" })
        assertEquals(dark.size + moon.size, reasons.size)
        return Pair(reasons.take(dark.size), reasons.drop(dark.size))
    }

    @Test
    fun `a moonlit session is not rejected because another session was darker`() {
        val dark = darkNight + quality(3.0, starCount = 1000, snr = 50.0)
        // compared with the median of all frames the whole session would be rejected
        assertTrue(rejectFrames(dark + moonlitNight).drop(dark.size).all { it != null })

        assertEquals(Pair(List<String?>(6) { null }, List<String?>(5) { null }), rejectSessions(dark, moonlitNight))
    }

    @Test
    fun `a cloudy frame is compared with its own session`() {
        // the cloudy frame of the dark session has as many stars as the frames of the moonlit session
        val (dark, moon) = rejectSessions(darkNight + quality(3.0, starCount = 400), moonlitNight + quality(3.0, starCount = 160, snr = 20.0))
        for ((session, reasons) in listOf("dark" to dark, "moon" to moon)) {
            assertEquals(listOf(5), reasons.indices.filter { reasons[it] != null }, session)
            assertTrue(reasons[5]!!.contains("stars") && reasons[5]!!.contains("of session $session"), reasons[5])
        }

        val (_, dimmed) = rejectSessions(darkNight, moonlitNight + quality(3.0, starCount = 400, snr = 8.0))
        assertEquals(listOf(5), dimmed.indices.filter { dimmed[it] != null })
        assertTrue(dimmed[5]!!.contains("SNR") && dimmed[5]!!.contains("of session moon"), dimmed[5])
    }

    @Test
    fun `trailed and soft frames are compared with all sessions`() {
        fun trailed(normal: FrameQuality) = normal.copy(roundness = 0.6)
        fun soft(normal: FrameQuality) = normal.copy(fwhm = 6.0)
        // all frames of the moonlit session are trailed or soft, so they are close to the median of their session
        val worseMoon = listOf(trailed(moonlitNight[0]), trailed(moonlitNight[1]), trailed(moonlitNight[2]), soft(moonlitNight[3]))
        val (dark, moon) = rejectSessions(darkNight + trailed(darkNight[0]) + soft(darkNight[0]), worseMoon)

        assertEquals(listOf(5, 6), dark.indices.filter { dark[it] != null })
        for (reason in listOf(dark[5], moon[0], moon[1], moon[2])) {
            assertTrue(reason!!.contains("roundness") && reason.contains("of all frames"), reason)
        }
        for (reason in listOf(dark[6], moon[3])) {
            assertTrue(reason!!.contains("FWHM") && reason.contains("of all frames"), reason)
        }
    }

    @Test
    fun `a session of 2 frames is compared with the median of all frames`() {
        val (dark, moon) = rejectSessions(darkNight, moonlitNight.take(2))
        assertEquals(List<String?>(5) { null }, dark)
        for (reason in moon) assertTrue(reason!!.contains("SNR") && reason.contains("of all frames"), reason)

        val (_, fewStars) = rejectSessions(darkNight, List(2) { quality(3.0, starCount = 400, snr = 50.0) })
        for (reason in fewStars) assertTrue(reason!!.contains("stars") && reason.contains("of all frames"), reason)

        // 3 frames are enough
        assertEquals(List<String?>(3) { null }, rejectSessions(darkNight, moonlitNight.take(3)).second)
    }

    @Test
    fun `frames without session give the same reasons as before`() {
        val qualities = listOf(quality(3.0), quality(3.0), quality(3.0), quality(3.0, snr = 6.0), quality(3.0, starCount = 20), quality(6.0), quality(3.0, roundness = 0.5))
        val reasons = rejectFrames(qualities)
        val expected = listOf(
            null, null, null,
            String.format("SNR %.1f < 50%% of median SNR %.1f", 6.0, 50.0),
            "20 stars < 50% of median 100 stars",
            String.format("FWHM %.2f > %.2f x median FWHM %.2f", 6.0, 1.8, 3.0),
            String.format("roundness %.2f < %.2f x median roundness %.2f", 0.5, 0.8, 1.0),
        )
        assertEquals(expected, reasons)
        assertEquals(expected, rejectFrames(qualities, sessions = qualities.map { null }))
    }

    private val noStars = FrameQuality(starCount = 0, measuredStarCount = 0, fwhm = Double.NaN, roundness = Double.NaN, background = 0.1, noise = 0.01, snr = Double.NaN)

    @Test
    fun `frames without measurable stars are rejected`() {
        val reasons = rejectFrames(listOf(quality(3.0), noStars, quality(3.1), quality(3.2)), criteria)
        assertEquals(listOf(false, true, false, false), reasons.map { it != null })
    }

    @Test
    fun `nothing is rejected with fewer than 3 frames`() {
        assertEquals(listOf<String?>(null, null), rejectFrames(listOf(quality(2.0), quality(5.0)), criteria))
    }

    @Test
    fun `nothing is rejected if no frame has measurable stars`() {
        assertEquals(listOf<String?>(null, null, null), rejectFrames(listOf(noStars, noStars, noStars), criteria))
    }

    @Test
    fun `nothing is rejected if the frames have too few measured stars to judge`() {
        // a single measured star per frame gives meaningless FWHM and roundness medians
        fun fewStars(fwhm: Double, roundness: Double, starCount: Int) = FrameQuality(starCount = starCount, measuredStarCount = 1, fwhm = fwhm, roundness = roundness, background = 0.1, noise = 0.01, snr = 10.0)
        val reasons = rejectFrames(listOf(fewStars(2.0, 0.9, 20), fewStars(4.0, 0.5, 6), fewStars(2.2, 0.7, 15), noStars, fewStars(2.1, 0.8, 18)), criteria)
        assertEquals(listOf<String?>(null, null, null, null, null), reasons)
    }
}
