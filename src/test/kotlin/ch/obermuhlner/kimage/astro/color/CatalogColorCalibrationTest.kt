package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.util.Log
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.roundToInt

class CatalogColorCalibrationTest {

    @TempDir
    lateinit var tempDir: File

    private class FakeCatalog(val stars: List<CatalogColorStar>) : ColorStarCatalog {
        override fun getColorStars(ra: Double, dec: Double, radius: Double) = stars
    }

    private fun median(values: List<Double>): Double = values.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

    private fun skyMedian(image: Image, channel: Channel) = median(List(image.width * image.height) { image[channel][it] })

    private fun flux(image: Image, star: SyntheticStar, channel: Channel): Double {
        val sky = skyMedian(image, channel)
        var sum = 0.0
        for (y in star.y.roundToInt() - 3..star.y.roundToInt() + 3) {
            for (x in star.x.roundToInt() - 3..star.x.roundToInt() + 3) sum += image[x, y, channel] - sky
        }
        return sum
    }

    private fun calibrate(
        field: CatalogField,
        image: Image = field.image,
        settings: CatalogColorSettings = CatalogColorSettings(),
        catalog: List<CatalogColorStar> = field.catalog,
    ): Pair<Image, String> {
        val directory = tempDir.resolve("log${tempDir.list()!!.size}")
        val result = Log.withFile(directory) { image.calibrateCatalogColors(field.wcs, FakeCatalog(catalog), settings) }
        return Pair(result, directory.listFiles()!!.single().readText())
    }

    private fun assertColors(image: Image, field: CatalogField, expected: List<ColorRatios>) {
        for ((index, star) in field.stars.withIndex()) {
            val green = flux(image, star, Channel.Green)
            assertEquals(expected[index].redToGreen, flux(image, star, Channel.Red) / green, 0.03 * expected[index].redToGreen, "R/G of star $index")
            assertEquals(expected[index].blueToGreen, flux(image, star, Channel.Blue) / green, 0.03 * expected[index].blueToGreen, "B/G of star $index")
        }
    }

    private val spreadBpRp = List(40) { 0.3 + 1.7 * it / 39 }

    // colour conversion

    @Test
    fun `the solar color gives ratios near 1`() {
        val ratios = bpRpToExpectedRatios(0.82)!!
        assertEquals(1.0, ratios.redToGreen, 0.05)
        assertEquals(1.0, ratios.blueToGreen, 0.05)
    }

    @Test
    fun `blue stars have more blue and red stars more red than the sun`() {
        val blue = bpRpToExpectedRatios(0.0)!!
        assertTrue(blue.blueToGreen > 1.0 && blue.redToGreen < 1.0, "$blue")
        val red = bpRpToExpectedRatios(2.0)!!
        assertTrue(red.blueToGreen < 1.0 && red.redToGreen > 1.0, "$red")
    }

    @Test
    fun `the ratios are monotonic in BP-RP`() {
        val ratios = (0..40).map { bpRpToExpectedRatios(-0.2 + it * 0.1)!! }
        for (i in 1 until ratios.size) {
            assertTrue(ratios[i].redToGreen > ratios[i - 1].redToGreen, "R/G at step $i")
            assertTrue(ratios[i].blueToGreen < ratios[i - 1].blueToGreen, "B/G at step $i")
        }
    }

    @Test
    fun `a missing or invalid color gives no ratios`() {
        assertNull(bpRpToExpectedRatios(null))
        assertNull(bpRpToExpectedRatios(Double.NaN))
        assertNull(bpRpToExpectedRatios(Double.POSITIVE_INFINITY))
        assertNull(bpRpToExpectedRatios(50.0))
    }

    // matching

    private val converter = WCSConverter(SYNTHETIC_WCS)

    private fun catalogAt(x: Double, y: Double): CatalogColorStar {
        val (ra, dec) = skyPosition(SYNTHETIC_WCS, x, y)
        return CatalogColorStar(ra, dec, 12.0, 0.8)
    }

    private fun detectedAt(x: Int, y: Int) = StarColor(1.0, 1.0, x, y)

    @Test
    fun `a detected star is matched to the nearest catalog star`() {
        val near = catalogAt(101.0, 100.0)
        val far = catalogAt(102.5, 100.0)
        val detected = detectedAt(100, 100)

        val matches = matchStars(listOf(detected), listOf(far, near), converter, 3.0)

        assertEquals(1, matches.size)
        assertSame(detected, matches[0].measured)
        assertSame(near, matches[0].catalog)
    }

    @Test
    fun `each star is matched at most once`() {
        val catalog = catalogAt(100.0, 100.0)
        val closer = detectedAt(100, 101)
        val farther = detectedAt(100, 103)

        val matches = matchStars(listOf(farther, closer), listOf(catalog), converter, 3.0)

        assertEquals(1, matches.size)
        assertSame(closer, matches[0].measured)
    }

    @Test
    fun `catalog stars on the far side of the sky are not matched`() {
        // the antipode of a position is projected onto the same pixel as the position itself
        val (ra, dec) = skyPosition(SYNTHETIC_WCS, 100.0, 100.0)
        val antipode = CatalogColorStar((ra + 180.0) % 360.0, -dec, 12.0, 0.8)

        assertTrue(matchStars(listOf(detectedAt(100, 100)), listOf(antipode), converter, 3.0).isEmpty())
    }

    @Test
    fun `stars beyond the match radius are not matched`() {
        val matches = matchStars(listOf(detectedAt(100, 100)), listOf(catalogAt(104.0, 100.0)), converter, 3.0)
        assertTrue(matches.isEmpty())
        assertEquals(1, matchStars(listOf(detectedAt(100, 100)), listOf(catalogAt(104.0, 100.0)), converter, 4.5).size)
    }

    // gain fitting

    private fun pairs(redGain: Double, greenGain: Double, blueGain: Double, count: Int = 30) = List(count) {
        val expected = bpRpToExpectedRatios(0.3 + 0.05 * it)!!
        ColorPair(
            measuredRedToGreen = expected.redToGreen * greenGain / redGain,
            measuredBlueToGreen = expected.blueToGreen * greenGain / blueGain,
            expectedRedToGreen = expected.redToGreen,
            expectedBlueToGreen = expected.blueToGreen,
        )
    }

    @Test
    fun `known gains are recovered from pairs`() {
        for ((red, blue) in listOf(1.6 to 1.0, 1.0 to 1.3, 2.0 to 1.4)) {
            val gains = fitGains(pairs(red, 1.0, blue), 20)!!
            val smallest = minOf(red, 1.0, blue)
            assertEquals(red / smallest, gains.red, 1e-9)
            assertEquals(1.0 / smallest, gains.green, 1e-9)
            assertEquals(blue / smallest, gains.blue, 1e-9)
        }
    }

    @Test
    fun `too few pairs give no gains`() {
        assertNull(fitGains(pairs(1.5, 1.0, 1.0, count = 5), 20))
        assertNull(fitGains(emptyList(), 1))
        assertNotNull(fitGains(pairs(1.5, 1.0, 1.0, count = 20), 20))
    }

    // end to end

    @Test
    fun `a blue cast is removed so that the stars get the catalog colors`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))

        val (result, log) = calibrate(field)

        assertNotSame(field.image, result)
        assertColors(result, field, field.expected)
        assertTrue(log.contains("40 matched stars"), log)
    }

    @Test
    fun `the sky level is not changed`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))

        val (result, _) = calibrate(field)

        for (channel in COLOR_CHANNELS) {
            assertEquals(skyMedian(field.image, channel), skyMedian(result, channel), 0.0005, "sky of $channel")
        }
    }

    @Test
    fun `red stars stay red while the type Stars makes them neutral`() {
        val field = syntheticCatalogField(List(40) { 2.4 + 0.01 * it })

        val (result, _) = calibrate(field)
        assertColors(result, field, field.expected)
        assertTrue(field.expected.all { it.redToGreen > 1.25 }, "the stars are red")

        val neutral = field.image.calibrateStarColors()
        for ((index, star) in field.stars.withIndex()) {
            val ratio = flux(neutral, star, Channel.Red) / flux(neutral, star, Channel.Green)
            assertEquals(1.0, ratio, 0.1, "R/G of star $index with Stars")
        }
    }

    @Test
    fun `a successful run logs the number of matched stars and the gains`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))

        val (_, log) = calibrate(field)

        val line = log.lines().single { it.contains("Catalog colours") }
        assertTrue(Regex("40 matched stars").containsMatchIn(line), line)
        assertTrue(Regex("gains red [0-9.]+, green [0-9.]+, blue [0-9.]+").containsMatchIn(line), line)
        assertTrue(line.contains("spread"), line)
    }

    // robust star selection

    private fun gainsOf(log: String): List<Double> {
        val line = log.lines().single { it.contains("Catalog colours") }
        val match = Regex("gains red ([0-9.]+), green ([0-9.]+), blue ([0-9.]+)").find(line)!!
        return match.groupValues.drop(1).map { it.toDouble() }
    }

    @Test
    fun `pairs with a wrong catalog color are clipped in the fit`() {
        val clean = List(32) {
            val expected = bpRpToExpectedRatios(0.3 + 0.05 * it)!!
            val noise = 1.0 + 0.01 * kotlin.math.sin(it * 2.0)
            ColorPair(expected.redToGreen * 0.6 * noise, expected.blueToGreen * 1.4 / noise, expected.redToGreen, expected.blueToGreen)
        }
        val wrong = List(8) {
            val expected = bpRpToExpectedRatios(1.0)!!
            ColorPair(expected.redToGreen * 0.6 * 1.5, expected.blueToGreen * 1.4 * 0.6, expected.redToGreen, expected.blueToGreen)
        }

        val expected = fitGains(clean, 20)!!
        val gains = fitGains(clean + wrong, 20)!!

        assertEquals(expected.red, gains.red, 1e-9)
        assertEquals(expected.green, gains.green, 1e-9)
        assertEquals(expected.blue, gains.blue, 1e-9)
    }

    @Test
    fun `a few stars with a wrong catalog color do not change the result`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))
        val wrongCatalog = field.catalog.mapIndexed { index, star -> if (index in listOf(3, 17, 30)) star.copy(bpRp = 3.0 - star.bpRp!!) else star }
        val withoutCatalog = field.catalog.filterIndexed { index, _ -> index !in listOf(3, 17, 30) }

        val (_, wrongLog) = calibrate(field, catalog = wrongCatalog)
        val (_, withoutLog) = calibrate(field, catalog = withoutCatalog)

        assertTrue(wrongLog.contains("40 matched stars"), wrongLog)
        assertTrue(withoutLog.contains("37 matched stars"), withoutLog)
        for ((wrong, without) in gainsOf(wrongLog).zip(gainsOf(withoutLog))) assertEquals(without, wrong, 0.005)
    }

    @Test
    fun `a saturated star with a wrong color has no influence`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))
        val (rx, ry) = skyPosition(field.wcs, 25.0, 25.0)
        val saturated = CatalogColorStar(rx, ry, 9.0, 3.5)

        val (_, withLog) = calibrate(field, catalog = field.catalog + saturated)
        val (_, withoutLog) = calibrate(field)

        assertTrue(withLog.contains("40 matched stars"), withLog)
        for ((with, without) in gainsOf(withLog).zip(gainsOf(withoutLog))) assertEquals(without, with, 0.005)
    }

    @Test
    fun `stars outside the magnitude range are not used`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))
        val catalog = field.catalog.mapIndexed { index, star ->
            when (index % 8) {
                0 -> star.copy(magnitude = 18.5)
                1 -> star.copy(magnitude = 5.0)
                else -> star
            }
        }

        val (_, log) = calibrate(field, catalog = catalog)
        assertTrue(log.contains("30 matched stars"), log)
        assertTrue(log.contains("10 outside the magnitude range"), log)

        val (_, wide) = calibrate(field, catalog = catalog, settings = CatalogColorSettings(minMagnitude = 0.0, maxMagnitude = 30.0))
        assertTrue(wide.contains("40 matched stars"), wide)
    }

    @Test
    fun `catalog stars without BP-RP are skipped`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))
        val catalog = field.catalog.mapIndexed { index, star ->
            when {
                index < 3 -> star.copy(bpRp = null)
                index < 5 -> star.copy(bpRp = Double.NaN)
                else -> star
            }
        }

        val (result, log) = calibrate(field, catalog = catalog)

        assertNotSame(field.image, result)
        assertTrue(log.contains("35 matched stars"), log)
        assertTrue(log.contains("5 without color"), log)
    }

    @Test
    fun `a star with a catalog neighbour in the aperture ring is excluded`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))
        val star = field.stars[10]
        val (ra, dec) = skyPosition(field.wcs, star.x + 6.0, star.y)
        val neighbour = CatalogColorStar(ra, dec, 15.0, 1.0)

        val (_, log) = calibrate(field, catalog = field.catalog + neighbour)

        assertTrue(log.contains("39 matched stars"), log)
        assertTrue(log.contains("1 with a neighbour"), log)
    }

    @Test
    fun `matchStars skips stars with a catalog neighbour within the isolation radius`() {
        val lonely = catalogAt(200.0, 100.0)
        val crowded = catalogAt(100.0, 100.0)
        val neighbour = catalogAt(106.0, 100.0)
        val detected = listOf(detectedAt(100, 100), detectedAt(200, 100))
        val catalog = listOf(crowded, neighbour, lonely)

        assertEquals(2, matchStars(detected, catalog, converter, 3.0).size)

        val matches = matchStars(detected, catalog, converter, 3.0, isolationRadius = 10.0)
        assertEquals(1, matches.size)
        assertSame(lonely, matches[0].catalog)

        assertEquals(2, matchStars(detected, catalog, converter, 3.0, isolationRadius = 5.0).size)
    }

    @Test
    fun `fewer matched stars than minStars leave the image unchanged with a warning`() {
        val field = syntheticCatalogField(spreadBpRp, cast = ColorRatios(0.7, 1.4))

        val (result, log) = calibrate(field, settings = CatalogColorSettings(minStars = 50))

        assertSame(field.image, result)
        assertTrue(log.contains("WARNING: whitebalance Catalog: only 40 matched stars (minStars 50), the image is not changed"), log)
    }
}
