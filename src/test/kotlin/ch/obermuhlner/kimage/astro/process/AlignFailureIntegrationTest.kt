package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Frames that cannot be aligned must not be tried again by every later run. */
class AlignFailureIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun config(positionTolerance: Double = AlignConfig().positionTolerance) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(positionTolerance = positionTolerance, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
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

    private fun failedMarker() = testDir.resolve("astro-process/aligned/failed.txt")

    private fun alignedNames() = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!.map { it.nameWithoutExtension }.sorted()

    /** Good frames light1..light5 and a frame without any star, which cannot be aligned. */
    private fun createFramesWithOneBad() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)
        val noise = createRandomAstroImage(width, height, emptyList(), addSignal = false)
        ImageWriter.write(noise, testDir.resolve("light9.png"))
    }

    @Test
    fun `a frame that cannot be aligned is not stacked and is remembered`() {
        createFramesWithOneBad()

        val log = run()

        assertTrue(log.contains("Failed to align") && log.contains("light9"), "the bad frame must fail to align:\n$log")
        assertEquals(listOf("light1", "light2", "light3", "light4", "light5"), alignedNames())
        assertTrue(failedMarker().exists(), "the failed frame must be remembered")
        assertTrue(failedMarker().readLines().any { it == "light9" }, failedMarker().readText())
    }

    @Test
    fun `a remembered failure is not tried again`() {
        createFramesWithOneBad()
        run()

        val log = run()

        assertFalse(log.contains("Failed to align"), "the failed frame must not be aligned again:\n$log")
        assertTrue(log.contains("light9") && log.contains("alignment failed in an earlier run"), "the skipped frame is reported:\n$log")
        assertEquals(listOf("light1", "light2", "light3", "light4", "light5"), alignedNames())
    }

    @Test
    fun `a changed alignment setting tries the failed frame again`() {
        createFramesWithOneBad()
        run()

        val log = run(config(positionTolerance = AlignConfig().positionTolerance + 1.0))

        assertTrue(log.contains("Failed to align") && log.contains("light9"), "the changed position tolerance must retry the frame:\n$log")
    }

    @Test
    fun `deleting the failure list tries the failed frame again`() {
        createFramesWithOneBad()
        run()
        failedMarker().delete()

        val log = run()

        assertTrue(log.contains("Failed to align") && log.contains("light9"), log)
        assertTrue(failedMarker().exists())
    }

    @Test
    fun `a frame that aligns later is stacked and forgotten`() {
        createFramesWithOneBad()
        run()
        // replace the bad frame by a good one and let the pipeline see the new file
        createRandomAstroImages(testDir.resolve("good"), "x", 1, addBiasNoise = false)
        testDir.resolve("good/x1.png").copyTo(testDir.resolve("light9.png"), overwrite = true)
        testDir.resolve("astro-process/calibrated/light9.tif").delete()

        run()

        assertTrue(alignedNames().contains("light9"), "the new frame must be aligned and stacked")
        assertFalse(failedMarker().exists() && failedMarker().readLines().contains("light9"), "a frame that aligns must not stay on the failure list")
    }
}
