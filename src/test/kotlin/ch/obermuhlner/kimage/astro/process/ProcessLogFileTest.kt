package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

class ProcessLogFileTest : AbstractAstroProcessIntegrationTest() {

    private val timestampedLine = Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}( .*)?$""")

    private fun config(autoCrop: AutoCropConfig = AutoCropConfig(enabled = false)) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        platesolve = PlatesolveConfig(enabled = false),
        align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoCrop = autoCrop, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = false),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
    )

    private fun run(config: ProcessConfig) {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.plateSolverFactory = {
            object : PlateSolver {
                override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String> = emptyMap()
            }
        }
        process.processAstro()
    }

    private fun logText(): String {
        val files = testDir.resolve("astro-process/logs").listFiles { f -> f.extension == "log" }!!
        return files.single().readText()
    }

    @Test
    fun `processing writes a timestamped log file`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3, addBiasNoise = false)

        run(config())

        val lines = logText().lines().filter { it.isNotEmpty() }
        assertTrue(lines.isNotEmpty())
        for (line in lines) {
            assertTrue(timestampedLine.matches(line), "Line without timestamp: '$line'")
        }
        val text = lines.joinToString("\n")
        assertTrue(text.contains("stack:"), "log should contain the configuration")
        assertTrue(text.contains("Finished "), "log should contain the elapsed messages")
    }

    @Test
    fun `failing processing is recorded in the log file`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3, addBiasNoise = false)

        assertThrows<IllegalArgumentException> { run(config(AutoCropConfig(enabled = true, minCoverage = 1.5))) }

        val text = logText()
        assertTrue(text.contains("ERROR"), text)
        assertTrue(text.contains("minCoverage"), text)
    }
}
