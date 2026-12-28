package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.yaml.snakeyaml.Yaml
import java.io.File

/**
 * The frame quality analysis gives the same results for any number of threads.
 */
class ParallelQualityAnalysisIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun initRun() {
        width = 120
        height = 120
        satelliteTrailProbability = 0.0
        initTestRun()
        createRandomAstroImages(testDir, "light", 8, starWidthForFrame = { index -> if (index == 4) 2.5 else 0.5 })
    }

    private fun config(threads: Int, reference: AlignReference = AlignReference.Best) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(reference = reference, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "test_{stackedCount}", outputImageExtensions = mutableListOf("tif")),
        performance = PerformanceConfig(threads = threads),
    )

    private fun process(config: ProcessConfig) = AstroProcess(config).also { it.workingDirectory = testDir }

    private fun logText(): String =
        testDir.resolve("astro-process/logs").listFiles { f -> f.extension == "log" }!!.single().readText()

    /** frame-quality.tsv without the modification time column. */
    private fun qualityTable(): List<List<String>> {
        val lines = testDir.resolve("astro-process/aligned/frame-quality.tsv").readLines().filter { it.isNotBlank() }.map { it.split("\t") }
        val drop = lines.first().indexOf("lastModified")
        return lines.map { row -> row.filterIndexed { i, _ -> i != drop } }
    }

    @Test
    fun `qualities, rejection and best reference are identical for 1 and 4 threads`() {
        initRun()

        val sequential = process(config(1)).imageAnalysis()
        val parallel = process(config(4)).imageAnalysis()

        assertEquals(sequential.frames, parallel.frames)
        assertEquals(sequential.rejected, parallel.rejected)
        assertEquals(sequential.best, parallel.best)
        assertTrue(sequential.rejected.isNotEmpty())
    }

    @Test
    fun `process with 1 and 4 threads gives the same quality table and reference`() {
        initRun()
        process(config(1)).processAstro()
        val tableSequential = qualityTable()
        val referenceSequential = testDir.resolve("astro-process/aligned/reference.txt").takeIf { it.exists() }?.readText()
        val framesSequential = testDir.resolve("astro-process/aligned/frames.txt").takeIf { it.exists() }?.readText()
        testDir.resolve("astro-process").deleteRecursively()

        process(config(4)).processAstro()

        assertEquals(tableSequential, qualityTable())
        assertEquals(referenceSequential, testDir.resolve("astro-process/aligned/reference.txt").takeIf { it.exists() }?.readText())
        assertEquals(framesSequential, testDir.resolve("astro-process/aligned/frames.txt").takeIf { it.exists() }?.readText())
    }

    @Test
    fun `log states thread count and reason`() {
        initRun()
        process(config(3)).processAstro()

        val log = logText()
        assertTrue(log.contains("Processing frames with 3 threads (requested)"), log)
    }

    @Test
    fun `tiny memory reduces threads to 1 with a warning and the run completes`() {
        initRun()
        val process = process(config(8))
        process.maxMemoryProvider = { 1_000_000L }

        process.processAstro()

        val log = logText()
        assertTrue(log.contains("WARNING: Processing frames with 1 thread (limited by memory, 8 wanted)"), log)
        assertTrue(testDir.resolve("astro-process/output").listFiles()!!.isNotEmpty())
    }

    @Test
    fun `performance threads defaults to 0 without the key`() {
        val config = Yaml().loadAs("description: x", ProcessConfig::class.java)
        assertEquals(0, config.performance.threads)
    }

    @Test
    fun `performance threads is loaded from yaml`() {
        val config = Yaml().loadAs("performance:\n  threads: 1\n", ProcessConfig::class.java)
        assertEquals(1, config.performance.threads)
    }

    @Test
    fun `negative threads are rejected naming the key`() {
        initRun()
        val e = assertThrows<IllegalArgumentException> { process(config(-1)).processAstro() }
        assertTrue(e.message!!.contains("performance.threads"), e.message)
        assertThrows<IllegalArgumentException> { process(config(-2)).imageAnalysis() }
    }
}
