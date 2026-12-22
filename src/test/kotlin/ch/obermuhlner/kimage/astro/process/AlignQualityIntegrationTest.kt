package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.io.File

/** The alignment must reject frames that do not match the reference and report what it did. */
class AlignQualityIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun config(minMatchFraction: Double = AlignConfig().minMatchFraction) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(minMatchFraction = minMatchFraction, reject = FrameRejectConfig(enabled = false), autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = false),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
    )

    private fun run(config: ProcessConfig = config()): String {
        Thread.sleep(1100) // the log file name has a resolution of one second
        val before = logFiles().toSet()
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()
        return (logFiles().toSet() - before).single().readText()
    }

    private fun logFiles(): List<File> = (testDir.resolve("astro-process/logs").listFiles() ?: emptyArray()).filter { it.extension == "log" }.sortedBy { it.name }

    private fun aligned() = testDir.resolve("astro-process/aligned")

    private fun alignedNames() = aligned().listFiles { f -> f.extension == "tif" }!!.map { it.nameWithoutExtension }.sorted()

    private fun report(): List<Map<String, String>> {
        val lines = aligned().resolve("alignment-report.tsv").readLines().filter { it.isNotBlank() }
        val header = lines.first().split("\t")
        return lines.drop(1).map { line -> header.zip(line.split("\t")).toMap() }
    }

    /** Good frames light1..light5 and one frame of a completely different star field. */
    private fun createFramesWithOtherField() {
        // frames of 50x50 pixels have so few stars that unrelated fields match by chance
        width = 150
        height = 150
        starDensity = 0.003
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)
        val otherStars = (0 until 300).map { MockStar(random.nextInt(width * 3) - width, random.nextInt(height * 2) - height, random.nextDouble(), random.nextDouble()) }
        val image = createRandomAstroImage(width, height, otherStars)
        ImageWriter.write(image, testDir.resolve("light9.png"))
    }

    @Test
    fun `a frame of another star field is rejected and reported`() {
        createFramesWithOtherField()

        val log = run()

        assertEquals(listOf("light1", "light2", "light3", "light4", "light5"), alignedNames(), "only the matching frames are stacked:\n$log")
        val rows = report().associateBy { it.getValue("frame") }
        assertEquals(setOf("light1", "light2", "light3", "light4", "light5", "light9"), rows.keys)
        assertEquals("reference", rows.getValue("light1").getValue("status"))
        for (name in listOf("light2", "light3", "light4", "light5")) {
            assertEquals("aligned", rows.getValue(name).getValue("status"), name)
            assertTrue(rows.getValue(name).getValue("fraction").toDouble() >= 0.3, name)
        }
        val other = rows.getValue("light9")
        assertTrue(other.getValue("status") in listOf("failed", "rejected"), other.toString())
        assertTrue(other.getValue("reason").isNotBlank(), other.toString())
        assertTrue(log.contains("WARNING") && log.contains("light9"), "the log must warn about the rejected frame:\n$log")
    }

    @Test
    fun `a strict minimum match fraction rejects a frame with a poor match`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 4, addBiasNoise = false)

        val log = run(config(minMatchFraction = 1.01))

        // nothing can reach a fraction above 1, only the reference remains
        assertEquals(listOf("light1"), alignedNames(), log)
        val rows = report().associateBy { it.getValue("frame") }
        assertEquals("rejected", rows.getValue("light2").getValue("status"))
        assertTrue(rows.getValue("light2").getValue("reason").contains("match fraction"), rows.getValue("light2").toString())
    }

    @Test
    fun `the report keeps the rows of frames that are not aligned again`() {
        createFramesWithOtherField()
        run()
        val first = report().associateBy { it.getValue("frame") }

        run()

        val second = report().associateBy { it.getValue("frame") }
        assertEquals(first.keys, second.keys)
        assertEquals(first.getValue("light3").getValue("fraction"), second.getValue("light3").getValue("fraction"))
        assertEquals("skipped", second.getValue("light9").getValue("status"), "a remembered failure is reported as skipped")
    }

    @Test
    fun `aligned frames of an older alignment version are aligned again and stale results are removed`() {
        createFramesWithOtherField()
        run()
        // an older version aligned the other field wrongly and left no settings marker
        aligned().resolve("alignment-settings.txt").delete()
        aligned().resolve("failed.txt").delete()
        val stale = aligned().resolve("light9.tif")
        aligned().resolve("light2.tif").copyTo(stale, overwrite = true)
        aligned().resolve("light2.transform").copyTo(aligned().resolve("light9.transform"), overwrite = true)

        val log = run()

        assertFalse(stale.exists(), "the stale aligned frame of a rejected frame must be deleted:\n$log")
        assertFalse(aligned().resolve("light9.transform").exists())
        assertEquals(listOf("light1", "light2", "light3", "light4", "light5"), alignedNames())
        assertTrue(log.contains("Failed to align") || log.contains("Rejected"), log)
    }

    @Test
    fun `changed alignment settings are written to the settings marker`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3, addBiasNoise = false)
        run()
        val first = aligned().resolve("alignment-settings.txt").readText()

        val changed = config()
        changed.align.starSeparation = 6.0
        run(changed)

        assertTrue(first.isNotBlank())
        assertTrue(aligned().resolve("alignment-settings.txt").readText() != first)
    }

    @Test
    fun `the new alignment options are read from the yaml`() {
        val config = Yaml().loadAs("align:\n  starSeparation: 7.5\n  maxScaleDeviation: 0.02\n  minMatchFraction: 0.4\n", ProcessConfig::class.java)

        assertEquals(7.5, config.align.starSeparation)
        assertEquals(0.02, config.align.maxScaleDeviation)
        assertEquals(0.4, config.align.minMatchFraction)
        assertEquals(10.0, AlignConfig().starSeparation)
        assertEquals(0.01, AlignConfig().maxScaleDeviation)
        assertEquals(0.3, AlignConfig().minMatchFraction)
    }
}
