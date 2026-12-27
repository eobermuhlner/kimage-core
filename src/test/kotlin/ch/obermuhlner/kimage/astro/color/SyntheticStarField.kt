package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import kotlin.random.asJavaRandom

internal val COLOR_CHANNELS = listOf(Channel.Red, Channel.Green, Channel.Blue)

/** [peak] is the green amplitude above the sky, the other channels follow from the color ratios. */
internal class SyntheticStar(val x: Double, val y: Double, val peak: Double, val redToGreen: Double, val blueToGreen: Double)

/**
 * Stars on a jittered grid (30 pixels apart) with green peaks between 0.05 and [maxPeak], sorted by brightness.
 * Both ratios of a star vary independently by up to the fraction [colorSpread] (evenly distributed on the logarithm).
 */
internal fun syntheticStars(
    count: Int,
    width: Int,
    redToGreen: Double,
    blueToGreen: Double,
    seed: Int = 1,
    maxPeak: Double = 0.5,
    colorSpread: Double = 0.0,
): List<SyntheticStar> {
    val random = Random(seed)
    val colorRandom = Random(seed + 1000)
    fun variation() = if (colorSpread == 0.0) 1.0 else (1.0 + colorSpread).pow(colorRandom.nextDouble(-1.0, 1.0))
    val columns = (width - 30) / 30
    return List(count) { index ->
        SyntheticStar(
            x = 30.0 + 30.0 * (index % columns) + random.nextDouble(-3.0, 3.0),
            y = 60.0 + 30.0 * (index / columns) + random.nextDouble(-3.0, 3.0),
            peak = 0.05 + (maxPeak - 0.05) * index / count,
            redToGreen = redToGreen * variation(),
            blueToGreen = blueToGreen * variation(),
        )
    }
}

/**
 * Linear image with Gaussian stars on a flat sky.
 *
 * It also contains a bright star at (25, 25) that is saturated in all channels: the saturation limit is relative to
 * the maximum of the channel. This star is never usable for the calibration.
 *
 * @param sky level that remains in the image
 * @param removedSky level that was subtracted from the recorded (at 1 saturated) image, as by a background removal
 * @param noise standard deviation of the Gaussian noise
 * @param nebula additional light above the sky for a channel at (x, y)
 */
internal fun syntheticStarField(
    stars: List<SyntheticStar>,
    width: Int = 320,
    height: Int = 260,
    sky: List<Double> = listOf(0.02, 0.03, 0.01),
    saturatedStar: Boolean = true,
    removedSky: List<Double> = listOf(0.0, 0.0, 0.0),
    noise: Double = 0.0,
    nebula: (Channel, Int, Int) -> Double = { _, _, _ -> 0.0 },
): Image {
    val allStars = if (saturatedStar) stars + SyntheticStar(25.0, 25.0, 5.0, 1.0, 1.0) else stars
    val random = Random(7).asJavaRandom()
    return MatrixImage(width, height, COLOR_CHANNELS) { channel, rows, cols ->
        val removed = removedSky[COLOR_CHANNELS.indexOf(channel)]
        val level = sky[COLOR_CHANNELS.indexOf(channel)] + removed
        val values = DoubleArray(rows * cols) {
            level + nebula(channel, it % cols, it / cols) + if (noise > 0.0) noise * random.nextGaussian() else 0.0
        }
        for (star in allStars) {
            val factor = when (channel) { Channel.Red -> star.redToGreen; Channel.Green -> 1.0; else -> star.blueToGreen }
            for (row in (star.y - 10).toInt().coerceAtLeast(0)..(star.y + 10).toInt().coerceAtMost(rows - 1)) {
                for (col in (star.x - 10).toInt().coerceAtLeast(0)..(star.x + 10).toInt().coerceAtMost(cols - 1)) {
                    val dx = col - star.x
                    val dy = row - star.y
                    values[row * cols + col] += star.peak * factor * exp(-(dx * dx + dy * dy) / (2.0 * 1.5 * 1.5))
                }
            }
        }
        FloatMatrix(rows, cols) { row, col -> (min(1.0, values[row * cols + col]) - removed).toFloat() }
    }
}

/** Plate solution of the synthetic catalog fields: 0.001 degrees per pixel, north up, reference point in the image center. */
internal val SYNTHETIC_WCS: Map<String, String> = mapOf(
    "CTYPE1" to "RA---TAN",
    "CTYPE2" to "DEC--TAN",
    "CRPIX1" to "160.0",
    "CRPIX2" to "130.0",
    "CRVAL1" to "83.8",
    "CRVAL2" to "-5.4",
    "CDELT1" to "-0.001",
    "CDELT2" to "0.001",
    "CROTA1" to "0.0",
    "CROTA2" to "0.0",
    "CD1_1" to "-0.001",
    "CD1_2" to "0.0",
    "CD2_1" to "0.0",
    "CD2_2" to "0.001",
)

/** Sky position (RA, Dec in degrees) of the pixel (x, y), exact inverse of `WCSConverter.convertRADecToXY`. */
internal fun skyPosition(wcs: Map<String, String>, x: Double, y: Double): Pair<Double, Double> {
    val converter = WCSConverter(wcs)
    var (ra, dec) = converter.convertXYToRADec(x, y)
    repeat(5) {
        val (cx, cy) = converter.convertRADecToXY(ra, dec)
        val (rx, ry) = converter.convertXYToRADec(cx, cy)
        val (tx, ty) = converter.convertXYToRADec(x, y)
        ra += tx - rx
        dec += ty - ry
    }
    return Pair(ra, dec)
}

/**
 * Plate solved star field: the stars have the colors that the catalog [bpRps] predict, multiplied by the [cast].
 * The [catalog] contains one star for each star of the image, at the sky position of the image star.
 */
internal class CatalogField(val image: Image, val stars: List<SyntheticStar>, val catalog: List<CatalogColorStar>, val wcs: Map<String, String>) {
    val expected: List<ColorRatios> = catalog.map { bpRpToExpectedRatios(it.bpRp)!! }
}

internal fun syntheticCatalogField(
    bpRps: List<Double>,
    cast: ColorRatios = ColorRatios(1.0, 1.0),
    maxPeak: Double = 0.25,
): CatalogField {
    val base = syntheticStars(bpRps.size, 320, redToGreen = 1.0, blueToGreen = 1.0, maxPeak = maxPeak)
    val stars = base.mapIndexed { index, star ->
        val ratios = bpRpToExpectedRatios(bpRps[index])!!
        SyntheticStar(star.x, star.y, star.peak, ratios.redToGreen * cast.redToGreen, ratios.blueToGreen * cast.blueToGreen)
    }
    val catalog = stars.mapIndexed { index, star ->
        val (ra, dec) = skyPosition(SYNTHETIC_WCS, star.x, star.y)
        CatalogColorStar(ra, dec, 12.0, bpRps[index])
    }
    return CatalogField(syntheticStarField(stars), stars, catalog, SYNTHETIC_WCS)
}
