package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.CropRectangle
import ch.obermuhlner.kimage.astro.color.CatalogColorStar
import ch.obermuhlner.kimage.astro.color.ColorRatios
import ch.obermuhlner.kimage.astro.color.ColorStarCatalog
import ch.obermuhlner.kimage.astro.color.COLOR_CHANNELS
import ch.obermuhlner.kimage.astro.color.calibrateCatalogColors
import ch.obermuhlner.kimage.astro.color.syntheticCatalogField
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The `Catalog` white balance must use star positions that follow crop, auto crop and other geometry changes. */
class CatalogColorGeometryTest {

    @TempDir
    lateinit var tempDir: File

    private val bpRps = List(40) { 0.4 + 1.6 * it / 39 }
    private val field = syntheticCatalogField(bpRps, cast = ColorRatios(0.8, 1.6))

    private class Result(val log: String, val matched: Int?, val gains: List<Double>?)

    private fun run(stepsYaml: String, autoCrop: CropRectangle? = null, inputSource: String? = null): Result {
        val stackedFile = tempDir.resolve("astro-process/stacked/stacked.tif")
        stackedFile.parentFile.mkdirs()
        ImageWriter.write(field.image, stackedFile)
        if (inputSource != null) {
            val sourceFile = tempDir.resolve("astro-process/$inputSource/stacked/stacked.tif")
            sourceFile.parentFile.mkdirs()
            ImageWriter.write(field.image, sourceFile)
        }
        writeStackedMetadata(
            stackedMetadataFile(stackedFile),
            StackedMetadata(
                stackedFile = stackedFile.name, algorithm = "Average", stackedCount = 1, inputCount = 1, tokens = emptyMap(),
                referenceWidth = 320, referenceHeight = 260, autoCrop = autoCrop, minCoverage = autoCrop?.let { 1.0 }, wcs = field.wcs,
                frames = listOf("light"), rejected = emptyMap(),
            )
        )
        val yaml = buildList {
            add("version: \"${currentVersion()}\"")
            if (inputSource != null) { add("sources:"); add("- name: $inputSource") }
            add("stack:")
            add("  autoCrop: { enabled: ${autoCrop != null}, minCoverage: 1.0 }")
            add("enhance:")
            if (inputSource != null) add("  input: $inputSource")
            add("  steps:")
            add(stepsYaml)
            add("  histogram: { enabled: false }")
            add("annotate: { enabled: false }")
            add("output:")
            add("  outputName: result")
            add("  outputImageExtensions: [ tif ]")
        }.joinToString("\n")
        tempDir.resolve("kimage-astro-process.yaml").writeText(yaml)
        val previous = colorStarCatalogProvider
        colorStarCatalogProvider = { object : ColorStarCatalog {
            override fun getColorStars(ra: Double, dec: Double, radius: Double): List<CatalogColorStar> = field.catalog
        } }
        try {
            val process = AstroProcess(loadProcessConfig(tempDir.resolve("kimage-astro-process.yaml")))
            process.workingDirectory = tempDir
            process.processAstroFromStacked()
        } finally {
            colorStarCatalogProvider = previous
        }
        val log = tempDir.resolve("astro-process/logs").listFiles()!!.single().readText()
        val matched = Regex("Catalog colours: (\\d+) matched stars").find(log)?.groupValues?.get(1)?.toInt()
        val gains = Regex("gains red ([0-9.]+), green ([0-9.]+), blue ([0-9.]+)").find(log)?.groupValues?.drop(1)?.map { it.toDouble() }
        return Result(log, matched, gains)
    }

    private val whitebalance = "  - whitebalance: { type: Catalog }"
    private val cropThenWhitebalance = "  - crop: { x: 5, y: 20, width: 300, height: 220 }\n  - whitebalance: { type: Catalog }"

    @Test
    fun `a crop step before the white balance gives the same gains as without the crop`() {
        val plain = run(whitebalance)
        tempDir.resolve("astro-process").deleteRecursively()
        val cropped = run(cropThenWhitebalance)

        assertTrue(plain.matched!! >= 30, plain.log)
        assertEquals(plain.matched, cropped.matched, cropped.log)
        for (i in 0 until 3) assertEquals(plain.gains!![i], cropped.gains!![i], 0.005, "gain $i")
    }

    @Test
    fun `with auto crop the stars are matched to the same catalog stars as without`() {
        val plain = run(whitebalance)
        tempDir.resolve("astro-process").deleteRecursively()
        val autoCropped = run(whitebalance, autoCrop = CropRectangle(5, 20, 300, 220))

        assertEquals(plain.matched, autoCropped.matched, autoCropped.log)
        for (i in 0 until 3) assertEquals(plain.gains!![i], autoCropped.gains!![i], 0.005, "gain $i")
        assertEquals(300, ImageReader.read(tempDir.resolve("astro-process/output/result.tif")).width)
    }

    @Test
    fun `an enhance input without the geometry of the plate solution warns with the reason and leaves the image unchanged`() {
        val result = run(whitebalance, inputSource = "other")

        assertTrue(result.log.contains("WARNING: whitebalance Catalog: no plate solution is available (the enhance input is not the main stacked image)"), result.log)
        val input = ImageReader.read(tempDir.resolve("astro-process/other/stacked/stacked.tif"))
        val stored = ImageReader.read(tempDir.resolve("astro-process/enhanced/step_1_Whitebalance.tif"))
        for (channel in COLOR_CHANNELS) {
            for (i in 0 until 320 * 260) assertEquals(input[channel][i], stored[channel][i], 1.0 / 65535 + 1e-7, "$channel at $i")
        }
    }

    @Test
    fun `a missing plate solution names the reason that the geometry cannot be tracked`() {
        val log = StringBuilder()
        ch.obermuhlner.kimage.util.Log.withFile(tempDir.resolve("logs")) {
            val result = field.image.calibrateCatalogColors(null, object : ColorStarCatalog {
                override fun getColorStars(ra: Double, dec: Double, radius: Double) = field.catalog
            }, wcsMissingReason = "the step Scale changed the image geometry in an unknown way")
            assertTrue(result === field.image)
        }
        log.append(tempDir.resolve("logs").listFiles()!!.single().readText())
        assertTrue(log.contains("WARNING: whitebalance Catalog: no plate solution is available (the step Scale changed the image geometry in an unknown way), the image is not changed"), log.toString())
    }
}
