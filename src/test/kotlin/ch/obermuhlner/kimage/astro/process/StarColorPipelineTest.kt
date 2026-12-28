package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.COLOR_CHANNELS
import ch.obermuhlner.kimage.astro.color.StarColorSettings
import ch.obermuhlner.kimage.astro.color.calibrateStarColors
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Processes a stacked image with `type: Stars`, configured by YAML. */
class StarColorPipelineTest {

    @TempDir
    lateinit var tempDir: File

    private val stackedFile get() = tempDir.resolve("astro-process/stacked/stacked.tif")

    /** Runs the pipeline from a stacked image with 40 usable stars and returns the log. */
    private fun run(whitebalance: String): String {
        stackedFile.parentFile.mkdirs()
        ImageWriter.write(syntheticStarField(syntheticStars(40, 320, redToGreen = 1.04, blueToGreen = 0.51)), stackedFile)
        writeStackedMetadata(
            stackedMetadataFile(stackedFile),
            StackedMetadata(
                stackedFile = stackedFile.name, algorithm = "Average", stackedCount = 1, inputCount = 1, tokens = emptyMap(),
                referenceWidth = 320, referenceHeight = 260, autoCrop = null, minCoverage = null, wcs = null,
                frames = listOf("light"), rejected = emptyMap(),
            )
        )
        val configFile = tempDir.resolve("kimage-astro-process.yaml")
        configFile.writeText(
            """
            version: "${currentVersion()}"
            enhance:
              steps:
              - whitebalance: $whitebalance
              histogram: { enabled: false }
            annotate: { enabled: false }
            output:
              outputName: result
              outputImageExtensions: [ tif ]
            """.trimIndent()
        )
        val process = AstroProcess(loadProcessConfig(configFile))
        process.workingDirectory = tempDir
        process.processAstroFromStacked()
        return tempDir.resolve("astro-process/logs").listFiles()!!.single().readText()
    }

    @Test
    fun `the step logs the calibration and stores the calibrated image`() {
        val log = run("{ type: Stars }")

        val line = Regex("""Star colours: (\d+) stars, median R/G (\S+), B/G (\S+) -> gains red (\S+), green (\S+), blue (\S+)""").find(log)
        assertTrue(line != null, log)
        val values = line!!.groupValues.drop(1).map { it.toDouble() }
        for ((expected, actual) in listOf(40.0, 1.04, 0.51, 1.0, 1.04, 1.04 / 0.51).zip(values)) {
            assertEquals(expected, actual, 0.01 * expected, line.value)
        }

        val expected = ImageReader.read(stackedFile).calibrateStarColors(StarColorSettings())
        val stored = ImageReader.read(tempDir.resolve("astro-process/enhanced/step_1_Whitebalance.tif"))
        for (channel in COLOR_CHANNELS) {
            for (i in 0 until 320 * 260) {
                assertEquals(expected[channel][i], stored[channel][i], 1.0 / 65535 + 1e-7, "$channel at $i")
            }
        }
    }

    @Test
    fun `the settings of the step are used`() {
        val log = run("{ type: Stars, minStars: 41 }")
        assertTrue(log.contains("WARNING: whitebalance Stars: only 40 usable stars (minStars 41), the image is not changed"), log)
        assertTrue(tempDir.resolve("astro-process/output/result.tif").exists(), "processing continues")
    }

    @Test
    fun `the saturation limit is valueRangeMax`() {
        val log = run("{ type: Stars, valueRangeMax: 0.2 }")
        assertTrue(Regex("""only \d+ usable stars""").containsMatchIn(log), log)
    }

    @Test
    fun `settings out of range stop the processing`() {
        for ((setting, key) in listOf("minStars: 0" to "minStars", "starSigma: 0" to "starSigma", "starApertureRadius: 0" to "starApertureRadius", "starApertureRadius: 21" to "starApertureRadius")) {
            val error = assertThrows<IllegalArgumentException> { run("{ type: Stars, $setting }") }
            assertTrue(error.message!!.contains(key), error.message)
            tempDir.resolve("astro-process/logs").deleteRecursively()
        }
    }
}
