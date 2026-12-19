package ch.obermuhlner.kimage.astro.align

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Regression fixtures: star lists detected in 50x50 synthetic integration test frames
 * (frames differ from the reference only by a translation of at most 3 pixels).
 * Quad matching alone found wrong transformations (rotation 18 and 153 degrees) for these frames.
 */
class AlignStarsRegressionTest {

    private fun parseStars(text: String): List<Star> = text.split(";").map {
        val (x, y, brightness) = it.split(",").map { v -> v.toDouble() }
        Star(x, y, brightness, 3.0, 3.0)
    }

    private fun assertTranslationOnly(referenceStars: List<Star>, otherStars: List<Star>, minInliers: Int) {
        val transform = calculateTransformationMatrix(referenceStars, otherStars, 50, 50, positionTolerance = 2.0)
        requireNotNull(transform) { "no transformation found" }
        val components = decomposeTransformationMatrix(transform)

        assertEquals(0.0, Math.toDegrees(components.rotation), 2.0, "rotation")
        assertEquals(1.0, components.scaleX, 0.03, "scaleX")
        assertEquals(1.0, components.scaleY, 0.03, "scaleY")
        assertTrue(kotlin.math.abs(components.translationX) <= 3.5, "translationX ${components.translationX}")
        assertTrue(kotlin.math.abs(components.translationY) <= 3.5, "translationY ${components.translationY}")
        val inliers = countInliers(applyTransformationToStars(otherStars, transform, 50, 50), referenceStars, 2.0)
        assertTrue(inliers >= minInliers, "inliers $inliers < $minInliers")
    }

    @Test
    fun debayeredVngFrameIsAlignedByTranslation() {
        val referenceStars = parseStars(
            "30.000,29.000,0.5477;25.000,28.000,0.4470;26.000,37.000,0.4353;27.000,43.000,0.4295;18.000,14.000,0.3942;32.000,16.000,0.3703;40.000,15.000,0.3431;44.000,23.000,0.3424;" +
            "15.000,34.000,0.3343;31.000,9.000,0.3295;8.000,26.000,0.3068;17.000,38.000,0.3026;8.000,10.000,0.2801;41.000,12.000,0.2762;24.000,24.000,0.2743;40.000,33.000,0.2708;" +
            "15.000,18.000,0.2508;41.000,46.000,0.2443;21.000,40.000,0.2413;20.000,30.000,0.2322;34.000,19.000,0.2311;24.000,19.000,0.2164;48.000,19.000,0.2121;22.000,21.000,0.2023;" +
            "24.000,43.000,0.2013"
        )
        val otherStars = parseStars(
            "27.000,28.000,0.4795;22.000,27.000,0.4194;24.000,36.000,0.3855;30.000,15.000,0.3846;25.000,42.000,0.3722;38.000,15.000,0.3510;42.000,23.000,0.3318;16.000,14.000,0.3180;" +
            "12.000,33.000,0.2930;20.000,22.000,0.2776;32.000,15.000,0.2753;6.000,25.000,0.2699;38.000,32.000,0.2644;29.000,8.000,0.2622;15.000,38.000,0.2496;17.000,29.000,0.2454;" +
            "40.000,33.000,0.2437;6.000,10.000,0.2364;45.000,18.000,0.2352;18.000,39.000,0.2118;22.000,17.000,0.2074;48.000,13.000,0.2054;45.000,8.000,0.2042"
        )
        assertTranslationOnly(referenceStars, otherStars, minInliers = 15)
    }

    @Test
    fun bayeredFrameIsAlignedByTranslation() {
        val referenceStars = parseStars(
            "31.000,10.000,0.7310;3.000,33.000,0.7289;30.000,29.000,0.7112;25.000,28.000,0.6914;18.000,14.000,0.5885;40.000,15.000,0.5712;8.000,26.000,0.5488;27.000,43.000,0.5404;" +
            "26.000,37.000,0.5289;15.000,34.000,0.4748;32.000,16.000,0.4724;44.000,23.000,0.4710;17.000,39.000,0.4367;41.000,12.000,0.4319;48.000,19.000,0.4240;3.000,24.000,0.4115;" +
            "27.000,26.000,0.4073;15.000,18.000,0.3886;40.000,33.000,0.3725;21.000,40.000,0.3641;34.000,19.000,0.3633;4.000,31.000,0.3499;35.000,16.000,0.3498;18.000,31.000,0.3417;" +
            "8.000,10.000,0.3356;48.000,9.000,0.3257;9.000,12.000,0.3154;19.000,18.000,0.3113;21.000,22.000,0.3034;14.000,45.000,0.2725;24.000,22.000,0.2671;11.000,24.000,0.2610;" +
            "24.000,43.000,0.2599;41.000,45.000,0.2585;45.000,13.000,0.2557;24.000,18.000,0.2448;19.000,22.000,0.2272;20.000,44.000,0.2231;44.000,47.000,0.2204;31.000,32.000,0.2196;" +
            "20.000,30.000,0.2118;28.000,17.000,0.2117;17.000,20.000,0.2115;25.000,32.000,0.2047"
        )
        val otherStars = parseStars(
            "3.000,33.000,0.7627;31.000,31.000,0.6535;31.000,10.000,0.6162;26.000,30.000,0.5381;28.000,28.000,0.5346;16.000,36.000,0.5242;33.000,18.000,0.4878;41.000,17.000,0.4784;" +
            "27.000,39.000,0.4390;9.000,28.000,0.4234;36.000,19.000,0.4157;18.000,41.000,0.4145;19.000,16.000,0.3898;45.000,25.000,0.3819;10.000,15.000,0.3680;9.000,13.000,0.3614;" +
            "28.000,46.000,0.3289;26.000,25.000,0.3247;41.000,36.000,0.3195;42.000,15.000,0.3097;16.000,21.000,0.2959;22.000,43.000,0.2889;21.000,32.000,0.2681;23.000,24.000,0.2653;" +
            "25.000,20.000,0.2638;34.000,31.000,0.2630;35.000,21.000,0.2521;19.000,34.000,0.2448;25.000,45.000,0.2366;19.000,24.000,0.2285;21.000,47.000,0.2274;2.000,10.000,0.2272;" +
            "20.000,27.000,0.2272;30.000,43.000,0.2269;35.000,29.000,0.2228;31.000,25.000,0.2222;36.000,2.000,0.2193;30.000,17.000,0.2159;15.000,48.000,0.2157;22.000,19.000,0.2132;" +
            "27.000,36.000,0.2119;3.000,30.000,0.2091;20.000,21.000,0.2086;21.000,29.000,0.2074;3.000,24.000,0.2064;33.000,27.000,0.2017"
        )
        assertTranslationOnly(referenceStars, otherStars, minInliers = 28)
    }
}
