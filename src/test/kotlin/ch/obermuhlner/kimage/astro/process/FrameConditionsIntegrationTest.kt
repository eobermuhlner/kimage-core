package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.astro.quality.FrameWeighting
import ch.obermuhlner.kimage.astro.quality.readFrameMatch
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import nom.tam.fits.Fits
import nom.tam.fits.FitsFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.random.Random
import kotlin.random.asJavaRandom

/** `frame-conditions.tsv` and the summary of the sessions in the log. */
class FrameConditionsIntegrationTest {

    @TempDir
    lateinit var workDir: File

    private val width = 320
    private val height = 260
    private val stars = syntheticStars(50, width, 0.8, 0.7)

    /** Stars at other positions: this frame cannot be aligned. */
    private val otherStars = Random(5).let { random ->
        List(50) { SyntheticStar(random.nextDouble(20.0, 300.0), random.nextDouble(20.0, 240.0), random.nextDouble(0.05, 0.5), 0.8, 0.7) }
    }

    private fun frame(seed: Int, sky: Double, haze: Double = 1.0, scene: List<SyntheticStar> = stars): Image {
        val shift = seed % 5
        val moved = scene.map { SyntheticStar(it.x + shift, it.y - shift, it.peak * haze, it.redToGreen, it.blueToGreen) }
        val light = syntheticStarField(moved, width, height, sky = listOf(sky, sky, sky), saturatedStar = false)
        val random = Random(seed).asJavaRandom()
        return MatrixImage(width, height, light.channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> (light[channel][row, col] + 0.004 * random.nextGaussian()).toFloat() }
        }
    }

    private fun writeTif(path: String, image: Image) {
        val file = workDir.resolve(path)
        file.parentFile.mkdirs()
        ImageWriter.write(image, file)
    }

    private fun writeFits(path: String, image: Image, dateObs: String?) {
        val file = workDir.resolve(path)
        file.parentFile.mkdirs()
        val data = Array(3) { channel -> Array(height) { y -> FloatArray(width) { x -> image[image.channels[channel]][y, x].toFloat() } } }
        val hdu = FitsFactory.hduFactory(data)
        dateObs?.let { hdu.addValue("DATE-OBS", it, "") }
        Fits().use { fits ->
            fits.addHDU(hdu)
            fits.write(file)
        }
    }

    private fun config(configure: ProcessConfig.() -> Unit = {}) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        // never search in the parent directories of the temporary directory
        calibrate = CalibrateConfig(enabled = false, searchParentDirectories = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = true),
        align = AlignConfig(),
        stack = StackConfig(algorithm = StackAlgorithm.Average, weighting = FrameWeighting.Noise, matchFrames = MatchFramesConfig(scale = true)),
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

    private val reportFile: File get() = workDir.resolve("astro-process/aligned/frame-conditions.tsv")

    /** The rows by frame, every row by column. */
    private fun report(): Map<String, Map<String, String>> {
        val lines = reportFile.readLines().map { it.split("\t") }
        val rows = lines.drop(1).map { lines.first().zip(it).toMap() }
        assertEquals(rows.size, rows.map { it["frame"] }.distinct().size, "one row for every frame")
        return rows.associateBy { it.getValue("frame") }
    }

    private fun column(name: String): Map<String, String> = report().mapValues { it.value.getValue(name) }

    private fun stackedFile(): File = workDir.resolve("astro-process/stacked").listFiles()!!.single { it.extension == "tif" && it.name.contains("_stacked_") }

    /** Two nights: n1 has a cloudy frame, n2 a brighter sky, a hazy frame and one of another target. */
    private fun writeTwoNights() {
        for (index in 1..4) writeFits("night1/light_$index.fit", frame(index, sky = 0.08), "2026-12-01T21:0$index:00")
        writeFits("night1/light_5.fit", frame(5, sky = 0.08, haze = 0.2), "2026-12-01T21:05:00.250")
        for (index in 1..3) writeFits("night2/light_$index.fit", frame(10 + index, sky = 0.12), "2026-12-05T22:0$index:00")
        writeFits("night2/light_4.fit", frame(14, sky = 0.13, haze = 0.6), null)
        writeFits("night2/light_5.fit", frame(15, sky = 0.12, scene = otherStars), "2026-12-05T22:05:00")
    }

    private fun twoNights(configure: ProcessConfig.() -> Unit = {}) = config {
        format.inputImageExtension = "fit"
        sessions = mutableListOf(SessionConfig(name = "n1", directory = "night1"), SessionConfig(name = "n2", directory = "night2"))
        configure()
    }

    @Test
    fun `report of two nights with a rejected, a hazy and an unalignable frame`() {
        writeTwoNights()

        run(twoNights())

        val names = (1..5).map { "n1_light_$it" } + (1..5).map { "n2_light_$it" }
        assertEquals(names, report().keys.toList())
        assertEquals(names.associateWith { it.substring(0, 2) }, column("session"))
        val status = names.associateWith { "aligned" } + mapOf("n1_light_1" to "reference", "n1_light_5" to "rejected", "n2_light_5" to "failed")
        assertEquals(status, column("status"))
        val reasons = column("reason")
        assertTrue(reasons.getValue("n1_light_5").startsWith("SNR"), reasons.toString())
        assertTrue(reasons.getValue("n2_light_5").isNotBlank(), reasons.toString())
        assertEquals(setOf("n1_light_5", "n2_light_5"), reasons.filterValues { it.isNotEmpty() }.keys)

        assertEquals("2026-12-01T21:05:00.250", column("observationTime")["n1_light_5"])
        assertEquals("2026-12-05T22:01:00", column("observationTime")["n2_light_1"])
        assertEquals("", column("observationTime")["n2_light_4"])

        // measured before the background was normalized
        for ((name, background) in column("background")) {
            val expected = if (name == "n2_light_4") 0.13 else if (name.startsWith("n1")) 0.08 else 0.12
            assertEquals(expected, background.toDouble(), 0.001, name)
        }
        for (name in names) {
            val row = report().getValue(name)
            assertEquals(0.004, row.getValue("noise").toDouble(), 0.0005, name)
            assertTrue(listOf("fwhm", "roundness", "starCount", "snr").all { row.getValue(it).toDouble() > 0.0 }, "$row")
        }

        val transparency = column("transparency")
        assertEquals(0.6, transparency.getValue("n2_light_4").toDouble(), 0.6 * 0.02)
        assertEquals("1.000", transparency["n1_light_1"])
        assertEquals(setOf("n1_light_5", "n2_light_5"), transparency.filterValues { it.isEmpty() }.keys)

        assertWeightsOfStack()
        assertEquals(setOf("n1_light_5", "n2_light_5"), column("weight").filterValues { it.isEmpty() }.keys)

        val summary = log().lines().filter { it.contains("Session n") }
        assertEquals(2, summary.size, summary.toString())
        assertTrue(summary[0].contains("Session n1: 4 of 5 frames used, 1 rejected, 0 not aligned, median transparency "), summary[0])
        assertTrue(summary[1].contains("Session n2: 4 of 5 frames used, 0 rejected, 1 not aligned, median transparency "), summary[1])
        val shares = summary.map { Regex("""([0-9.]+)% of the total weight""").find(it)!!.groupValues[1].toDouble() }
        assertEquals(100.0, shares.sum(), 0.5)
        val weights = column("weight").filterValues { it.isNotEmpty() }.mapValues { it.value.toDouble() }
        assertEquals(100.0 * weights.filterKeys { it.startsWith("n1") }.values.sum() / weights.values.sum(), shares[0], 0.1)
    }

    /** The average of the corrected aligned frames with the weights of the report must be the stack. */
    private fun assertWeightsOfStack() {
        val weights = column("weight").filterValues { it.isNotEmpty() }.mapValues { it.value.toDouble() }
        val aligned = workDir.resolve("astro-process/aligned")
        val frames = weights.map { (name, weight) ->
            val match = aligned.resolve("$name.match").let { readFrameMatch(it, it.readLines().first())!! }
            match.applyToAligned(ImageReader.read(aligned.resolve("$name.tif"))) to weight
        }
        val stack = ImageReader.read(stackedFile())
        var largest = 0.0
        for (channel in stack.channels) for (y in 30 until height - 30) for (x in 30 until width - 30) {
            val expected = frames.sumOf { (image, weight) -> weight * image[x, y, channel] } / frames.sumOf { it.second }
            largest = maxOf(largest, abs(expected - stack[x, y, channel]))
        }
        assertTrue(largest < 5e-5, "difference $largest")
    }

    @Test
    fun `a run without changes writes the same report`() {
        writeTwoNights()
        run(twoNights())
        val expected = reportFile.readText()
        val stackTime = stackedFile().lastModified()

        run(twoNights())
        assertEquals(expected, reportFile.readText())

        // also if the report was deleted, without stacking again
        assertTrue(reportFile.delete())
        run(twoNights())
        assertEquals(expected, reportFile.readText())
        assertEquals(stackTime, stackedFile().lastModified())
        assertTrue(log().contains("Analyzing star quality of 0 frames"), log())
        assertEquals(2, log().lines().count { it.contains("% of the total weight") })
    }

    private fun writeSession() {
        for (index in 1..4) writeTif("light_$index.tif", frame(index, sky = 0.06 + 0.02 * index, haze = if (index == 4) 0.7 else 1.0))
    }

    @Test
    fun `report without sessions and without matching`() {
        writeSession()

        run(config { stack.matchFrames.scale = false })

        assertEquals(List(4) { "" }, column("session").values.toList())
        assertEquals(List(4) { "" }, column("observationTime").values.toList())
        assertEquals(List(4) { "" }, column("transparency").values.toList())
        assertTrue(column("weight").values.all { it.toDouble() > 0.0 })
        val summary = log().lines().single { it.contains("All frames:") }
        assertTrue(summary.endsWith("All frames: 4 of 4 frames used, 0 rejected, 0 not aligned, 100.0% of the total weight"), summary)

        // the background was not measured by the previous version: only this is repeated
        val cache = workDir.resolve("astro-process/aligned/frame-quality.tsv")
        val expected = reportFile.readText()
        cache.writeText(cache.readLines().joinToString("") { it.substringBeforeLast("\t") + "\n" })
        run(config { stack.matchFrames.scale = false })
        assertEquals(expected, reportFile.readText())
        assertTrue(log().contains("Analyzing star quality of 0 frames"), log())
    }

    @Test
    fun `frames are not analyzed only for the report`() {
        writeSession()

        run(config { align.reject.enabled = false; stack.weighting = FrameWeighting.None })

        assertFalse(workDir.resolve("astro-process/aligned/frame-quality.tsv").exists())
        for (name in listOf("background", "noise", "fwhm", "roundness", "starCount", "snr")) assertEquals(List(4) { "" }, column(name).values.toList(), name)
        // all frames have the same weight
        assertEquals(List(4) { "1.0000" }, column("weight").values.toList())
        assertEquals(0.7, column("transparency").getValue("light_4").toDouble(), 0.7 * 0.02)
    }

    @Test
    fun `quick mode only reports the processed frames`() {
        writeSession()

        run(config { quick = true; quickCount = 3 })

        assertEquals(listOf("light_1", "light_2", "light_3"), report().keys.toList())
    }

    @Test
    fun `an estimated transparency is marked`() {
        writeSession()
        // only a part of the stars is in this frame
        writeTif("light_5.tif", frame(5, sky = 0.08, scene = stars.map { SyntheticStar(it.x + 130, it.y, it.peak, it.redToGreen, it.blueToGreen) }))

        run(config { align.reject.enabled = false; stack.matchFrames.minStars = 35 })

        assertEquals("aligned", column("status")["light_5"])
        assertTrue(column("transparency").getValue("light_5").endsWith(" (estimated)"), column("transparency").toString())
        assertEquals(1, column("transparency").values.count { it.contains("estimated") })
    }

    @Test
    fun `without a stack there are no weights`() {
        writeSession()

        run(config { stack.perFrame = true })

        assertEquals(List(4) { "" }, column("weight").values.toList())
        assertEquals(List(4) { "" }, column("transparency").values.toList())
        assertEquals(0.08, column("background").getValue("light_1").toDouble(), 0.001)
        assertTrue(log().contains("All frames: 4 of 4 frames used, 0 rejected, 0 not aligned"))
    }
}
