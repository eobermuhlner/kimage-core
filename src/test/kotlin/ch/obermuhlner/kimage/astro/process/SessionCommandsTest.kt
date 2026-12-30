package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.util.Log
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.GZIPInputStream

/** The `stars` and `archive` commands, quick mode and a pinned reference frame with several nights. */
class SessionCommandsTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")

    private val width = 320
    private val height = 260
    private val stars = syntheticStars(50, width, 0.8, 0.7)

    private val night1 = SessionConfig(name = "n1", directory = "night1")
    private val night2 = SessionConfig(name = "n2", directory = "night2")

    private fun writeLight(path: String, shift: Double = 0.0) {
        val moved = stars.map { SyntheticStar(it.x + shift, it.y - shift / 2, it.peak, it.redToGreen, it.blueToGreen) }
        val file = workDir.resolve(path)
        file.parentFile.mkdirs()
        ImageWriter.write(syntheticStarField(moved, width, height, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false, noise = 0.001), file)
    }

    private fun config(vararg sessions: SessionConfig, configure: ProcessConfig.() -> Unit = {}) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        sessions = mutableListOf(*sessions),
        calibrate = CalibrateConfig(enabled = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputImageExtensions = mutableListOf("tif")),
    ).apply(configure)

    private fun process(config: ProcessConfig) = AstroProcess(config).also { it.workingDirectory = workDir }

    private fun names(directory: String): List<String> =
        workDir.resolve("astro-process/$directory").listFiles { f -> f.extension == "tif" }.orEmpty().map { it.nameWithoutExtension }.sorted()

    private fun starsLog(config: ProcessConfig): List<String> {
        val logs = tempDir.resolve("logs")
        Log.withFile(logs) { process(config).imageAnalysis() }
        return logs.listFiles()!!.single().readLines()
    }

    // stars

    @Test
    fun `stars lists every frame of all sessions once with its session`() {
        writeLight("night1/light_0001.tif")
        writeLight("night1/light_0002.tif", 2.0)
        writeLight("night2/light_0001.tif", 3.0)

        val log = starsLog(config(night1, night2))

        val lines = log.filter { it.contains("FWHM") }
        assertEquals(3, lines.size, log.joinToString("\n"))
        for ((name, session) in listOf("n1_light_0001" to "n1", "n1_light_0002" to "n1", "n2_light_0001" to "n2")) {
            val line = lines.single { it.contains(name) }
            assertTrue(line.contains("session $session"), line)
        }
        val best = log.single { it.contains("Best reference frame") }
        assertTrue(Regex("n[12]_light_000[12]").containsMatchIn(best), best)
    }

    @Test
    fun `stars shows no session without sessions`() {
        writeLight("light_0001.tif")
        writeLight("light_0002.tif", 2.0)

        val log = starsLog(config().apply { sessions = null })

        assertEquals(2, log.count { it.contains("FWHM") })
        assertFalse(log.any { it.contains("session") }, log.joinToString("\n"))
    }

    // quick

    @Test
    fun `quick mode takes quickCount frames of every session`() {
        for (index in 1..3) {
            writeLight("night1/light_000$index.tif", 1.0 * index)
            writeLight("night2/light_000$index.tif", 1.5 * index)
        }

        process(config(night1, night2) {
            quick = true
            quickCount = 2
        }).processAstro()

        assertEquals(listOf("n1_light_0001", "n1_light_0002", "n2_light_0001", "n2_light_0002"), names("aligned"))
        assertEquals(4, readStackedMetadata(workDir.resolve("astro-process/stacked/light_0001_stacked_4.json")).frames.size)
    }

    // align.referenceFile

    private fun writeReferenceFrames() {
        writeLight("night1/light_0001.tif")
        writeLight("night1/light_0002.tif", 2.0)
        writeLight("night2/light_0001.tif", 3.0)
        writeLight("night2/light_0007.tif", 4.0)
    }

    private fun referenceOf(referenceFile: String): String {
        process(config(night1, night2) { align.referenceFile = referenceFile }).processAstro()
        return workDir.resolve("astro-process/aligned/reference.txt").readLines()[1]
    }

    @Test
    fun `the reference file can be the prefixed name or an unambiguous original name`() {
        writeReferenceFrames()

        assertEquals("n2_light_0001", referenceOf("n2_light_0001"))
        assertEquals("n1_light_0002", referenceOf("n1_light_0002.tif"))
        assertEquals("n2_light_0007", referenceOf("light_0007"))
        assertEquals("n1_light_0002", referenceOf("light_0002.tif"))
    }

    @Test
    fun `an ambiguous or unknown reference file fails before anything is calibrated`() {
        writeReferenceFrames()

        val ambiguous = assertThrows<IllegalArgumentException> { referenceOf("light_0001.tif") }.message!!
        assertTrue(ambiguous.contains("light_0001.tif"), ambiguous)
        assertTrue(ambiguous.contains("n1_light_0001, n2_light_0001"), ambiguous)
        assertFalse(ambiguous.contains("light_0007"), ambiguous)

        val unknown = assertThrows<IllegalArgumentException> { referenceOf("light_0099") }.message!!
        assertTrue(unknown.contains("light_0099") && unknown.contains("n2_light_0007"), unknown)
        assertEquals(emptyList<String>(), names("calibrated"))
    }

    @Test
    fun `a reference file that quick mode leaves out fails with the available frames`() {
        writeReferenceFrames()

        val message = assertThrows<IllegalArgumentException> {
            process(config(night1, night2) {
                quick = true
                quickCount = 1
                align.referenceFile = "light_0007"
            }).processAstro()
        }.message!!

        assertTrue(message.contains("quick"), message)
        assertTrue(message.contains("n1_light_0001, n2_light_0001"), message)
    }

    // archive

    private fun write(path: String, size: Int = 5000): File {
        val file = tempDir.resolve(path)
        file.parentFile.mkdirs()
        val seed = path.hashCode()
        file.writeBytes(ByteArray(size) { ((it + seed) % 7).toByte() })
        return file
    }

    private val calibrationDirectories = listOf("bias", "dark", "flat", "darkflat")

    /** One light and one frame of every calibration type. */
    private fun writeNight(directory: String): List<File> =
        listOf(write("$directory/light.fit")) + calibrationDirectories.map { write("$directory/$it/$it.fits") }

    private fun writeFinishedTarget() {
        write("target/astro-process/calibrated/n1_light.fit")
        write("target/astro-process/aligned/n1_light.fit")
        write("target/astro-process/stacked/s.fit")
        write("target/astro-process/output/o.tif")
    }

    // no search in the parent directories of the temporary directory
    private fun archiveConfig(vararg sessions: SessionConfig, configure: ProcessConfig.() -> Unit = {}) = ProcessConfig(
        sessions = mutableListOf(*sessions),
        calibrate = CalibrateConfig(searchParentDirectories = false),
    ).apply(configure)

    private fun archive(config: ProcessConfig, options: ArchiveOptions = ArchiveOptions()): String {
        val plan = planArchive(config, workDir, options)
        val before = snapshot()
        val dry = dryRunArchive(plan)
        assertEquals(before, snapshot(), "dry run")
        val result = executeArchive(plan)
        assertTrue(result.failures.isEmpty())
        val report = formatArchiveReport(result, false)
        assertEquals(formatArchiveReport(dry, true).map { it.replace("would free", "freed") }, report)
        return report.joinToString("\n")
    }

    private fun snapshot(directory: File = tempDir): Map<String, List<Byte>> =
        directory.walkTopDown().filter { it.isFile }.associate { it.relativeTo(directory).invariantSeparatorsPath to it.readBytes().toList() }

    private fun assertCompressed(original: File, content: ByteArray) {
        assertFalse(original.exists(), "$original")
        assertArrayEquals(content, GZIPInputStream(File(original.path + ".gz").inputStream()).use { it.readBytes() }, "$original")
    }

    /** Every original exists unchanged or as a compressed copy with identical content. */
    private fun assertNothingLost(originals: Map<File, ByteArray>) {
        for ((file, content) in originals) {
            if (file.exists()) assertArrayEquals(content, file.readBytes(), "$file") else assertCompressed(file, content)
        }
    }

    private fun contents(files: List<File>) = files.associateWith { it.readBytes() }

    @Test
    fun `archive compresses the frames of all sessions inside the working directory`() {
        val originals = contents(writeNight("target/night1") + writeNight("target/night2"))
        writeFinishedTarget()

        val report = archive(archiveConfig(night1, night2))

        for ((file, content) in originals) assertCompressed(file, content)
        assertFalse(workDir.resolve("astro-process/calibrated").exists())
        assertFalse(workDir.resolve("astro-process/aligned").exists())
        assertTrue(workDir.resolve("astro-process/stacked/s.fit").exists())
        assertFalse(report.contains("SKIPPED"), report)
    }

    @Test
    fun `archive uses the input and calibration directories of the session`() {
        val originals = contents(listOf(
            write("target/night1/lights/light.fit"),
            write("target/night2/lights/light.fit"),
            write("target/night2/flat-2/f.fit"),
            write("target/flat/f.fit"),
            // found in a parent directory of the session
            write("target/shared-test-dark/d.fit"),
        ))
        val unused = write("target/night2/dark/other.fit")
        val override = SessionCalibrateConfig(flatDirectory = "flat-2", darkDirectory = "shared-test-dark")

        archive(archiveConfig(night1, night2.copy(calibrate = override)) {
            format.inputDirectory = "lights"
            calibrate = CalibrateConfig(biasDirectory = "missing-test-bias", darkDirectory = "missing-test-dark", darkflatDirectory = "missing-test-darkflat")
        })

        for ((file, content) in originals) assertCompressed(file, content)
        assertTrue(unused.exists())
    }

    @Test
    fun `archive does not touch a session outside the working directory and names it`() {
        val inside = contents(writeNight("target/night1"))
        writeNight("elsewhere/night2")
        writeFinishedTarget()
        val outside = tempDir.resolve("elsewhere")
        val before = snapshot(outside)

        for (directory in listOf("../elsewhere/night2", outside.resolve("night2").absolutePath)) {
            val report = archive(archiveConfig(night1, night2.copy(directory = directory)))

            assertEquals(before, snapshot(outside))
            for (path in listOf("night2") + calibrationDirectories.map { "night2/$it" }) {
                assertTrue(report.lines().any { it.startsWith("SKIPPED") && it.contains(outside.resolve(path).canonicalPath) }, report)
            }
        }
        for ((file, content) in inside) assertCompressed(file, content)
    }

    @Test
    fun `archive never deletes original frames if an output directory is the same directory`() {
        val lights = listOf("target/night1/light.fit", "target/night2/light.fit", "target/night2/light.png", "target/night2/flat/old.fit.gz", "target/night2/flat/sub/f.fit")
        // also outputs directly at, above and below the directories of a session
        for (output in listOf("night2", "night2/flat", "night2/flat/sub", "night2/lights/..", workDir.resolve("night2").absolutePath)) {
            for (options in listOf(ArchiveOptions(), ArchiveOptions(force = true), ArchiveOptions(originals = false))) {
                workDir.deleteRecursively()
                val originals = contents(lights.map { write(it) } + writeNight("target/night2"))
                writeFinishedTarget()

                val report = archive(archiveConfig(night1, night2) {
                    calibrate.calibratedOutputDirectory = output
                    normalizeBackground.outputDirectory = output
                    align.alignedOutputDirectory = output
                }, options)

                assertNothingLost(originals)
                val directory = workDir.resolve(output).canonicalPath
                assertTrue(report.lines().any { it.startsWith("SKIPPED") && it.contains(directory) }, report)
            }
        }
    }

    @Test
    fun `archive never deletes original frames below an output directory`() {
        val originals = contents(writeNight("target/nights/1") + writeNight("target/nights/2"))
        writeFinishedTarget()

        archive(archiveConfig(night1.copy(directory = "nights/1"), night2.copy(directory = "nights/2")) {
            align.alignedOutputDirectory = "nights"
        }, ArchiveOptions(originals = false))

        assertTrue(originals.keys.all { it.exists() })
        assertNothingLost(originals)
    }

    @Test
    fun `archive never deletes original frames without sessions`() {
        val originals = contents(writeNight("target"))
        writeFinishedTarget()

        archive(archiveConfig {
            sessions = null
            align.alignedOutputDirectory = "flat"
        }, ArchiveOptions(originals = false))

        assertNothingLost(originals)
        assertFalse(workDir.resolve("astro-process/calibrated").exists())
    }

    @Test
    fun `archive deletes the intermediates of a session in the working directory itself`() {
        val originals = contents(writeNight("target") + writeNight("target/night2"))
        writeFinishedTarget()

        archive(archiveConfig(night1.copy(directory = "."), night2))

        for ((file, content) in originals) assertCompressed(file, content)
        assertFalse(workDir.resolve("astro-process/calibrated").exists())
        assertFalse(workDir.resolve("astro-process/aligned").exists())
    }
}
