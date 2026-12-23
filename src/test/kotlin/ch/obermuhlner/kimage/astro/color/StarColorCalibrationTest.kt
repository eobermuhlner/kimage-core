package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.util.Log
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.roundToInt

class StarColorCalibrationTest {

    @TempDir
    lateinit var tempDir: File

    private fun pixels(image: Image): List<List<Double>> =
        image.channels.map { channel -> List(image.width * image.height) { image[channel][it] } }

    private fun median(values: List<Double>): Double = values.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

    private fun skyMedian(image: Image, channel: Channel) = median(List(image.width * image.height) { image[channel][it] })

    /** Light in 7x7 pixels at the known position above the known sky, independent of the production code. */
    private fun flux(image: Image, star: SyntheticStar, channel: Channel, sky: Double): Double {
        var sum = 0.0
        for (y in star.y.roundToInt() - 3..star.y.roundToInt() + 3) {
            for (x in star.x.roundToInt() - 3..star.x.roundToInt() + 3) sum += image[x, y, channel] - sky
        }
        return sum
    }

    private fun assertNeutral(image: Image, stars: List<SyntheticStar>) {
        for (star in stars) {
            val (red, green, blue) = COLOR_CHANNELS.map { flux(image, star, it, skyMedian(image, it)) }
            assertEquals(1.0, red / green, 0.01, "R/G of the star at ${star.x}, ${star.y}")
            assertEquals(1.0, blue / green, 0.01, "B/G of the star at ${star.x}, ${star.y}")
        }
    }

    /** Runs the calibration and returns the result with everything that was logged. */
    private fun calibrate(image: Image, settings: StarColorSettings = StarColorSettings()): Pair<Image, String> {
        val directory = tempDir.resolve("log${tempDir.list()!!.size}")
        val result = Log.withFile(directory) { image.calibrateStarColors(settings) }
        return Pair(result, directory.listFiles()!!.single().readText())
    }

    private fun assertUnchangedWithWarning(image: Image, vararg messages: String, settings: StarColorSettings = StarColorSettings()) {
        val expected = pixels(image)
        val (result, log) = calibrate(image, settings)
        assertEquals(image.channels, result.channels)
        assertEquals(expected, pixels(result))
        for (message in listOf("WARNING: whitebalance Stars: ", "the image is not changed") + messages) {
            assertTrue(log.contains(message), "'$message' missing in: $log")
        }
    }

    @Test
    fun `stars of one color become neutral`() {
        val stars = syntheticStars(40, 320, redToGreen = 1.04, blueToGreen = 0.51)
        val image = syntheticStarField(stars)

        val measurement = measureStarColors(image, StarColorSettings())
        assertEquals(40, measurement.usedStars)
        assertEquals(1.04, measurement.redToGreen, 0.005)
        assertEquals(0.51, measurement.blueToGreen, 0.0025)

        val gains = measurement.toGains()
        assertEquals(1.0, gains.red)
        assertEquals(1.04, gains.green, 0.0104)
        assertEquals(1.04 / 0.51, gains.blue, 0.0204)

        assertNeutral(calibrate(image).first, stars)
    }

    @Test
    fun `no gain is below 1 whatever channel is the strongest`() {
        for ((redToGreen, blueToGreen) in listOf(1.3 to 0.7, 0.8 to 0.6, 0.9 to 1.4, 1.0 to 1.0)) {
            val gains = StarColorMeasurement(30, redToGreen, blueToGreen).toGains()
            assertEquals(1.0, minOf(gains.red, gains.green, gains.blue), "smallest of $gains")
            assertEquals(gains.green, gains.red * redToGreen, 1e-12)
            assertEquals(gains.green, gains.blue * blueToGreen, 1e-12)
        }
    }

    @Test
    fun `the sky level is kept and nothing exceeds 1 if red is stronger than green`() {
        val stars = syntheticStars(40, 320, redToGreen = 1.3, blueToGreen = 0.7)
        val image = syntheticStarField(stars, sky = listOf(0.05, 0.03, 0.08))

        val (result, _) = calibrate(image)

        for (channel in COLOR_CHANNELS) {
            assertEquals(skyMedian(image, channel), skyMedian(result, channel), 0.0005, "sky of $channel")
        }
        assertTrue(pixels(result).all { values -> values.all { it <= 1.0 } })
        assertEquals(1.0, result[25, 25, Channel.Blue], "a saturated pixel is clipped at 1")
        assertNeutral(result, stars)
    }

    @Test
    fun `only the light above the sky is multiplied`() {
        val image = MatrixImage(3, 1, COLOR_CHANNELS) { _, rows, cols ->
            FloatMatrix(rows, cols) { _, col -> floatArrayOf(0.1f, 0.2f, 0.05f)[col] }
        }
        val result = image.applyGainsAboveSky(ColorGains(1.0, 2.0, 20.0))

        for ((channel, expected) in listOf(
            Channel.Red to listOf(0.1, 0.2, 0.05),
            Channel.Green to listOf(0.1, 0.3, 0.0),
            Channel.Blue to listOf(0.1, 1.0, -0.9),
        )) {
            for (x in 0..2) assertEquals(expected[x], result[x, 0, channel], 1e-6, "$channel at $x")
        }
    }

    @Test
    fun `values below 0 are not changed`() {
        val image = MatrixImage(3, 1, COLOR_CHANNELS) { _, rows, cols ->
            FloatMatrix(rows, cols) { _, col -> floatArrayOf(0.1f, 0.2f, -0.01f)[col] }
        }
        val result = image.applyGainsAboveSky(ColorGains(1.0, 2.0, 3.0))
        for (channel in COLOR_CHANNELS) assertEquals(-0.01f.toDouble(), result[2, 0, channel])
    }

    @Test
    fun `too few stars leave the image unchanged until minStars is lowered`() {
        val stars = syntheticStars(19, 320, redToGreen = 1.04, blueToGreen = 0.51)
        val image = syntheticStarField(stars)

        assertUnchangedWithWarning(image, "only 19 usable stars (minStars 20)")

        assertNeutral(calibrate(image, StarColorSettings(minStars = 19)).first, stars)
    }

    @Test
    fun `an image without usable stars is not changed`() {
        assertUnchangedWithWarning(syntheticStarField(emptyList(), saturatedStar = false), "only 0 usable stars (minStars 20)")
        assertUnchangedWithWarning(MatrixImage(64, 48, COLOR_CHANNELS), "only 0 usable stars (minStars 20)")
        // the only star has no complete ring
        val star = SyntheticStar(7.0, 6.0, 0.5, 1.0, 0.5)
        assertUnchangedWithWarning(
            syntheticStarField(listOf(star), 15, 13, saturatedStar = false),
            "only 0 usable stars (minStars 1)",
            settings = StarColorSettings(minStars = 1),
        )
        for (size in 1..3) assertUnchangedWithWarning(MatrixImage(size, size, COLOR_CHANNELS), "only 0 usable stars")
    }

    @Test
    fun `an image without color channels is not changed`() {
        val color = syntheticStarField(syntheticStars(40, 320, 1.0, 0.5))
        val gray = MatrixImage(color.width, color.height, Channel.Gray to color[Channel.Green])
        assertUnchangedWithWarning(gray, "no red, green and blue channels")
    }

    @Test
    fun `saturated stars and stars without light in a channel are not used`() {
        val stars = syntheticStars(40, 320, redToGreen = 1.04, blueToGreen = 0.51)
        // peak in blue above 0.9 of the maximum, no light in red
        val unusable = listOf(SyntheticStar(100.0, 25.0, 0.5, 1.0, 1.9), SyntheticStar(150.0, 25.0, 0.5, 0.0, 1.0))

        val measurement = measureStarColors(syntheticStarField(stars + unusable), StarColorSettings())

        assertEquals(40, measurement.usedStars)
        assertEquals(1.04, measurement.redToGreen, 0.005)
        assertEquals(0.51, measurement.blueToGreen, 0.0025)
    }

    private fun gains(image: Image) = measureStarColors(image, StarColorSettings()).toGains()

    private fun assertGains(expected: ColorGains, actual: ColorGains, tolerance: Double) {
        assertEquals(expected.red, actual.red, tolerance * expected.red, "red of $actual")
        assertEquals(expected.green, actual.green, tolerance * expected.green, "green of $actual")
        assertEquals(expected.blue, actual.blue, tolerance * expected.blue, "blue of $actual")
    }

    /** Eight positions in the free row above the regular stars. */
    private fun additionalStars(peak: Double, redToGreen: Double, blueToGreen: Double) =
        List(8) { SyntheticStar(60.0 + 30.0 * it, 25.0, peak, redToGreen, blueToGreen) }

    @Test
    fun `saturated stars of another color do not change the gains`() {
        val stars = syntheticStars(40, 320, redToGreen = 0.8, blueToGreen = 0.51, colorSpread = 0.2)
        val saturated = additionalStars(peak = 3.0, redToGreen = 2.0, blueToGreen = 0.2)
        for (removedSky in listOf(listOf(0.0, 0.0, 0.0), listOf(0.2, 0.25, 0.15))) {
            val image = syntheticStarField(stars + saturated, removedSky = removedSky)
            if (removedSky[0] > 0.0) assertTrue(pixels(image).all { it.max() < 0.9 })

            assertGains(gains(syntheticStarField(stars, removedSky = removedSky)), gains(image), 0.01)
        }
    }

    @Test
    fun `stars of extreme color do not change the gains`() {
        val stars = syntheticStars(40, 320, redToGreen = 0.8, blueToGreen = 0.51, colorSpread = 0.2)
        val expected = gains(syntheticStarField(stars))
        for ((redToGreen, blueToGreen) in listOf(2.5 to 0.1, 0.8 to 2.0, 2.0 to 0.51)) {
            val image = syntheticStarField(stars + additionalStars(0.3, redToGreen, blueToGreen))

            assertGains(expected, gains(image), 0.02)
            assertTrue(measureStarColors(image, StarColorSettings()).usedStars <= 40, "the additional stars are not used")
        }
    }

    @Test
    fun `the level of the sky is kept if a red nebula covers most of the image`() {
        val stars = syntheticStars(40, 320, redToGreen = 0.8, blueToGreen = 0.51)
        val nebulaWidth = 192 // 60% of 320
        val image = syntheticStarField(stars, noise = 0.0005) { channel, x, _ ->
            val light = when (channel) { Channel.Red -> 0.1; Channel.Green -> 0.02; else -> 0.03 }
            if (x < nebulaWidth) light else 0.0
        }
        fun skyOutside(image: Image, channel: Channel) =
            median((0 until 40).flatMap { y -> (210 until 320).map { x -> image[x, y, channel] } })

        val (result, log) = calibrate(image)

        assertTrue(log.contains("Star colours: "), log)
        for (channel in COLOR_CHANNELS) {
            assertEquals(skyOutside(image, channel), skyOutside(result, channel), 0.0005, "sky of $channel")
        }
        assertTrue(result[100, 20, Channel.Red] > image[100, 20, Channel.Red] + 0.015, "the nebula is calibrated")
    }

    @Test
    fun `saturated cores are white, also if different sky levels were removed before`() {
        val stars = syntheticStars(40, 320, redToGreen = 0.9, blueToGreen = 0.8)
        val removedSky = listOf(0.08, 0.10, 0.07)
        for (removed in listOf(listOf(0.0, 0.0, 0.0), removedSky)) {
            val image = syntheticStarField(stars, removedSky = removed)
            val maximum = COLOR_CHANNELS.map { channel -> pixels(image)[COLOR_CHANNELS.indexOf(channel)].max() }

            val (result, log) = calibrate(image)

            assertTrue(log.contains("Star colours: "), log)
            var saturated = 0
            for (y in 0 until image.height) for (x in 0 until image.width) {
                if (COLOR_CHANNELS.indices.any { image[x, y, COLOR_CHANNELS[it]] < maximum[it] }) continue
                saturated++
                val values = COLOR_CHANNELS.map { result[x, y, it] }
                assertEquals(values.max(), values.min(), 0.001, "$values at $x, $y")
            }
            assertTrue(saturated > 9, "$saturated saturated pixels")
        }
    }

    @Test
    fun `the blend to white starts at the saturation limit of the weakest channel`() {
        // sky, bright in only two channels, half way, half way with different channels, at the maximum, then only sky
        val fractions = mapOf(
            Channel.Red to listOf(0.0, 0.0, 0.0, 1.0, 0.8, 0.9, 1.0),
            Channel.Green to listOf(0.0, 0.0, 0.0, 1.0, 0.8, 0.8, 1.0),
            Channel.Blue to listOf(0.0, 0.0, 0.0, 0.5, 0.8, 0.95, 1.0),
        )
        val image = MatrixImage(15, 1, COLOR_CHANNELS) { channel, rows, cols ->
            FloatMatrix(rows, cols) { _, col -> (0.4 * fractions.getValue(channel).getOrElse(col) { 0.0 }).toFloat() }
        }
        val gains = ColorGains(1.0, 1.25, 2.0)

        val result = image.applyGainsAboveSky(gains, saturationLimit = 0.6)

        fun assertPixel(x: Int, vararg expected: Double) =
            expected.forEachIndexed { i, value -> assertEquals(value, result[x, 0, COLOR_CHANNELS[i]], 1e-6, "${COLOR_CHANNELS[i]} at $x") }
        assertPixel(0, 0.0, 0.0, 0.0)
        assertPixel(3, 0.4, 0.5, 0.4)
        assertPixel(4, 0.48, 0.52, 0.64) // half way: between 0.32, 0.40, 0.64 and white
        assertPixel(5, 0.56, 0.58, 0.76) // the weakest channel decides: between 0.36, 0.40, 0.76 and white
        assertPixel(6, 0.8, 0.8, 0.8)
    }

    @Test
    fun `noise changes the gains only slightly`() {
        val stars = syntheticStars(100, 330, redToGreen = 1.04, blueToGreen = 0.51, maxPeak = 0.6)
        val image = syntheticStarField(stars, 330, 420, noise = 0.001)

        val measurement = measureStarColors(image, StarColorSettings())

        assertTrue(measurement.usedStars in 70..100, "$measurement")
        assertGains(ColorGains(1.0, 1.04, 1.04 / 0.51), measurement.toGains(), 0.03)
    }

    @Test
    fun `color differences between stars are kept`() {
        val stars = syntheticStars(40, 320, redToGreen = 1.0, blueToGreen = 1.0)
        val bluer = SyntheticStar(100.0, 25.0, 0.3, 0.8, 1.3)
        val redder = SyntheticStar(200.0, 25.0, 0.3, 1.4, 0.6)

        val (result, log) = calibrate(syntheticStarField(stars + bluer + redder))

        assertTrue(log.contains("Star colours: "), log)
        fun ratio(star: SyntheticStar, channel: Channel) =
            flux(result, star, channel, skyMedian(result, channel)) / flux(result, star, Channel.Green, skyMedian(result, Channel.Green))
        val medianRed = median(stars.map { ratio(it, Channel.Red) })
        val medianBlue = median(stars.map { ratio(it, Channel.Blue) })
        assertEquals(1.0, medianRed, 0.01)
        assertEquals(1.0, medianBlue, 0.01)
        assertTrue(ratio(bluer, Channel.Blue) > medianBlue + 0.2 && ratio(bluer, Channel.Red) < medianRed - 0.1)
        assertTrue(ratio(redder, Channel.Red) > medianRed + 0.2 && ratio(redder, Channel.Blue) < medianBlue - 0.2)
    }

    @Test
    fun `only the 2000 brightest candidates are measured`() {
        val image = syntheticStarField(syntheticStars(2100, 1440, redToGreen = 1.04, blueToGreen = 0.51), 1440, 1500)

        // the saturated star is the brightest candidate, but it is not usable
        assertEquals(1999, measureStarColors(image, StarColorSettings()).usedStars)
    }

    @Test
    fun `two runs give identical pixels and do not modify the input`() {
        val image = syntheticStarField(syntheticStars(40, 320, redToGreen = 0.8, blueToGreen = 0.55))
        val before = pixels(image)

        val first = calibrate(image).first
        val second = calibrate(image).first

        assertEquals(before, pixels(image))
        assertEquals(pixels(first), pixels(second))
        assertFalse(before == pixels(first))
    }

    @Test
    fun `settings out of range are rejected with the name of the key`() {
        for ((key, create) in listOf<Pair<String, () -> Unit>>(
            "minStars" to { StarColorSettings(minStars = 0) },
            "starSigma" to { StarColorSettings(starSigma = 0.0) },
            "starSigma" to { StarColorSettings(starSigma = Double.NaN) },
            "starApertureRadius" to { StarColorSettings(apertureRadius = 0) },
            "starApertureRadius" to { StarColorSettings(apertureRadius = 21) },
        )) {
            val error = assertThrows<IllegalArgumentException> { create() }
            assertTrue(error.message!!.contains("whitebalance.$key"), error.message)
        }
        StarColorSettings(minStars = 1, starSigma = 0.1, apertureRadius = 1)
        StarColorSettings(apertureRadius = 20)
    }
}
