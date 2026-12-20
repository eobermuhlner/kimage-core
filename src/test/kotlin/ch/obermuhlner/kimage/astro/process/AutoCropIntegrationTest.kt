package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.CropRectangle
import ch.obermuhlner.kimage.astro.align.coveredRectangle
import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.stack.DrizzleConfig
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

class AutoCropIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun config(autoCrop: AutoCropConfig, algorithm: StackAlgorithm = StackAlgorithm.Average) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        platesolve = PlatesolveConfig(enabled = true),
        align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = algorithm, autoCrop = autoCrop, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = true),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
    )

    private fun run(config: ProcessConfig) {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.plateSolverFactory = {
            object : PlateSolver {
                override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String> =
                    mapOf("CRPIX1" to "100.0", "CRPIX2" to "80.0", "CRVAL1" to "10.0", "CRVAL2" to "20.0", "CDELT1" to "-0.001", "CDELT2" to "0.001")
            }
        }
        process.processAstro()
    }

    private fun loadTransform(file: File): Matrix {
        val values = file.readLines().filter { it.isNotBlank() }.map { line -> line.trim().split(" ").map { it.toDouble() } }
        return DoubleMatrix(values.size, values[0].size) { row, col -> values[row][col] }
    }

    private fun stackedImage(): Image = ImageReader.read(
        testDir.resolve("astro-process/stacked").listFiles { f -> f.extension == "tif" && f.name.contains("_stacked_") }!!.single()
    )

    private fun expectedRectangle(): CropRectangle {
        val transforms = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "transform" }!!.map { loadTransform(it) }
        val stacked = stackedImage()
        return coveredRectangle(stacked.width, stacked.height, transforms)!!
    }

    private fun outputImage() = ImageReader.read(testDir.resolve("astro-process/output/test_output.tif"))

    private fun annotatedWcs(): Map<String, String> =
        testDir.resolve("astro-process/annotated/test_output.wcs").readLines()
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }

    @Test
    fun `auto crop removes the borders that are not covered by all frames`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 6, addBiasNoise = false)

        run(config(AutoCropConfig(enabled = true)))

        val stacked = stackedImage()
        val rectangle = expectedRectangle()
        assertTrue(rectangle.width < stacked.width || rectangle.height < stacked.height, "test frames must be shifted")

        val output = outputImage()
        assertEquals(rectangle.width, output.width)
        assertEquals(rectangle.height, output.height)
        for (y in 0 until output.height) {
            for (x in 0 until output.width) {
                assertEquals(stacked[x + rectangle.x, y + rectangle.y, Channel.Red], output[x, y, Channel.Red], 1e-3)
            }
        }

        assertEquals(100.0 - rectangle.x, annotatedWcs().getValue("CRPIX1").toDouble(), 1e-9)
        assertEquals(80.0 - rectangle.y, annotatedWcs().getValue("CRPIX2").toDouble(), 1e-9)
    }

    @Test
    fun `auto crop of a drizzled image is scaled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 6, addBiasNoise = false)

        run(config(AutoCropConfig(enabled = true), StackAlgorithm.Drizzle))

        val stacked = stackedImage()
        val scale = DrizzleConfig().scale
        val reference = ImageReader.read(testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!.first())
        val transforms = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "transform" }!!.map { loadTransform(it) }
        val rectangle = coveredRectangle(reference.width, reference.height, transforms)!!

        val output = outputImage()
        assertTrue(output.width < stacked.width || output.height < stacked.height)
        assertEquals(rectangle.width * scale.toDouble(), output.width.toDouble(), scale.toDouble())
        assertEquals(rectangle.height * scale.toDouble(), output.height.toDouble(), scale.toDouble())
    }

    @Test
    fun `invalid minCoverage is rejected before processing`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3, addBiasNoise = false)

        assertThrows<IllegalArgumentException> { run(config(AutoCropConfig(enabled = true, minCoverage = 1.5))) }
    }
}
