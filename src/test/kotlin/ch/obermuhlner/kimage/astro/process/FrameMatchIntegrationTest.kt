package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.COLOR_CHANNELS
import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.astro.quality.FrameMatch
import ch.obermuhlner.kimage.astro.quality.FrameWeighting
import ch.obermuhlner.kimage.astro.quality.readFrameMatch
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.DrizzleConfig
import ch.obermuhlner.kimage.core.image.stack.DrizzleCropConfig
import ch.obermuhlner.kimage.core.image.stack.DrizzleRejection
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.image.stack.drizzle
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.random.asJavaRandom

/** Frames of a clear and a hazy half of a session are matched to the brightness of the reference while stacking. */
class FrameMatchIntegrationTest {

    @TempDir
    lateinit var workDir: File

    private val width = 320
    private val height = 260
    private val sky = 0.08
    private val noise = 0.004
    private val stars = syntheticStars(50, width, 0.8, 0.7)

    private fun nebula(x: Double, y: Double): Double {
        val dx = (x - 160.0) / 40.0
        val dy = (y - 130.0) / 25.0
        return 0.1 * exp(-(dx * dx + dy * dy) / 2.0)
    }

    /** The scene as the reference would record it without noise. */
    private val scene: Image by lazy { sceneImage(0.0) }

    private fun sceneImage(shift: Double): Image {
        val moved = stars.map { SyntheticStar(it.x + shift, it.y - shift / 2, it.peak, it.redToGreen, it.blueToGreen) }
        return syntheticStarField(moved, width, height, sky = listOf(sky, sky, sky), saturatedStar = false, nebula = { _, x, y -> nebula(x - shift, y + shift / 2) })
    }

    /** The nearly horizontal trail in the coordinates of the reference. */
    private fun trailDistance(x: Double, y: Double) = abs(y - 190.0 - 0.1 * x) / sqrt(1.01)

    private fun writeFrame(path: String, seed: Int, shift: Double = 0.0, haze: Double = 1.0, trail: Boolean = false, exposure: Double = 1.0, gradientAngle: Double? = null) {
        // blue light is scattered more
        val scales = if (haze == 1.0) listOf(1.0, 1.0, 1.0) else listOf(haze + 0.05, haze, haze - 0.05)
        val light = sceneImage(shift)
        val random = Random(seed).asJavaRandom()
        val image = MatrixImage(width, height, light.channels) { channel, rows, cols ->
            val scale = scales[COLOR_CHANNELS.indexOf(channel)]
            FloatMatrix(rows, cols) { row, col ->
                var value = scale * (light[channel][row, col] - sky) + sky + (1.0 - haze) * 0.05
                if (trail && trailDistance(col - shift, row + shift / 2) < 1.5) value += 0.3
                if (gradientAngle != null) value += gradient(gradientAngle, col - shift, row + shift / 2)
                (exposure * value + sqrt(exposure) * noise * random.nextGaussian()).toFloat()
            }
        }
        val file = workDir.resolve(path)
        file.parentFile.mkdirs()
        ImageWriter.write(image, file)
    }

    /** Sky gradient of 0.05 over the width of the frame, in the direction of the [angle] in degrees. */
    private fun gradient(angle: Double, x: Double, y: Double): Double {
        val radians = Math.toRadians(angle)
        return 0.05 * ((x - width / 2) * cos(radians) + (y - height / 2) * sin(radians)) / width
    }

    /** Eight frames, the gradient turns from 0 (reference) to 140 degrees. */
    private fun writeRotatingGradients(haze: (Int) -> Double = { 1.0 }) {
        for (index in 1..8) writeFrame("light_0$index.tif", seed = index, shift = 1.5 * (index - 1), haze = haze(index), gradientAngle = 20.0 * (index - 1))
    }

    /** The default level of the normalization would clip the dark side of the gradient. */
    private fun gradientConfig(scale: Boolean, gradient: Boolean, configure: ProcessConfig.() -> Unit = {}) = config(scale) {
        normalizeBackground.normalize.offset = 0.06
        stack.matchFrames.gradient = gradient
        configure()
    }

    /** Largest difference between the corners of the stack minus the scene with the gradient of the reference. */
    private fun cornerToCorner(image: Image): Double = COLOR_CHANNELS.maxOf { channel ->
        val corners = listOf(15, width - 55).flatMap { x0 -> listOf(15, height - 55).map { y0 ->
            (y0 until y0 + 40).flatMap { y -> (x0 until x0 + 40).map { x ->
                image[x, y, channel] - scene[x, y, channel] - gradient(0.0, x.toDouble(), y.toDouble())
            } }.average()
        } }
        corners.max() - corners.min()
    }

    /** Light of the bright stars above the ring around them. */
    private fun starLight(image: Image, channel: Channel): Double {
        val used = stars.filter { it.peak > 0.2 && it.x > 30 && it.x < width - 30 && it.y > 30 && it.y < height - 30 }
        assertTrue(used.size >= 10, "${used.size} stars")
        return used.sumOf { star ->
            var light = 0.0
            var ring = 0.0
            var lightCount = 0
            var ringCount = 0
            for (dy in -8..8) for (dx in -8..8) {
                val distance = sqrt((dx * dx + dy * dy).toDouble())
                val value = image[star.x.toInt() + dx, star.y.toInt() + dy, channel]
                if (distance <= 5.5) { light += value; lightCount++ } else if (distance <= 8.0) { ring += value; ringCount++ }
            }
            light - ring / ringCount * lightCount
        }
    }

    @Test
    fun `only the gradient of the reference remains in the stack`() {
        writeRotatingGradients()
        run(gradientConfig(scale = true, gradient = false))
        val without = stackedImage()
        val aligned = times("aligned").filterKeys { it.endsWith(".tif") || it.endsWith(".transform") }
        assertTrue(cornerToCorner(without) > 0.03, "${cornerToCorner(without)}")

        for (scale in listOf(true, false)) {
            run(gradientConfig(scale, gradient = true))

            val with = cornerToCorner(stackedImage())
            assertTrue(with < 0.2 * cornerToCorner(without), "scale $scale: ${cornerToCorner(without)} without and $with with gradient matching")
            assertTrue(log().contains("stacking again"), log())
            assertEquals(aligned, times("aligned").filterKeys { it.endsWith(".tif") || it.endsWith(".transform") }, "nothing is aligned again")
        }

        // and back again
        run(gradientConfig(scale = true, gradient = false))
        assertIdentical(without, stackedImage())
    }

    @Test
    fun `gradients of hazy frames are matched`() {
        writeRotatingGradients { index -> if (index % 2 == 0) 0.6 else 1.0 }
        run(gradientConfig(scale = true, gradient = false))
        val without = cornerToCorner(stackedImage())
        run(gradientConfig(scale = true, gradient = true) { performance.threads = 1 })
        val expected = stackedImage()
        assertTrue(cornerToCorner(expected) < 0.2 * without, "$without without and ${cornerToCorner(expected)} with gradient matching")
        assertEquals(0.6, match("light_02").transparency, 0.6 * 0.02)

        // the result does not depend on the number of threads, and a second run changes nothing
        assertTrue(workDir.resolve("astro-process").deleteRecursively())
        run(gradientConfig(scale = true, gradient = true) { performance.threads = 4 })
        assertIdentical(expected, stackedImage())
        val before = (times("aligned") + times("stacked")).filterKeys { it.endsWith(".tif") || it.endsWith(".match") }
        run(gradientConfig(scale = true, gradient = true))
        assertEquals(before, (times("aligned") + times("stacked")).filterKeys { it.endsWith(".tif") || it.endsWith(".match") })
    }

    @Test
    fun `gradient matching alone does not change the brightness of the stars`() {
        writeRotatingGradients { index -> if (index % 2 == 0) 0.6 else 1.0 }
        val noise: ProcessConfig.() -> Unit = { stack.weighting = FrameWeighting.Noise }
        run(gradientConfig(scale = false, gradient = false, noise))
        val without = stackedImage()
        val weights = loggedWeights()

        run(gradientConfig(scale = false, gradient = true, noise))

        for (channel in COLOR_CHANNELS) assertEquals(1.0, starLight(stackedImage(), channel) / starLight(without, channel), 0.002, "$channel")
        assertEquals(weights, loggedWeights(), "the weights do not consider the transparency")
        assertEquals(1.0, match("light_02").channels.getValue(Channel.Green).scale)
        assertEquals(0.6, match("light_02").transparency, 0.6 * 0.02)
    }

    /** Five clear and five hazy frames, one clear frame has a satellite trail. */
    private fun writeHazyHalf() {
        for (index in 1..5) writeFrame("light_0$index.tif", seed = index, shift = 2.0 * (index - 1), trail = index == 3)
        for (index in 6..10) writeFrame("light_${"%02d".format(index)}.tif", seed = index, shift = 1.5 * (index - 7), haze = 0.9 - 0.05 * index)
    }

    private fun config(scale: Boolean = true, algorithm: StackAlgorithm = StackAlgorithm.Average, configure: ProcessConfig.() -> Unit = {}) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        // never search in the parent directories of the temporary directory
        calibrate = CalibrateConfig(enabled = false, searchParentDirectories = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = true),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = algorithm, matchFrames = MatchFramesConfig(scale = scale)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "output", outputImageExtensions = mutableListOf("tif")),
    ).apply(configure)

    private fun run(config: ProcessConfig = config()) {
        Thread.sleep(50) // a rewritten file gets a different modification time
        workDir.resolve("astro-process/logs").deleteRecursively()
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        process.processAstro()
    }

    private fun log(): String = workDir.resolve("astro-process/logs").listFiles()!!.joinToString("") { it.readText() }

    private fun files(directory: String): List<File> = workDir.resolve("astro-process/$directory").listFiles().orEmpty().filter { it.isFile }.sorted()

    private fun times(directory: String): Map<String, Long> = files(directory).associate { it.name to it.lastModified() }

    private fun matchFiles(): List<File> = files("aligned").filter { it.extension == "match" }

    private fun match(name: String): FrameMatch {
        val file = workDir.resolve("astro-process/aligned/$name.match")
        return readFrameMatch(file, file.readLines().first())!!
    }

    private fun stackedImage(): Image = ImageReader.read(files("stacked").single { it.extension == "tif" && it.name.contains("_stacked_") })

    private fun assertIdentical(expected: Image, actual: Image) = assertEquals(0.0, maxDifference(expected, actual))

    private fun maxDifference(expected: Image, actual: Image): Double =
        expected.channels.maxOf { channel -> (0 until width * height).maxOf { abs(expected[channel][it] - actual[channel][it]) } }

    private fun forEachPixel(border: Int = 15, action: (x: Int, y: Int) -> Unit) {
        for (y in border until height - border) for (x in border until width - border) action(x, y)
    }

    /** The background level is arbitrary (normalized): it is removed before the comparison. */
    private fun backgroundLevel(image: Image, channel: Channel): Double {
        val values = mutableListOf<Double>()
        forEachPixel { x, y -> if (scene[x, y, channel] - sky < 0.0005) values += image[x, y, channel] }
        return values.sorted()[values.size / 2]
    }

    /** Mean absolute error of all pixels with light of a star or the nebula of at least 5 sigma, relative to the known scene. */
    private fun signalError(image: Image): Double {
        var sum = 0.0
        var count = 0
        for (channel in COLOR_CHANNELS) {
            val background = backgroundLevel(image, channel)
            forEachPixel { x, y ->
                val expected = scene[x, y, channel] - sky
                if (expected >= 5.0 * noise) {
                    sum += abs(image[x, y, channel] - background - expected)
                    count++
                }
            }
        }
        assertTrue(count > 10000, "$count pixels")
        return sum / count
    }

    /** Light of the trail in the dark parts of the image, in standard deviations of the background of the stack: mean and share above 3. */
    private fun trailSigmas(image: Image): Pair<Double, Double> {
        val background = backgroundLevel(image, Channel.Green)
        val dark = mutableListOf<Double>()
        val trail = mutableListOf<Double>()
        forEachPixel { x, y ->
            if (scene[x, y, Channel.Green] - sky < 0.0005) {
                val distance = trailDistance(x.toDouble(), y.toDouble())
                val value = image[x, y, Channel.Green] - background
                if (distance < 1.0) trail += value else if (distance > 5.0) dark += value
            }
        }
        assertTrue(trail.size > 50, "${trail.size} pixels")
        val sigma = sqrt(dark.sumOf { it * it } / dark.size)
        return trail.average() / sigma to trail.count { it > 3.0 * sigma } / trail.size.toDouble()
    }

    @Test
    fun `matching is disabled by default`() {
        assertEquals(MatchFramesConfig(scale = false, gradient = false, minStars = 10), StackConfig().matchFrames)
    }

    @Test
    fun `matching reduces the error of a hazy session and the trail is rejected`() {
        writeHazyHalf()

        for (algorithm in listOf(StackAlgorithm.Average, StackAlgorithm.SigmaClipAverage)) {
            run(config(scale = false, algorithm))
            val without = signalError(stackedImage())
            run(config(scale = true, algorithm))
            val with = signalError(stackedImage())

            assertTrue(with < 0.7 * without, "$algorithm: error $without without and $with with matching")
        }
        val (trail, visible) = trailSigmas(stackedImage())
        assertTrue(trail < 3.0, "trail $trail sigma")
        assertTrue(visible < 0.02, "$visible of the trail are more than 3 sigma above the background")

        assertEquals(0.4, match("light_10").transparency, 0.4 * 0.02)
        assertEquals(1.0, match("light_01").transparency, 1e-6)
        assertFalse(matchFiles().any { match(it.nameWithoutExtension).estimated })
    }

    @Test
    fun `the stack is identical with 1 and 4 threads and a second run does not measure again`() {
        writeHazyHalf()
        run(config { performance.threads = 1 })
        val expected = stackedImage()
        val expectedMatches = matchFiles().associate { it.name to match(it.nameWithoutExtension) }
        assertEquals(10, expectedMatches.size)
        assertTrue(workDir.resolve("astro-process").deleteRecursively())

        run(config { performance.threads = 4 })

        assertIdentical(expected, stackedImage())
        assertEquals(expectedMatches, matchFiles().associate { it.name to match(it.nameWithoutExtension) })
        assertTrue(log().contains("Measuring the brightness of 10 frames"))

        val before = listOf("aligned", "stacked").associateWith { times(it).filterKeys { name -> name.substringAfterLast('.') in setOf("tif", "match") } }
        run()
        assertEquals(before, listOf("aligned", "stacked").associateWith { times(it).filterKeys { name -> name.substringAfterLast('.') in setOf("tif", "match") } })
        assertFalse(log().contains("Measuring the brightness"))

        // another stacking method uses the same measurement
        run(config(algorithm = StackAlgorithm.Median))
        assertFalse(log().contains("Measuring the brightness"))
        assertNotEquals(0.0, maxDifference(expected, stackedImage()))
    }

    @Test
    fun `disabled matching does not change the stack and writes no files`() {
        writeHazyHalf()
        run(config { stack = StackConfig(algorithm = StackAlgorithm.Average) })
        val expected = stackedImage()
        val expectedFiles = listOf("aligned", "stacked", "normalized").associateWith { times(it).keys }
        assertTrue(workDir.resolve("astro-process").deleteRecursively())

        run(config { stack.matchFrames = MatchFramesConfig(scale = false, gradient = false) })

        assertIdentical(expected, stackedImage())
        assertEquals(emptyList<File>(), matchFiles())
        assertFalse(workDir.resolve("astro-process/stacked/stack-settings.txt").readText().contains("matchFrames"))

        // with matching there are no additional images
        run()
        assertEquals(10, matchFiles().size)
        assertEquals(expectedFiles, listOf("aligned", "stacked", "normalized").associateWith { times(it).keys.filterNot { name -> name.endsWith(".match") }.toSet() })
        assertNotEquals(0.0, maxDifference(expected, stackedImage()))
    }

    @Test
    fun `enabling matching stacks again also without the settings of the old stack`() {
        writeHazyHalf()
        run(config(scale = false))
        val expected = stackedImage()
        assertTrue(workDir.resolve("astro-process/stacked/stack-settings.txt").delete())
        val aligned = times("aligned").filterKeys { it.endsWith(".tif") }

        run()

        assertNotEquals(0.0, maxDifference(expected, stackedImage()))
        assertEquals(aligned, times("aligned").filterKeys { it.endsWith(".tif") })
    }

    @Test
    fun `only missing and outdated measurements are repeated`() {
        writeHazyHalf()
        run()
        val expected = stackedImage()
        val before = matchFiles().associate { it.name to it.lastModified() }

        assertTrue(workDir.resolve("astro-process/aligned/light_02.match").delete())
        run()
        assertEquals(setOf("light_02.match"), changed(before))
        assertIdentical(expected, stackedImage())

        // the frame is aligned again
        val second = matchFiles().associate { it.name to it.lastModified() }
        assertTrue(workDir.resolve("astro-process/normalized/light_04.tif").delete())
        run()
        assertEquals(setOf("light_04.match"), changed(second))
        assertIdentical(expected, stackedImage())

        // another reference: all frames are measured again
        val third = matchFiles().associate { it.name to it.lastModified() }
        run(config { align.referenceFile = "light_02" })
        assertEquals(third.keys, changed(third))
        assertEquals(1.0, match("light_02").transparency, 1e-6)
    }

    private fun changed(before: Map<String, Long>) =
        matchFiles().filter { it.lastModified() != before[it.name] }.map { it.name }.toSet()

    @Test
    fun `the measurement of a rejected frame is deleted`() {
        writeHazyHalf()
        run()
        assertTrue(workDir.resolve("astro-process/aligned/light_10.match").exists())

        // a limit that only the hazy frames miss
        run(config { align.reject = FrameRejectConfig(enabled = true, minSnrRatio = 0.7) })

        assertFalse(workDir.resolve("astro-process/aligned/light_10.tif").exists())
        assertFalse(workDir.resolve("astro-process/aligned/light_10.match").exists())
    }

    @Test
    fun `a frame with too few stars gets the median scale of its session`() {
        for (index in 1..3) writeFrame("clear/light_$index.tif", seed = index, shift = 2.0 * (index - 1))
        for (index in 1..3) writeFrame("hazy/light_$index.tif", seed = 10 + index, shift = 2.0 * index, haze = 0.4 + 0.1 * index)
        // only a part of the stars is in this frame
        writeFrame("hazy/light_4.tif", seed = 14, shift = 130.0, haze = 0.6)
        val sessions = mutableListOf(SessionConfig(name = "clear", directory = "clear"), SessionConfig(name = "hazy", directory = "hazy"))
        val config = config { this.sessions = sessions; stack.matchFrames.minStars = 35 }

        run(config)

        assertTrue(workDir.resolve("astro-process/aligned/hazy_light_4.tif").exists(), "aligned")
        val estimated = matchFiles().map { it.nameWithoutExtension }.filter { match(it).estimated }
        assertEquals(listOf("hazy_light_4"), estimated)
        assertEquals(match("hazy_light_2").channels.mapValues { it.value.scale }, match("hazy_light_4").channels.mapValues { it.value.scale })
        assertEquals(match("hazy_light_2").transparency, match("hazy_light_4").transparency)
        assertEquals(1, stackedWarnings().size, log())
        assertTrue(stackedWarnings().single().contains("hazy_light_4"))
        assertEquals(7, readStackedMetadata(files("stacked").single { it.extension == "json" }).stackedCount)

        // the estimated scale is reused as long as the session does not change
        val before = matchFiles().associate { it.name to it.lastModified() }
        run(config)
        assertEquals(emptySet<String>(), changed(before))
        assertEquals(1, stackedWarnings().size, "the warning is repeated")

        writeFrame("hazy/light_5.tif", seed = 15, shift = 1.0, haze = 0.75)
        writeFrame("hazy/light_6.tif", seed = 16, shift = 3.0, haze = 0.75)
        run(config)
        assertEquals(setOf("hazy_light_4.match", "hazy_light_5.match", "hazy_light_6.match"), changed(before))
        assertEquals(match("hazy_light_3").transparency, match("hazy_light_4").transparency)
    }

    private fun stackedWarnings() = log().lines().filter { it.contains("WARNING") && it.contains("too few stars") }

    @Test
    fun `a session without measurable frame is stacked with the scale 1`() {
        for (index in 1..3) writeFrame("clear/light_$index.tif", seed = index, shift = 2.0 * (index - 1))
        writeFrame("other/light_1.tif", seed = 14, shift = 130.0, haze = 0.6)
        val sessions = mutableListOf(SessionConfig(name = "clear", directory = "clear"), SessionConfig(name = "other", directory = "other"))

        run(config { this.sessions = sessions; stack.matchFrames.minStars = 35 })

        assertTrue(match("other_light_1").estimated)
        assertEquals(1.0, match("other_light_1").transparency)
        assertTrue(stackedWarnings().single().contains("other_light_1"))
    }

    @Test
    fun `a reference with too few stars disables matching`() {
        writeHazyHalf()
        run(config(scale = false))
        val expected = stackedImage()

        run(config { stack.matchFrames.minStars = 1000 })

        assertIdentical(expected, stackedImage())
        assertTrue(stackedWarnings().single().contains("light_01"), log())
        assertEquals(emptyList<File>(), matchFiles())
    }

    /** The weights of the frames in the log. */
    private fun loggedWeights(): Map<String, Double> =
        Regex("""Weight (\S+)\.tif : (\S+)""").findAll(log()).associate { it.groupValues[1] to it.groupValues[2].toDouble() }

    /** The weights must be transparency^2 / noise^2 with a mean of 1. */
    private fun assertTransparencyWeights() {
        val lines = workDir.resolve("astro-process/aligned/frame-quality.tsv").readLines().map { it.split("\t") }
        val noiseColumn = lines.first().indexOf("noise")
        val raw = lines.drop(1).associate { it[0] to (match(it[0]).transparency / it[noiseColumn].toDouble()).let { snr -> snr * snr } }
        val weights = loggedWeights()
        assertEquals(raw.keys, weights.keys)
        val mean = raw.values.average()
        for ((name, weight) in weights) assertEquals(raw.getValue(name) / mean, weight, 0.002, "weight of $name")
    }

    /** Standard deviation of the pixels without light of a star or the nebula. */
    private fun backgroundNoise(image: Image): Double {
        val background = backgroundLevel(image, Channel.Green)
        val values = mutableListOf<Double>()
        forEachPixel { x, y -> if (scene[x, y, Channel.Green] - sky < 0.0005) values += image[x, y, Channel.Green] - background }
        return sqrt(values.sumOf { it * it } / values.size)
    }

    /** Median ratio of the light of the stars in both images. */
    private fun starBrightness(image: Image, reference: Image, channel: Channel): Double {
        val backgrounds = listOf(image, reference).map { backgroundLevel(it, channel) }
        val ratios = stars.filter { it.peak > 0.1 && it.x > 25 && it.x < width - 25 && it.y > 25 && it.y < height - 25 }.map { star ->
            val (light, referenceLight) = listOf(image, reference).mapIndexed { index, source ->
                var sum = 0.0
                for (y in star.y.toInt() - 4..star.y.toInt() + 4) for (x in star.x.toInt() - 4..star.x.toInt() + 4) {
                    sum += source[x, y, channel] - backgrounds[index]
                }
                sum
            }
            light / referenceLight
        }
        assertTrue(ratios.size >= 10, "${ratios.size} stars")
        return ratios.sorted()[ratios.size / 2]
    }

    @Test
    fun `hazy frames are weighted by their transparency`() {
        for (index in 1..5) writeFrame("light_0$index.tif", seed = index, shift = 2.0 * (index - 1))
        for (index in 6..9) writeFrame("light_0$index.tif", seed = index, shift = 2.0 * (index - 7), haze = 0.4)

        run()
        val equal = stackedImage()
        run(config { stack.weighting = FrameWeighting.Noise })
        val weighted = stackedImage()

        for (channel in COLOR_CHANNELS) assertEquals(1.0, starBrightness(weighted, equal, channel), 0.01, "$channel")
        val equalNoise = backgroundNoise(equal)
        val weightedNoise = backgroundNoise(weighted)
        assertTrue(weightedNoise < 0.85 * equalNoise, "noise $equalNoise with equal and $weightedNoise with noise weights")
        assertTransparencyWeights()
        val weights = loggedWeights()
        assertEquals(0.16, weights.getValue("light_06") / weights.getValue("light_01"), 0.02)
        assertTrue(Regex("""Weight light_06\.tif : \S+ \(transparency 0\.(39|40|41)\d\)""").containsMatchIn(log()), log())
    }

    @Test
    fun `short exposures get a lower weight and the brightness of the reference`() {
        for (index in 1..4) writeFrame("long/light_$index.tif", seed = index, shift = 2.0 * (index - 1))
        for (index in 1..4) writeFrame("short/light_$index.tif", seed = 10 + index, shift = 2.0 * (index - 2), exposure = 1.0 / 3.0)
        val sessions = mutableListOf(SessionConfig(name = "long", directory = "long"), SessionConfig(name = "short", directory = "short"))

        run(config { this.sessions = sessions; stack.weighting = FrameWeighting.Noise })

        val weights = loggedWeights()
        // a third of the light, but also less noise: 1/9 of the signal^2 divided by 1/3 of the noise^2
        for (index in 1..4) assertEquals(1.0 / 3.0, weights.getValue("short_light_$index") / weights.getValue("long_light_$index"), 0.04)
        assertTransparencyWeights()
        val reference = ImageReader.read(workDir.resolve("astro-process/aligned/long_light_1.tif"))
        for (channel in COLOR_CHANNELS) assertEquals(1.0, starBrightness(stackedImage(), reference, channel), 0.02, "$channel")
    }

    @Test
    fun `an estimated transparency is used for the weight`() {
        for (index in 1..3) writeFrame("clear/light_$index.tif", seed = index, shift = 2.0 * (index - 1))
        for (index in 1..3) writeFrame("hazy/light_$index.tif", seed = 10 + index, shift = 2.0 * index, haze = 0.5)
        writeFrame("hazy/light_4.tif", seed = 14, shift = 130.0, haze = 0.5)
        val sessions = mutableListOf(SessionConfig(name = "clear", directory = "clear"), SessionConfig(name = "hazy", directory = "hazy"))

        run(config { this.sessions = sessions; stack.weighting = FrameWeighting.Noise; stack.matchFrames.minStars = 35 })

        assertTrue(match("hazy_light_4").estimated)
        assertTransparencyWeights()
        val weights = loggedWeights()
        assertEquals(0.25, weights.getValue("hazy_light_4") / weights.getValue("clear_light_1"), 0.03)
        assertTrue(Regex("""Weight hazy_light_4\.tif : \S+ \(transparency 0\.\d+, estimated\)""").containsMatchIn(log()), log())
    }

    @Test
    fun `a stack weighted without the transparency is repeated`() {
        writeHazyHalf()
        val noise = config { stack.weighting = FrameWeighting.Noise }
        run(noise)
        val expected = stackedImage()
        val signature = workDir.resolve("astro-process/stacked/stack-settings.txt")
        val lines = signature.readLines()
        assertTrue(lines.contains("weights=transparency"), lines.toString())
        // the metadata is written by every run
        fun stackTimes() = times("stacked").filterKeys { it.endsWith(".tif") }
        val before = stackTimes()
        run(noise)
        assertEquals(before, stackTimes())

        // the signature of the previous version
        signature.writeText(lines.filterNot { it == "weights=transparency" }.joinToString("\n", postfix = "\n"))
        run(noise)

        assertNotEquals(before, stackTimes())
        assertIdentical(expected, stackedImage())

        // these weights do not depend on the transparency
        run(config { stack.weighting = FrameWeighting.Fwhm })
        assertFalse(signature.readText().contains("weights=transparency"))
        assertFalse(log().contains("(transparency"))
    }

    @Test
    fun `without matching the weights do not consider the transparency`() {
        writeHazyHalf()
        run(config(scale = false) { stack.weighting = FrameWeighting.Noise })

        // the noise of all frames is the same
        val weights = loggedWeights()
        assertEquals(10, weights.size)
        for ((name, weight) in weights) assertEquals(1.0, weight, 0.1, name)
        assertFalse(log().contains("(transparency"))
        assertFalse(workDir.resolve("astro-process/stacked/stack-settings.txt").readText().contains("weights="))
    }

    @Test
    fun `invalid settings are reported before anything is processed`() {
        writeFrame("light_01.tif", seed = 1)

        val minStars = assertThrows<IllegalArgumentException> { run(config { stack.matchFrames.minStars = 0 }) }
        assertTrue(minStars.message!!.contains("stack.matchFrames.minStars"), minStars.message)

        assertFalse(workDir.resolve("astro-process/calibrated").exists())
    }

    // Drizzle

    /** Light of the stars and the nebula without the sky, at any position of the reference. */
    private fun sceneLight(channel: Channel, x: Double, y: Double): Double = nebula(x, y) + stars.sumOf { star ->
        val factor = when (channel) { Channel.Red -> star.redToGreen; Channel.Green -> 1.0; else -> star.blueToGreen }
        val distance2 = (x - star.x) * (x - star.x) + (y - star.y) * (y - star.y)
        if (distance2 > 100.0) 0.0 else star.peak * factor * exp(-distance2 / (2.0 * 1.5 * 1.5))
    }

    /** Mean absolute error of a drizzled image on star and nebula pixels, relative to the scene with the gradient of the reference. */
    private fun drizzleError(image: Image, config: DrizzleConfig): Double {
        val border = 25.0
        var sum = 0.0
        var count = 0
        for (channel in COLOR_CHANNELS) {
            val dark = mutableListOf<Double>()
            val bright = mutableListOf<Double>()
            for (outY in 0 until image.height) for (outX in 0 until image.width) {
                val x = (outX - (config.scale - 1.0) / 2.0) / config.scale + if (config.crop.enabled) config.crop.x else 0
                val y = (outY - (config.scale - 1.0) / 2.0) / config.scale + if (config.crop.enabled) config.crop.y else 0
                if (x < border || y < border || x > width - border || y > height - border) continue
                val light = sceneLight(channel, x, y)
                val difference = image[outX, outY, channel] - light - gradient(0.0, x, y)
                if (light < 0.0005) dark += difference else if (light >= 5.0 * noise) bright += difference
            }
            // the background level is arbitrary
            val background = dark.sorted()[dark.size / 2]
            sum += bright.sumOf { abs(it - background) }
            count += bright.size
        }
        assertTrue(count > 5000, "$count pixels")
        return sum / count
    }

    /** Every second frame is hazy, the gradient turns, and the last frames are taken after a meridian flip. */
    private fun writeDrizzleFrames() {
        for (index in 1..8) {
            val path = "light_0$index.tif"
            writeFrame(path, seed = index, shift = 1.7 * (index - 1), haze = if (index % 2 == 0) 0.6 else 1.0, gradientAngle = 20.0 * (index - 1))
            if (index > 5) {
                val image = ImageReader.read(workDir.resolve(path))
                ImageWriter.write(MatrixImage(width, height, image.channels) { channel, rows, cols ->
                    FloatMatrix(rows, cols) { row, col -> image[channel][rows - 1 - row, cols - 1 - col].toFloat() }
                }, workDir.resolve(path))
            }
        }
    }

    private fun drizzleConfig(matched: Boolean, drizzle: DrizzleConfig, configure: ProcessConfig.() -> Unit = {}) = gradientConfig(matched, matched) {
        stack.algorithm = StackAlgorithm.Drizzle
        stack.drizzle = drizzle
        configure()
    }

    @Test
    fun `matching reduces the error of a drizzled stack`() {
        writeDrizzleFrames()
        val crop = DrizzleCropConfig(enabled = true, x = 60, y = 50, width = 200, height = 160)
        val variants = listOf(DrizzleRejection.None, DrizzleRejection.SigmaClip).flatMap { rejection ->
            listOf(1.0, 2.0).map { scale -> DrizzleConfig(scale = scale, rejection = rejection) } + DrizzleConfig(scale = 2.0, rejection = rejection, crop = crop)
        }

        for (drizzle in variants) {
            run(drizzleConfig(matched = false, drizzle))
            val without = drizzleError(stackedImage(), drizzle)
            run(drizzleConfig(matched = true, drizzle))
            val with = drizzleError(stackedImage(), drizzle)

            assertTrue(with < 0.7 * without, "$drizzle: error $without without and $with with matching")
        }
        assertEquals(8, matchFiles().size)
        assertEquals(0.6, match("light_08").transparency, 0.6 * 0.02)
        // the slopes are only used in the orientation of the reference
        val transform = workDir.resolve("astro-process/aligned/light_08.transform").readText()
        assertTrue(transform.startsWith("-0.99") || transform.startsWith("-1.0"), transform)
    }

    @Test
    fun `a drizzled stack in tiles is matched, too`() {
        writeDrizzleFrames()
        val drizzle = DrizzleConfig(scale = 1.0, rejection = DrizzleRejection.SigmaClip)
        run(drizzleConfig(matched = true, drizzle))
        val expected = stackedImage()
        assertTrue(workDir.resolve("astro-process/stacked").deleteRecursively())

        run(drizzleConfig(matched = true, drizzle) { stack.maxDiskSpaceBytes = "5000000" })

        assertTrue(log().contains("tiles x"), log())
        assertEquals(0.0, maxDifference(expected, stackedImage()), 1e-4)
    }

    @Test
    fun `hazy frames of a drizzled stack are weighted by their transparency`() {
        for (index in 1..8) writeFrame("light_0$index.tif", seed = index, shift = 1.7 * (index - 1), haze = if (index % 2 == 0) 0.4 else 1.0)
        val drizzle = DrizzleConfig(scale = 1.0)
        run(drizzleConfig(matched = true, drizzle))
        val equal = stackedImage()

        run(drizzleConfig(matched = true, drizzle) { stack.weighting = FrameWeighting.Noise })

        assertTransparencyWeights()
        val weightedNoise = backgroundNoise(stackedImage())
        assertTrue(weightedNoise < 0.85 * backgroundNoise(equal), "noise ${backgroundNoise(equal)} with equal and $weightedNoise with noise weights")
        for (channel in COLOR_CHANNELS) assertEquals(1.0, starBrightness(stackedImage(), equal, channel), 0.01, "$channel")
    }

    @Test
    fun `disabled matching does not change a drizzled stack`() {
        writeDrizzleFrames()
        val drizzle = DrizzleConfig(scale = 1.0)
        run(drizzleConfig(matched = false, drizzle))

        // the frames as they were normalized
        val frames = files("aligned").filter { it.extension == "tif" }.map { file ->
            val values = file.resolveSibling("${file.nameWithoutExtension}.transform").readLines().filter { it.isNotBlank() }.map { line -> line.trim().split(" ").map { it.toDouble() } }
            ImageReader.read(workDir.resolve("astro-process/normalized/${file.name}")) to DoubleMatrix(3, 3) { row, col -> values[row][col] }
        }
        assertEquals(8, frames.size)
        assertEquals(0.0, maxDifference(drizzle(frames, drizzle), stackedImage()), 1e-4)
        assertEquals(emptyList<File>(), matchFiles())
        assertFalse(workDir.resolve("astro-process/stacked/stack-settings.txt").readText().contains("matchFrames"))
    }
}
