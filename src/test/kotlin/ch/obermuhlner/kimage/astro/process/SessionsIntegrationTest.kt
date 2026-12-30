package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.RadialVignette
import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** Several nights with their own calibration frames are stacked into one image. */
class SessionsIntegrationTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")

    private val width = 320
    private val height = 260
    private val sky = 0.1
    private val stars = syntheticStars(50, width, 0.8, 0.7)

    // the optics of the two nights
    private val strong = RadialVignette(0.5, 0.5, -0.5, 0.0)
    private val weak = RadialVignette(0.5, 0.5, -0.1, 0.0)

    private fun write(path: String, image: Image) {
        val file = tempDir.resolve(path)
        file.parentFile.mkdirs()
        ImageWriter.write(image, file)
    }

    private fun darkened(image: Image, optics: RadialVignette?): Image =
        MatrixImage(width, height, image.channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col ->
                (image[channel][row, col] * (optics?.factor(col, row, width, height) ?: 1.0)).toFloat()
            }
        }

    private fun writeLight(path: String, optics: RadialVignette?, shift: Double = 0.0, rotated: Boolean = false) {
        val moved = stars.map { SyntheticStar(it.x + shift, it.y - shift / 2, it.peak, it.redToGreen, it.blueToGreen) }
        val scene = syntheticStarField(moved, width, height, sky = listOf(sky, sky, sky), saturatedStar = false, noise = 0.001)
        val oriented = if (!rotated) scene else MatrixImage(width, height, scene.channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col -> scene[channel][rows - 1 - row, cols - 1 - col].toFloat() }
        }
        write(path, darkened(oriented, optics))
    }

    private fun writeFlat(path: String, optics: RadialVignette) {
        val white = MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols ->
            FloatMatrix(rows, cols) { _, _ -> 0.7f }
        }
        write(path, darkened(white, optics))
    }

    /** Two nights with different flats and equal file names. */
    private fun writeTwoNights(rotateSecond: Boolean = false) {
        for (index in 1..2) {
            writeLight("target/night1/light_000$index.tif", strong, shift = 2.0 * (index - 1))
            writeLight("target/night2/light_000$index.tif", weak, shift = 2.0 * index, rotated = rotateSecond)
        }
        writeFlat("target/night1/flat/flat1.tif", strong)
        writeFlat("target/night2/flat/flat1.tif", weak)
    }

    private val night1 = SessionConfig(name = "n1", directory = "night1")
    private val night2 = SessionConfig(name = "n2", directory = "night2")

    private fun config(vararg sessions: SessionConfig, configure: ProcessConfig.() -> Unit = {}) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        sessions = mutableListOf(*sessions),
        // never search in the parent directories of the temporary directory
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(referenceFile = "n1_light_0001", reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "{firstInput}_{stackedCount}_{calibration}", outputImageExtensions = mutableListOf("tif")),
    ).apply(configure)

    private fun run(config: ProcessConfig, configureProcess: (AstroProcess) -> Unit = {}) {
        Thread.sleep(50) // a rewritten file gets a different modification time
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        configureProcess(process)
        process.processAstro()
    }

    private fun files(directory: String, extension: String = "tif"): List<File> =
        workDir.resolve("astro-process/$directory").listFiles { f -> f.extension == extension }.orEmpty().sorted()

    private fun names(directory: String) = files(directory).map { it.nameWithoutExtension }

    private fun times(directory: String): Map<String, Long> = files(directory).associate { it.nameWithoutExtension to it.lastModified() }

    private fun stackedImage(count: Int): Image = ImageReader.read(workDir.resolve("astro-process/stacked/light_0001_stacked_$count.tif"))

    private fun median(image: Image, centerX: Int, centerY: Int): Double {
        val values = mutableListOf<Double>()
        for (y in centerY - 10..centerY + 10) {
            for (x in centerX - 10..centerX + 10) values += image[x, y, Channel.Green]
        }
        return values.sorted()[values.size / 2]
    }

    /** The largest deviation from 1 of the background in the corners relative to the center. */
    private fun cornerDeviation(image: Image): Double {
        val center = median(image, width / 2, height / 2)
        // the borders of shifted frames are not covered by all frames
        return listOf(20 to 20, width - 21 to 20, 20 to height - 21, width - 21 to height - 21)
            .maxOf { (x, y) -> abs(median(image, x, y) / center - 1.0) }
    }

    private fun log(): String = workDir.resolve("astro-process/logs").listFiles()!!.joinToString("") { it.readText() }

    @Test
    fun `every session is calibrated with its own flat`() {
        writeTwoNights()

        run(config(night1, night2))

        val deviation = cornerDeviation(stackedImage(4))
        assertTrue(deviation < 0.01, "deviation $deviation")
    }

    @Test
    fun `swapped flats leave a vignette`() {
        writeTwoNights()
        writeFlat("target/night1/flat/flat1.tif", weak)
        writeFlat("target/night2/flat/flat1.tif", strong)

        run(config(night1, night2))

        val deviation = cornerDeviation(stackedImage(4))
        assertTrue(deviation > 0.01, "deviation $deviation")
    }

    @Test
    fun `frames with the same name are kept apart`() {
        writeTwoNights()

        run(config(night1, night2))

        val expected = listOf("n1_light_0001", "n1_light_0002", "n2_light_0001", "n2_light_0002")
        assertEquals(expected, names("calibrated"))
        assertEquals(expected, names("normalized"))
        assertEquals(expected, names("aligned"))
        val metadata = readStackedMetadata(workDir.resolve("astro-process/stacked/light_0001_stacked_4.json"))
        assertEquals(expected, metadata.frames)
        assertEquals(4, metadata.inputCount)
        // tokens keep using the original name of the first frame
        assertEquals("light_0001", metadata.tokens["firstInput"])
        assertEquals(listOf("light_0001_4_flat"), names("output"))
    }

    @Test
    fun `the file name tokens use the original name`() {
        writeTwoNights()

        run(config(night1, night2) {
            format.filenameTokens = FilenameTokensConfig(enabled = true, names = mutableListOf("targetType", "sequenceNumber"))
            output.outputName = "{targetType}-{sequenceNumber}"
        })

        assertEquals(listOf("light-0001"), names("output"))
    }

    @Test
    fun `a file name token named calibration is not replaced by the used calibration frames`() {
        writeTwoNights()

        run(config(night1, night2) {
            format.filenameTokens = FilenameTokensConfig(enabled = true, names = mutableListOf("targetType", "calibration"))
            output.outputName = "{targetType}-{calibration}"
        })

        assertEquals(listOf("light-0001"), names("output"))
    }

    @Test
    fun `a session rotated by 180 degrees is aligned`() {
        writeTwoNights(rotateSecond = true)

        run(config(night1, night2))

        assertEquals(4, names("aligned").size, log())
        val stacked = stackedImage(4)
        val reference = ImageReader.read(workDir.resolve("astro-process/aligned/n1_light_0001.tif"))
        for (star in stars) {
            val expected = centroid(reference, star)
            val actual = centroid(stacked, star)
            val distance = hypot(actual.x - expected.x, actual.y - expected.y)
            assertTrue(distance < 1.0, "star at ${star.x}, ${star.y} is $distance pixels away")
            assertTrue(hypot(actual.x - star.x, actual.y - star.y) < 1.0, "star at ${star.x}, ${star.y}")
            // the stars of both nights coincide, otherwise the peak is about half as high
            assertTrue(actual.peak > 0.85 * expected.peak, "star at ${star.x}, ${star.y}: ${actual.peak} instead of ${expected.peak}")
        }
    }

    private class Centroid(val x: Double, val y: Double, val peak: Double)

    private fun centroid(image: Image, star: SyntheticStar): Centroid {
        val background = median(image, star.x.toInt(), star.y.toInt())
        var sum = 0.0
        var sumX = 0.0
        var sumY = 0.0
        var peak = 0.0
        for (y in star.y.toInt() - 5..star.y.toInt() + 6) {
            for (x in star.x.toInt() - 5..star.x.toInt() + 6) {
                val value = image[x, y, Channel.Green] - background
                peak = maxOf(peak, value)
                if (value < 0.01) continue
                sum += value
                sumX += value * x
                sumY += value * y
            }
        }
        assertTrue(sum > 0.0, "no star at ${star.x}, ${star.y}")
        return Centroid(sumX / sum, sumY / sum, peak)
    }

    @Test
    fun `a session can use the vignette instead of a flat`() {
        writeTwoNights()
        assertTrue(workDir.resolve("night2/flat").deleteRecursively())
        val override = SessionCalibrateConfig(vignette = VignetteConfig(enabled = true, quadratic = weak.quadratic))

        run(config(night1, night2.copy(calibrate = override)))

        val deviation = cornerDeviation(stackedImage(4))
        assertTrue(deviation < 0.01, "deviation $deviation")
        for (name in names("calibrated")) {
            val frameDeviation = cornerDeviation(ImageReader.read(workDir.resolve("astro-process/calibrated/$name.tif")))
            assertTrue(frameDeviation < 0.01, "deviation of $name: $frameDeviation")
        }
        // the calibration token contains what any session uses
        assertEquals(listOf("light_0001_4_flat,vignette"), names("output"))
    }

    @Test
    fun `unset values of a session come from the top level`() {
        writeTwoNights()

        run(config(night1, night2.copy(calibrate = SessionCalibrateConfig(blackLevel = 0.03))) {
            calibrate.blackLevel = 0.02
            calibrate.pedestal = 0.0
            calibrate.flatDirectory = "no-flat"
        })

        fun center(name: String) = median(ImageReader.read(workDir.resolve("astro-process/calibrated/$name.tif")), width / 2, height / 2)
        assertEquals(sky - 0.02, center("n1_light_0001"), 0.001)
        assertEquals(sky - 0.03, center("n2_light_0001"), 0.001)
    }

    @Test
    fun `calibration frames in the parent directory of a session are found`() {
        writeTwoNights()
        // unusual names, so that no directory above the temporary directory is found
        workDir.resolve("night1/flat").deleteRecursively()
        workDir.resolve("night2/flat").deleteRecursively()
        writeFlat("target/shared-test-flat/flat1.tif", strong)
        writeFlat("elsewhere/shared-test-flat/flat1.tif", weak)
        writeLight("elsewhere/night3/light_0001.tif", weak)
        val relative = night2.copy(name = "relative", directory = "../elsewhere/night3")
        val absolute = night2.copy(name = "absolute", directory = tempDir.resolve("elsewhere/night3").absolutePath)

        run(config(night1, relative, absolute) {
            calibrate = CalibrateConfig(
                searchParentDirectories = true,
                biasDirectory = "missing-test-bias", darkDirectory = "missing-test-dark",
                darkflatDirectory = "missing-test-darkflat", flatDirectory = "shared-test-flat",
            )
        })

        assertEquals(listOf("absolute_light_0001", "n1_light_0001", "n1_light_0002", "relative_light_0001"), names("calibrated"))
        for (name in names("calibrated")) {
            val deviation = cornerDeviation(ImageReader.read(workDir.resolve("astro-process/calibrated/$name.tif")))
            assertTrue(deviation < 0.01, "deviation of $name: $deviation")
        }
    }

    @Test
    fun `invalid sessions stop the run before anything is calibrated`() {
        writeTwoNights()
        workDir.resolve("empty").mkdirs()
        fun assertFails(expected: String, vararg sessions: SessionConfig) {
            val message = assertThrows<RuntimeException> { run(config(*sessions)) }.message!!
            assertTrue(message.contains(expected), message)
            assertEquals(emptyList<String>(), names("calibrated"))
            assertFalse(workDir.resolve("night1/flat/master_flat_bayer.tif").exists())
        }

        assertFails("'n3'", night1, SessionConfig("n3", "missing"))
        assertFails("'n3'", night1, SessionConfig("n3", "empty"))
        assertFails("'n/2'", night1, night2.copy(name = "n/2"))
        assertFails("'n1'", night1, night2.copy(name = "n1"))
        assertFails("'n2'", night1, night2.copy(calibrate = SessionCalibrateConfig(blackLevel = 1.5)))
        assertFails("'n2'", night1, night2.copy(calibrate = SessionCalibrateConfig(vignette = VignetteConfig(enabled = true))))
    }

    @Test
    fun `adding a session leaves the frames of the first session untouched`() {
        writeTwoNights()
        run(config(night1))
        val stages = listOf("calibrated", "normalized", "aligned")
        val before = stages.associateWith { times(it) }
        assertEquals(2, before.getValue("aligned").size)

        run(config(night1, night2))

        for (stage in stages) {
            val after = times(stage)
            assertEquals(4, after.size, stage)
            assertEquals(before.getValue(stage), after.filterKeys { it.startsWith("n1_") }, stage)
        }
        assertTrue(cornerDeviation(stackedImage(4)) < 0.01)
    }

    @Test
    fun `a new master frame affects only the frames of its session`() {
        writeTwoNights()
        run(config(night1, night2))
        val stages = listOf("calibrated", "normalized", "aligned")
        val before = stages.associateWith { times(it) }

        assertTrue(workDir.resolve("night2/flat/master_flat_bayer.tif").delete())
        run(config(night1, night2))

        for (stage in stages) {
            val after = times(stage)
            val changed = after.keys.filter { after[it] != before.getValue(stage)[it] }
            assertEquals(listOf("n2_light_0001", "n2_light_0002"), changed, stage)
        }
    }

    @Test
    fun `the original file of the reference frame is plate solved`() {
        writeTwoNights()
        val solved = mutableListOf<File>()
        val solver = object : PlateSolver {
            override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? {
                solved += inputFile
                return null
            }
        }

        run(config(night1, night2) {
            align.referenceFile = "n2_light_0002"
            target = TargetConfig(ra = 83.82, dec = -5.39)
            platesolve = PlatesolveConfig(enabled = true)
        }) { it.plateSolverFactory = { solver } }

        assertEquals(listOf(workDir.resolve("night2/light_0002.tif").canonicalFile), solved.map { it.canonicalFile })
    }
}
