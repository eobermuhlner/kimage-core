package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.COLOR_CHANNELS
import ch.obermuhlner.kimage.astro.color.SYNTHETIC_WCS
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.platesolve.VizieRColorStarCatalog
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.File

/** Processes a stacked image with `type: Catalog` and no plate solution, configured by YAML. */
class CatalogColorPipelineTest {

    @TempDir
    lateinit var tempDir: File

    private val stackedFile get() = tempDir.resolve("astro-process/stacked/stacked.tif")

    @Test
    fun `the type Catalog is parsed and the default type is still Global`() {
        val config = Yaml().loadAs("type: Catalog", WhitebalanceConfig::class.java)
        assertEquals(WhitebalanceType.Catalog, config.type)
        assertEquals(WhitebalanceType.Global, WhitebalanceConfig().type)
        assertEquals(3.0, WhitebalanceConfig().catalogMatchRadius)
        assertEquals(2.5, WhitebalanceConfig().catalogClippingSigma)
    }

    @Test
    fun `without plate solution the image is unchanged and a warning names the reason`() {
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
              - whitebalance: { type: Catalog }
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
        val log = tempDir.resolve("astro-process/logs").listFiles()!!.single().readText()

        assertTrue(log.contains("WARNING: whitebalance Catalog: no plate solution"), log)
        assertTrue(tempDir.resolve("astro-process/output/result.tif").exists(), "processing continues")

        val input = ImageReader.read(stackedFile)
        val stored = ImageReader.read(tempDir.resolve("astro-process/enhanced/step_1_Whitebalance.tif"))
        for (channel in COLOR_CHANNELS) {
            for (i in 0 until 320 * 260) {
                assertEquals(input[channel][i], stored[channel][i], 1.0 / 65535 + 1e-7, "$channel at $i")
            }
        }
    }

    @Test
    fun `a failing catalog download warns, leaves the image unchanged and processing continues`() {
        stackedFile.parentFile.mkdirs()
        ImageWriter.write(syntheticStarField(syntheticStars(40, 320, redToGreen = 1.04, blueToGreen = 0.51)), stackedFile)
        writeStackedMetadata(
            stackedMetadataFile(stackedFile),
            StackedMetadata(
                stackedFile = stackedFile.name, algorithm = "Average", stackedCount = 1, inputCount = 1, tokens = emptyMap(),
                referenceWidth = 320, referenceHeight = 260, autoCrop = null, minCoverage = null, wcs = SYNTHETIC_WCS,
                frames = listOf("light"), rejected = emptyMap(),
            )
        )
        tempDir.resolve("kimage-astro-process.yaml").writeText(
            """
            version: "${currentVersion()}"
            enhance:
              steps:
              - whitebalance: { type: Catalog }
              histogram: { enabled: false }
            annotate: { enabled: false }
            output:
              outputName: result
              outputImageExtensions: [ tif ]
            """.trimIndent()
        )
        val previous = colorStarCatalogProvider
        colorStarCatalogProvider = { VizieRColorStarCatalog(cacheDir = tempDir.resolve("cache"), download = { throw java.io.IOException("offline") }) }
        try {
            val process = AstroProcess(loadProcessConfig(tempDir.resolve("kimage-astro-process.yaml")))
            process.workingDirectory = tempDir
            process.processAstroFromStacked()
        } finally {
            colorStarCatalogProvider = previous
        }
        val log = tempDir.resolve("astro-process/logs").listFiles()!!.single().readText()

        assertTrue(log.contains("WARNING: whitebalance Catalog: the catalog returned no stars"), log)
        assertTrue(tempDir.resolve("astro-process/output/result.tif").exists(), "processing continues")
        val input = ImageReader.read(stackedFile)
        val stored = ImageReader.read(tempDir.resolve("astro-process/enhanced/step_1_Whitebalance.tif"))
        for (channel in COLOR_CHANNELS) {
            for (i in 0 until 320 * 260) {
                assertEquals(input[channel][i], stored[channel][i], 1.0 / 65535 + 1e-7, "$channel at $i")
            }
        }
    }
}
