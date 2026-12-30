package ch.obermuhlner.kimage.astro.quality

import ch.obermuhlner.kimage.astro.align.applyTransformationToImage
import ch.obermuhlner.kimage.astro.align.coverageMask
import ch.obermuhlner.kimage.astro.color.COLOR_CHANNELS
import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import ch.obermuhlner.kimage.core.matrix.linearalgebra.invert
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.random.asJavaRandom

class FrameMatchingTest {

    private val width = 320
    private val height = 260
    private val stars = syntheticStars(50, width, 0.8, 0.7)
    private val covered: Matrix = coverage { _, _ -> true }

    private fun coverage(isCovered: (x: Int, y: Int) -> Boolean): Matrix =
        DoubleMatrix(height, width) { row, col -> if (isCovered(col, row)) 1.0 else 0.0 }

    /** The recorded light is `scale * (star + nebula) + sky + gradient`, clipped at [clip]. */
    private fun frame(
        scales: List<Double> = listOf(1.0, 1.0, 1.0),
        sky: Double = 0.05,
        noise: Double = 0.002,
        seed: Int = 1,
        sigma: Double = 1.5,
        stars: List<SyntheticStar> = this.stars,
        clip: Double = 1.0,
        nebula: (Int, Int) -> Double = { _, _ -> 0.0 },
        gradient: (Channel, Int, Int) -> Double = { _, _, _ -> 0.0 },
    ): Image {
        val random = Random(seed).asJavaRandom()
        return MatrixImage(width, height, COLOR_CHANNELS) { channel, rows, cols ->
            val scale = scales[COLOR_CHANNELS.indexOf(channel)]
            val values = DoubleArray(rows * cols) { scale * nebula(it % cols, it / cols) }
            for (star in stars) {
                val factor = when (channel) { Channel.Red -> star.redToGreen; Channel.Green -> 1.0; else -> star.blueToGreen }
                // the same light in a larger area
                val peak = star.peak * factor * (1.5 * 1.5) / (sigma * sigma)
                for (row in (star.y - 15).toInt().coerceAtLeast(0)..(star.y + 15).toInt().coerceAtMost(rows - 1)) {
                    for (col in (star.x - 15).toInt().coerceAtLeast(0)..(star.x + 15).toInt().coerceAtMost(cols - 1)) {
                        val dx = col - star.x
                        val dy = row - star.y
                        values[row * cols + col] += scale * peak * exp(-(dx * dx + dy * dy) / (2.0 * sigma * sigma))
                    }
                }
            }
            FloatMatrix(rows, cols) { row, col ->
                (values[row * cols + col] + sky + gradient(channel, col, row) + noise * random.nextGaussian()).coerceIn(0.0, clip).toFloat()
            }
        }
    }

    private fun FrameMatch.scale(channel: Channel) = channels.getValue(channel).scale

    private fun assertScales(expected: List<Double>, match: FrameMatch?, relativeTolerance: Double) {
        assertNotNull(match)
        for ((channel, scale) in COLOR_CHANNELS.zip(expected)) {
            assertEquals(scale, match!!.scale(channel), scale * relativeTolerance, "$channel")
        }
    }

    /** Three bright stars whose cores are clipped at 1 in a clear frame. */
    private val clippedStars = listOf(
        SyntheticStar(25.0, 25.0, 6.0, 1.0, 1.0),
        SyntheticStar(155.0, 25.0, 4.0, 1.0, 1.0),
        SyntheticStar(285.0, 25.0, 5.0, 1.0, 1.0),
    )

    @Test
    fun `measures the scale of every channel`() {
        val scales = listOf(0.5, 0.6, 0.7)

        val match = FrameMatcher(frame(), 10).match(frame(scales, sky = 0.09, noise = 0.003, seed = 2), covered)

        assertScales(scales, match, 0.02)
        assertEquals(match!!.scale(Channel.Green), match.transparency)
        assertTrue(match.starCount in 30..50, "${match.starCount} stars")
        assertFalse(match.estimated)
        for ((channel, scale) in COLOR_CHANNELS.zip(scales)) {
            assertEquals(0.09 - scale * 0.05, match.channels.getValue(channel).offset, 0.001, "$channel")
        }
    }

    @Test
    fun `identical frames have the scale 1`() {
        assertScales(listOf(1.0, 1.0, 1.0), FrameMatcher(frame(), 10).match(frame(), covered), 0.001)
    }

    @Test
    fun `a clearer frame than the reference has a scale above 1`() {
        assertScales(listOf(1.3, 1.3, 1.3), FrameMatcher(frame(), 10).match(frame(listOf(1.3, 1.3, 1.3), seed = 2), covered), 0.02)
    }

    @Test
    fun `measures a single gray channel`() {
        fun gray(image: Image) = MatrixImage(width, height, listOf(Channel.Gray)) { _, _, _ -> image[Channel.Green] }

        val match = FrameMatcher(gray(frame()), 10).match(gray(frame(listOf(0.5, 0.5, 0.5), seed = 2)), covered)!!

        assertEquals(setOf(Channel.Gray), match.channels.keys)
        assertEquals(0.5, match.transparency, 0.01)
    }

    @Test
    fun `larger stars than in the reference do not change the scale`() {
        val scales = listOf(0.5, 0.6, 0.7)

        val match = FrameMatcher(frame(), 10).match(frame(scales, sigma = 1.5 * 1.5, seed = 2), covered)
        assertScales(scales, match, 0.02)

        // and the other way round
        val inverse = FrameMatcher(frame(sigma = 1.5 * 1.5), 10).match(frame(scales, seed = 2), covered)
        assertScales(scales, inverse, 0.02)
    }

    @Test
    fun `saturated stars do not influence the scale`() {
        // most of the stars are clipped in the reference, or in both frames
        val bright = stars.mapIndexed { index, star -> if (index % 5 < 3) SyntheticStar(star.x, star.y, 4.0, 1.0, 1.0) else star }
        val scales = listOf(0.5, 0.6, 0.7)

        val match = FrameMatcher(frame(stars = bright), 10).match(frame(scales, seed = 2, stars = bright), covered)

        assertScales(scales, match, 0.02)
        assertTrue(match!!.starCount <= 20, "${match.starCount} stars")
    }

    @Test
    fun `stars outside of the frame do not influence the scale`() {
        val half = coverage { x, _ -> x < 170 }
        val scales = listOf(0.5, 0.6, 0.7)
        val image = frame(scales, sky = 0.09, seed = 2)
        val cut = MatrixImage(width, height, COLOR_CHANNELS) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> if (col < 170) image[channel][row, col].toFloat() else 0.0f }
        }

        val match = FrameMatcher(frame(), 10).match(cut, half)

        assertScales(scales, match, 0.02)
        assertEquals(0.09 - 0.6 * 0.05, match!!.channels.getValue(Channel.Green).offset, 0.001)
        assertTrue(match.starCount in 20..30, "${match.starCount} stars")
    }

    @Test
    fun `a nebula does not change the scale and the offset`() {
        val nebula = { x: Int, y: Int -> 0.2 * exp(-((x - 160.0) * (x - 160.0) + (y - 130.0) * (y - 130.0)) / (2.0 * 70.0 * 70.0)) }
        val scales = listOf(0.5, 0.6, 0.7)

        val match = FrameMatcher(frame(nebula = nebula), 10).match(frame(scales, sky = 0.09, seed = 2, nebula = nebula), covered)

        assertScales(scales, match, 0.02)
        assertEquals(0.09 - 0.6 * 0.05, match!!.channels.getValue(Channel.Green).offset, 0.002)
    }

    @Test
    fun `a frame with too few usable stars is not measured`() {
        val matcher = FrameMatcher(frame(), 10)
        assertTrue(matcher.canMeasure)

        assertNull(matcher.match(frame(stars = emptyList(), seed = 2), covered), "clouds")
        assertNull(matcher.match(frame(seed = 2), coverage { x, _ -> x < 40 }), "hardly any overlap")
        assertNull(FrameMatcher(frame(), 45).match(frame(listOf(0.05, 0.05, 0.05), seed = 2), covered), "only the bright stars are visible")
    }

    @Test
    fun `a reference with too few stars cannot measure`() {
        val matcher = FrameMatcher(frame(stars = stars.take(5)), 10)

        assertFalse(matcher.canMeasure)
        assertNull(matcher.match(frame(seed = 2), covered))
    }

    @Test
    fun `a channel without stars gets the scale of the transparency`() {
        val noBlue = stars.map { SyntheticStar(it.x, it.y, it.peak, it.redToGreen, 0.0) }
        val matcher = FrameMatcher(frame(stars = noBlue), 10)

        assertEquals(listOf(Channel.Blue), matcher.channelsWithoutStars)
        assertScales(listOf(0.5, 0.6, 0.6), matcher.match(frame(listOf(0.5, 0.6, 0.7), seed = 2, stars = noBlue), covered), 0.02)
    }

    @Test
    fun `an estimated match uses the given scales and fits the offset`() {
        val scales = mapOf(Channel.Red to 0.5, Channel.Green to 0.6, Channel.Blue to 0.7)

        val match = FrameMatcher(frame(), 10).estimate(frame(listOf(0.5, 0.6, 0.7), sky = 0.09, stars = emptyList(), seed = 2), covered, scales)

        assertTrue(match.estimated)
        assertEquals(0.6, match.transparency)
        assertEquals(scales, match.channels.mapValues { it.value.scale })
        assertEquals(0.09 - 0.6 * 0.05, match.channels.getValue(Channel.Green).offset, 0.001)
    }

    @Test
    fun `the corrected frame has the brightness and background of the reference`() {
        val scene = frame(noise = 0.0)
        val hazy = frame(listOf(0.5, 0.6, 0.7), sky = 0.09, noise = 0.0)

        val corrected = FrameMatcher(scene, 10).match(hazy, covered)!!.applyToAligned(hazy)

        for (channel in COLOR_CHANNELS) {
            var maxDifference = 0.0
            for (y in 0 until height) {
                for (x in 0 until width) maxDifference = maxOf(maxDifference, abs(corrected[x, y, channel] - scene[x, y, channel]))
            }
            assertEquals(0.0, maxDifference, 0.002, "$channel")
        }
    }

    @Test
    fun `clipped star cores keep their value and are not darker than their surroundings`() {
        val all = stars + clippedStars
        for ((clip, scale) in listOf(1.0 to 0.6, 0.93 to 0.6, 0.93 to 1.3)) {
            val image = frame(List(3) { scale }, seed = 2, stars = all, clip = clip)
            val match = FrameMatcher(frame(stars = all), 10).match(image, covered)!!
            assertScales(List(3) { scale }, match, 0.02)

            val corrected = match.applyToAligned(image)

            for (channel in COLOR_CHANNELS) {
                for (star in clippedStars) {
                    val area = (-8..8).flatMap { dy -> (-8..8).map { dx -> star.x.toInt() + dx to star.y.toInt() + dy } }
                    val core = area.filter { (x, y) -> image[x, y, channel] >= clip.toFloat() }
                    assertTrue(core.size >= 9, "core of ${core.size} pixels")
                    for ((x, y) in core) assertEquals(image[x, y, channel], corrected[x, y, channel], "$channel $x,$y clip $clip")
                    val darkestCore = core.minOf { (x, y) -> corrected[x, y, channel] }
                    val brightestAround = (area - core.toSet()).maxOf { (x, y) -> corrected[x, y, channel] }
                    assertTrue(brightestAround <= darkestCore, "$channel: core $darkestCore, around it $brightestAround, clip $clip")
                }
            }
        }
    }

    @Test
    fun `the brightest star of a frame without clipped stars is scaled like all others`() {
        // peak of 0.95 in the hazy frame and centered on a pixel, the star is clipped in the reference
        val brightest = SyntheticStar(155.0, 25.0, 1.5, 1.0, 1.0)
        val image = frame(List(3) { 0.6 }, noise = 0.0, stars = stars + brightest)
        assertEquals(0.95, image[155, 25, Channel.Green], 1e-3)
        val match = FrameMatch(COLOR_CHANNELS.associateWith { ChannelMatch(1.25, 0.05) }, 50, 1.25)

        val corrected = match.applyToAligned(image)

        for (channel in COLOR_CHANNELS) assertEquals(0.9 / 1.25, corrected[155, 25, channel], 1e-3)
    }

    @Test
    fun `corrected values stay between 0 and 1`() {
        val image = frame(noise = 0.01)
        val match = FrameMatch(COLOR_CHANNELS.associateWith { ChannelMatch(0.3, 0.06) }, 50, 0.3)

        val corrected = match.applyToAligned(image)

        val values = COLOR_CHANNELS.flatMap { channel -> (0 until width * height).map { corrected[channel][it] } }
        assertEquals(0.0, values.min())
        assertEquals(1.0, values.max())
    }

    private val scales = listOf(0.5, 0.6, 0.7)

    /** Another tilted plane for every channel. */
    private fun tilt(channel: Channel, x: Int, y: Int): Double = when (channel) {
        Channel.Red -> 0.05 * x / width - 0.02 * y / height
        Channel.Green -> 0.03 * (width - x) / width + 0.02 * y / height
        else -> 0.04 * (height - y) / height
    }

    /** The gradient of the reference must not be removed. */
    private val referenceTilt = { _: Channel, x: Int, y: Int -> 0.02 * x / width + 0.01 * y / height }

    /** 70% of the frame, not in the center. */
    private val largeNebula = { x: Int, y: Int ->
        val distance = sqrt((x - 130.0) * (x - 130.0) / (160.0 * 160.0) + (y - 110.0) * (y - 110.0) / (135.0 * 135.0))
        if (distance < 1.0) 0.2 * (1.0 - distance * distance) else 0.0
    }

    /** Means of the differences in blocks of 20 pixels, so that the noise does not matter. */
    private fun blockDifferences(image: Image, expected: Image, channel: Channel, isUsed: (x: Int, y: Int) -> Boolean = { _, _ -> true }): List<Double> {
        val result = mutableListOf<Double>()
        for (y0 in 0 until height step 20) {
            for (x0 in 0 until width step 20) {
                val pixels = (y0 until y0 + 20).flatMap { y -> (x0 until x0 + 20).map { x -> x to y } }
                if (pixels.all { (x, y) -> isUsed(x, y) }) result += pixels.sumOf { (x, y) -> image[x, y, channel] - expected[x, y, channel] } / pixels.size
            }
        }
        return result
    }

    private fun List<Double>.spread() = max() - min()

    @Test
    fun `a plane is removed and the gradient of the reference remains`() {
        val reference = frame(gradient = referenceTilt)
        for (frameScales in listOf(listOf(1.0, 1.0, 1.0), scales)) {
            val image = frame(frameScales, sky = 0.09, seed = 2, gradient = ::tilt)
            // the same scene with the correct brightness and without noise
            val scaled = frame(frameScales, sky = 0.05, noise = 0.0) { channel, x, y -> frameScales[COLOR_CHANNELS.indexOf(channel)] * referenceTilt(channel, x, y) }

            val match = FrameMatcher(reference, 10, gradient = true).match(image, covered)!!
            val corrected = match.applyToAligned(image)

            assertScales(frameScales, match, 0.02)
            for (channel in COLOR_CHANNELS) {
                val before = blockDifferences(image, scaled, channel).spread()
                val after = blockDifferences(corrected, frame(noise = 0.0, gradient = referenceTilt), channel)
                assertTrue(before > 0.03, "$channel: $before")
                assertTrue(after.spread() < 0.05 * before, "$channel: ${after.spread()} of $before remains")
                assertEquals(0.0, after.average(), 0.001, "$channel level")
            }
        }
    }

    @Test
    fun `without gradient matching only the level is fitted`() {
        val match = FrameMatcher(frame(), 10).match(frame(scales, seed = 2, gradient = ::tilt), covered)!!

        for (value in match.channels.values) {
            assertEquals(0.0, value.slopeX)
            assertEquals(0.0, value.slopeY)
        }
    }

    @Test
    fun `a nebula covering most of the frame keeps its brightness`() {
        val nebulaPixels = (0 until height).flatMap { y -> (0 until width).map { x -> x to y } }.filter { (x, y) -> largeNebula(x, y) > 0.0 }
        assertEquals(0.7, nebulaPixels.size / (width * height).toDouble(), 0.05)
        val reference = frame(nebula = largeNebula, gradient = referenceTilt)
        val scene = frame(noise = 0.0, nebula = largeNebula, gradient = referenceTilt)
        // the transparency is the same in all channels, or blue light is lost more
        for (frameScales in listOf(List(3) { 1.0 }, List(3) { 0.6 }, listOf(0.65, 0.6, 0.55))) {
            val image = frame(frameScales, sky = 0.07, seed = 2, nebula = largeNebula, gradient = ::tilt)

            val corrected = FrameMatcher(reference, 10, gradient = true).match(image, covered)!!.applyToAligned(image)

            for (channel in COLOR_CHANNELS) {
                // also in every half of the nebula, a tilt would make one darker and the other one brighter
                val parts = listOf(nebulaPixels, nebulaPixels.filter { it.first < 130 }, nebulaPixels.filter { it.first >= 130 },
                    nebulaPixels.filter { it.second < 110 }, nebulaPixels.filter { it.second >= 110 })
                for ((index, pixels) in parts.withIndex()) {
                    val brightness = pixels.sumOf { (x, y) -> largeNebula(x, y) }
                    val difference = pixels.sumOf { (x, y) -> corrected[x, y, channel] - scene[x, y, channel] }
                    assertEquals(0.0, difference / brightness, 0.01, "$frameScales $channel part $index")
                }
            }
        }
    }

    @Test
    fun `pixels outside of the frame do not influence the plane`() {
        // the border is rotated, so it cuts through the tiles
        val inside = { x: Int, y: Int -> x + 0.3 * y > 70 && y - 0.2 * x < 200 }
        val coverage = coverage(inside)
        val image = frame(scales, sky = 0.09, seed = 2, gradient = ::tilt)
        fun cut(outside: Double) = MatrixImage(width, height, COLOR_CHANNELS) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> if (inside(col, row)) image[channel][row, col].toFloat() else outside.toFloat() }
        }
        val matcher = FrameMatcher(frame(gradient = referenceTilt), 10, gradient = true)

        val match = matcher.match(cut(0.0), coverage)!!
        val corrected = match.applyToAligned(cut(0.0))

        assertEquals(match, matcher.match(cut(0.7), coverage))
        for (channel in COLOR_CHANNELS) {
            val remaining = blockDifferences(corrected, frame(noise = 0.0, gradient = referenceTilt), channel, inside)
            assertTrue(remaining.size > 80, "${remaining.size} blocks")
            assertTrue(remaining.spread() < 0.05 * 0.04, "$channel: ${remaining.spread()}")
        }
    }

    @Test
    fun `light in a part of the frame does not tilt the plane`() {
        // a cloud, reflection or airplane that is not in the reference
        val light = { x: Int, y: Int -> if (x > 210 && y > 160) 0.05 else 0.0 }
        val image = frame(seed = 2, sky = 0.09) { channel, x, y -> tilt(channel, x, y) + light(x, y) }

        val corrected = FrameMatcher(frame(), 10, gradient = true).match(image, covered)!!.applyToAligned(image)

        for (channel in COLOR_CHANNELS) {
            val remaining = blockDifferences(corrected, frame(noise = 0.0), channel) { x, y -> x < 200 || y < 150 }
            assertTrue(remaining.spread() < 0.05 * 0.04, "$channel: ${remaining.spread()}")
        }
    }

    @Test
    fun `areas of the frame that are clipped to black do not tilt the plane`() {
        // the background was subtracted with too little reserve
        val image = frame(seed = 2, sky = -0.01) { channel, x, y -> tilt(channel, x, y) }

        val match = FrameMatcher(frame(), 10, gradient = true).match(image, covered)!!

        assertEquals(0.05 / width, match.channels.getValue(Channel.Red).slopeX, 0.05 * 0.05 / width)
        assertEquals(-0.02 / height, match.channels.getValue(Channel.Red).slopeY, 0.05 * 0.05 / height)
    }

    @Test
    fun `without brightness matching the stars and the nebula keep their brightness`() {
        val image = frame(scales, sky = 0.09, seed = 2, nebula = largeNebula, gradient = ::tilt)
        val scaledScene = frame(scales, sky = 0.05, noise = 0.0, nebula = largeNebula)

        val match = FrameMatcher(frame(nebula = largeNebula), 10, scale = false, gradient = true).match(image, covered)!!
        val corrected = match.applyToAligned(image)

        for ((channel, scale) in COLOR_CHANNELS.zip(scales)) {
            assertEquals(1.0, match.scale(channel))
            assertEquals(scale, match.channels.getValue(channel).measuredScale, scale * 0.02)
            assertTrue(blockDifferences(corrected, scaledScene, channel).spread() < 0.05 * 0.04, "$channel")
            for (star in stars.filter { it.peak > 0.1 }) {
                fun height(source: Image): Double {
                    val x = star.x.toInt()
                    val y = star.y.toInt()
                    return source[x, y, channel] - listOf(source[x - 9, y, channel], source[x + 9, y, channel], source[x, y - 9, channel], source[x, y + 9, channel]).average()
                }
                assertEquals(height(image), height(corrected), 1e-6)
            }
        }
        assertEquals(0.6, match.transparency, 0.6 * 0.02)
    }

    @Test
    fun `without brightness matching the background gets the level of the reference`() {
        val image = frame(scales, sky = 0.09, seed = 2, gradient = ::tilt)

        val corrected = FrameMatcher(frame(), 10, scale = false, gradient = true).match(image, covered)!!.applyToAligned(image)

        for (channel in COLOR_CHANNELS) {
            val level = (0 until width * height).map { corrected[channel][it] }.sorted()[width * height / 2]
            assertEquals(0.05, level, 0.001, "$channel")
        }
    }

    @Test
    fun `an estimated match also removes the plane`() {
        val image = frame(scales, sky = 0.09, stars = emptyList(), seed = 2, gradient = ::tilt)
        val estimates = COLOR_CHANNELS.zip(scales).toMap()

        for (scale in listOf(true, false)) {
            val match = FrameMatcher(frame(), 10, scale, gradient = true).estimate(image, covered, estimates)
            val corrected = match.applyToAligned(image)

            assertEquals(estimates, match.channels.mapValues { it.value.measuredScale })
            for (channel in COLOR_CHANNELS) {
                val remaining = blockDifferences(corrected, frame(stars = emptyList(), noise = 0.0), channel)
                assertTrue(remaining.spread() < 0.05 * 0.04, "$channel: ${remaining.spread()}")
            }
        }
    }

    @Test
    fun `an overlap that is too small for a plane only gets the level of the reference`() {
        val image = frame(sky = 0.09, seed = 2, gradient = ::tilt)

        for (coverage in listOf(coverage { x, _ -> x < 33 }, coverage { x, y -> x < 70 && y < 70 }, coverage { _, _ -> false })) {
            for (value in FrameMatcher(frame(), 10, gradient = true).estimate(image, coverage, emptyMap()).channels.values) {
                assertEquals(0.0, value.slopeX)
                assertEquals(0.0, value.slopeY)
                assertTrue(value.offset in 0.0..0.1, "$value")
            }
        }
    }

    /** Rotation in degrees around the image center, then a shift: from the unaligned frame to the reference. */
    private fun transform(degrees: Double, shiftX: Double, shiftY: Double): Matrix {
        val cos = cos(Math.toRadians(degrees))
        val sin = sin(Math.toRadians(degrees))
        val values = listOf(cos, -sin, shiftX, sin, cos, shiftY, 0.0, 0.0, 1.0)
        return DoubleMatrix(3, 3) { row, col -> values[row * 3 + col] }
    }

    @Test
    fun `correcting an unaligned frame and aligning it is the same as aligning and then correcting`() {
        val all = stars + clippedStars
        val unaligned = frame(scales, sky = 0.09, noise = 0.001, seed = 2, stars = all, clip = 0.93, gradient = ::tilt)
        val match = FrameMatch(mapOf(
            Channel.Red to ChannelMatch(0.5, 0.03, 1e-4, -5e-5),
            Channel.Green to ChannelMatch(0.6, 0.03, -8e-5, 7e-5),
            Channel.Blue to ChannelMatch(1.0, 0.02, 6e-5, 1e-4, measuredScale = 0.7),
        ), 50, 0.6)

        for (transform in listOf(transform(30.0, 12.3, -7.6), transform(180.0, -9.4, 5.7), transform(0.0, 20.5, 11.25))) {
            val inverse = transform.invert()!!
            val coverage = coverageMask(width, height, transform)
            val corrected = match.applyToUnaligned(unaligned, transform)
            val actual = applyTransformationToImage(corrected, transform)
            val expected = match.applyToAligned(applyTransformationToImage(unaligned, transform))

            for (channel in COLOR_CHANNELS) {
                // clipped or saturated before or after the correction
                val limit = unaligned[channel].let { matrix -> (0 until width * height).maxOf { matrix[it] } }.let { if (it >= 0.9) 0.98 * it else 1.0 }
                val clipped = BooleanArray(width * height) { index ->
                    listOf(unaligned, corrected).any { it[channel][index] <= 0.0 || it[channel][index] >= limit - 1e-6 }
                }
                var compared = 0
                var coveredCount = 0
                var maxDifference = 0.0
                for (y in 0 until height) for (x in 0 until width) {
                    if (coverage[y, x] == 0.0) continue
                    coveredCount++
                    val sourceX = inverse[0, 0] * (x - width / 2.0) + inverse[0, 1] * (y - height / 2.0) + inverse[0, 2] + width / 2.0
                    val sourceY = inverse[1, 0] * (x - width / 2.0) + inverse[1, 1] * (y - height / 2.0) + inverse[1, 2] + height / 2.0
                    val rows = ceil(sourceY - 3.0).toInt().coerceAtLeast(0)..floor(sourceY + 3.0).toInt().coerceAtMost(height - 1)
                    val cols = ceil(sourceX - 3.0).toInt().coerceAtLeast(0)..floor(sourceX + 3.0).toInt().coerceAtMost(width - 1)
                    if (rows.any { row -> cols.any { col -> clipped[row * width + col] } }) continue
                    compared++
                    maxDifference = maxOf(maxDifference, abs(expected[x, y, channel] - actual[x, y, channel]))
                }
                assertTrue(coveredCount > 0.6 * width * height, "$coveredCount pixels")
                assertTrue(compared > 0.95 * coveredCount, "$channel: $compared of $coveredCount pixels")
                assertEquals(0.0, maxDifference, 0.001, "$channel")
            }
        }
    }

    @Test
    fun `a stored match is only used with the same settings`(@TempDir directory: File) {
        val file = directory.resolve("light1.match")
        val match = FrameMatch(mapOf(Channel.Red to ChannelMatch(0.1 + 0.2, -1e-17, 1e-5 / 3.0, -2e-6), Channel.Green to ChannelMatch(1.0, 0.01, measuredScale = 0.6)), 42, 0.6, estimated = true)
        assertNull(readFrameMatch(file, "a"))

        writeFrameMatch(file, match, "a")

        assertEquals(match, readFrameMatch(file, "a"))
        assertNull(readFrameMatch(file, "b"))
        file.writeText(file.readText().lines().first() + "\nbroken")
        assertNull(readFrameMatch(file, "a"))
    }
}
