package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.coveredRectangle
import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

class ProcessFromStackedIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun config() = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        platesolve = PlatesolveConfig(enabled = true),
        align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(
            algorithm = ch.obermuhlner.kimage.core.image.stack.StackAlgorithm.Average,
            autoCrop = AutoCropConfig(enabled = true),
            autoStretchPreview = AutoStretchPreviewConfig(enabled = false),
        ),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = true),
        output = OutputFormatConfig(outputName = "out_{firstInput}_{stackedCount}x", outputImageExtensions = mutableListOf("tif")),
    )

    private val fixedSolution = mapOf("CRPIX1" to "100.0", "CRPIX2" to "80.0", "CRVAL1" to "10.0", "CRVAL2" to "20.0", "CDELT1" to "-0.001", "CDELT2" to "0.001")

    private fun newProcess(config: ProcessConfig, solver: PlateSolver): AstroProcess {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.plateSolverFactory = { solver }
        return process
    }

    private val fixedSolver = object : PlateSolver {
        override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String> = fixedSolution
    }

    private val forbiddenSolver = object : PlateSolver {
        override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String> =
            throw AssertionError("The plate solver must not run when starting from the stacked result")
    }

    private fun fullRun() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 6, addBiasNoise = false)
        newProcess(config(), fixedSolver).processAstro()
    }

    private fun stackedDir() = testDir.resolve("astro-process/stacked")

    private fun sidecar(): File = stackedDir().listFiles { f -> f.extension == "json" }!!.single()

    private fun outputFile(): File = testDir.resolve("astro-process/output").listFiles { f -> f.extension == "tif" }!!.single()

    private fun loadTransform(file: File): DoubleMatrix {
        val values = file.readLines().filter { it.isNotBlank() }.map { line -> line.trim().split(" ").map { it.toDouble() } }
        return DoubleMatrix(values.size, values[0].size) { row, col -> values[row][col] }
    }

    /** Removes everything `archive` deletes, the final results and the enhance cache. */
    private fun archiveAndForgetResults() {
        val config = config()
        for (name in listOf(config.calibrate.calibratedOutputDirectory, config.normalizeBackground.outputDirectory, config.align.alignedOutputDirectory)) {
            testDir.resolve(name).deleteRecursively()
        }
        for (name in listOf("astro-process/output", "astro-process/annotated", config.enhance.enhancedOutputDirectory)) {
            testDir.resolve(name).deleteRecursively()
        }
    }

    @Test
    fun `the stack step writes the metadata next to the stacked image`() {
        fullRun()

        val metadata = readStackedMetadata(sidecar())
        val aligned = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "tif" }!!
        assertEquals(aligned.size, metadata.stackedCount)
        assertEquals(6, metadata.inputCount)
        assertEquals("Average", metadata.algorithm)
        assertTrue(stackedDir().resolve(metadata.stackedFile).exists(), "the metadata names the stacked image")
        assertEquals("light1", metadata.tokens["firstInput"])
        assertEquals(aligned.size.toString(), metadata.tokens["stackedCount"])
        assertNotNull(metadata.tokens["ra"], "the solved target position is kept")
        assertEquals("100.0", metadata.wcs!!["CRPIX1"])
        assertEquals(50, metadata.referenceWidth)
        assertEquals(50, metadata.referenceHeight)
        assertEquals(aligned.map { it.nameWithoutExtension }.sorted(), metadata.frames.sorted())

        val transforms = testDir.resolve("astro-process/aligned").listFiles { f -> f.extension == "transform" }!!.map { loadTransform(it) }
        val expected = coveredRectangle(metadata.referenceWidth, metadata.referenceHeight, transforms)
        assertNotNull(expected)
        assertEquals(expected, metadata.autoCrop)
    }

    @Test
    fun `a non-mosaic run does not derive or load a coverage mask`() {
        fullRun()
        newProcess(config(), forbiddenSolver).processAstroFromStacked()

        val logs = testDir.resolve("astro-process/logs").listFiles().orEmpty().map { it.readText() }
        assertTrue(logs.any { "Using stacked result" in it }, "no from-stacked log")
        for (log in logs) {
            assertTrue("The coverage mask" !in log, log)
        }
    }

    @Test
    fun `starting from the stacked result gives the same output as the full run`() {
        fullRun()
        val fullOutput = ImageReader.read(outputFile())
        val fullName = outputFile().name
        val fullWcs = testDir.resolve("astro-process/annotated").listFiles { f -> f.extension == "wcs" }!!.single().readText()
        val sidecarText = sidecar().readText()

        archiveAndForgetResults()
        // the original frames are not needed either
        testDir.listFiles { f -> f.extension == "png" }!!.forEach { it.delete() }

        newProcess(config(), forbiddenSolver).processAstroFromStacked()

        assertEquals(fullName, outputFile().name, "the output name tokens come from the metadata")
        val output = ImageReader.read(outputFile())
        assertEquals(fullOutput.width, output.width)
        assertEquals(fullOutput.height, output.height)
        assertTrue(output.width < 50 || output.height < 50, "the auto crop must be applied")
        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            for (y in 0 until output.height) {
                for (x in 0 until output.width) {
                    assertEquals(fullOutput[x, y, channel], output[x, y, channel], 1e-9)
                }
            }
        }
        assertEquals(fullWcs, testDir.resolve("astro-process/annotated").listFiles { f -> f.extension == "wcs" }!!.single().readText())
        assertEquals(sidecarText, sidecar().readText(), "starting from the stacked result must not change the metadata")
        assertTrue(!testDir.resolve("astro-process/aligned").exists() || testDir.resolve("astro-process/aligned").listFiles()!!.none { it.extension == "tif" }, "no frame is recreated")
    }

    @Test
    fun `starting from the stacked result uses the current enhance steps`() {
        fullRun()
        val fullOutput = ImageReader.read(outputFile())
        assertTrue(fullOutput.width > 20, "the full run must not be cropped to the test size")

        archiveAndForgetResults()
        val changed = config()
        changed.enhance.steps.add(EnhanceStepConfig(crop = RectangleConfig(x = 2, y = 2, width = 20, height = 20)))
        newProcess(changed, forbiddenSolver).processAstroFromStacked()

        val output = ImageReader.read(outputFile())
        assertEquals(20, output.width, "the new enhance step must be applied to the stacked result")
        assertEquals(20, output.height)
    }

    @Test
    fun `the exposure and date range tokens cover all stacked frames`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 6, addBiasNoise = false)
        val names = listOf("60.0s_20261216-230000", "60.0s_20261217-010000", "60.0s_20261218-230000", "60.0s_20261219-010000", "60.0s_20261219-020000", "60.0s_20261219-030000")
        for ((index, name) in names.withIndex()) {
            check(testDir.resolve("light${index + 1}.png").renameTo(testDir.resolve("light_${index + 1}_$name.png")))
        }
        val config = config()
        config.output.outputName = "{totalExposure} {integration} {dateRange}"
        newProcess(config, fixedSolver).processAstro()

        val metadata = readStackedMetadata(sidecar())
        val count = metadata.stackedCount
        assertEquals(List<Double?>(count) { 60.0 }, metadata.exposures)
        val expected = "${count}m ${count}x60s = ${count}m ${formatDateRange(metadata.observationTimes!!)}"
        assertEquals(expected, outputFile().nameWithoutExtension)

        archiveAndForgetResults()
        newProcess(config, forbiddenSolver).processAstroFromStacked()
        assertEquals(expected, outputFile().nameWithoutExtension)
    }

    @Test
    fun `a stacked image can be named explicitly`() {
        fullRun()
        archiveAndForgetResults()
        val name = readStackedMetadata(sidecar()).stackedFile

        newProcess(config(), forbiddenSolver).processAstroFromStacked(name)

        assertTrue(outputFile().exists())
    }

    @Test
    fun `without a stacked result starting from it is refused`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3, addBiasNoise = false)

        val error = assertThrows<IllegalStateException> { newProcess(config(), forbiddenSolver).processAstroFromStacked() }
        assertTrue(error.message!!.contains("stacked"), error.message)
    }

    @Test
    fun `a stacked image without metadata is refused with a hint`() {
        fullRun()
        sidecar().delete()

        val error = assertThrows<IllegalStateException> { newProcess(config(), forbiddenSolver).processAstroFromStacked() }
        assertTrue(error.message!!.contains("process"), error.message)
    }

    @Test
    fun `a normal run recreates missing metadata of an existing stacked image`() {
        fullRun()
        val original = sidecar().readText()
        sidecar().delete()

        newProcess(config(), fixedSolver).processAstro()

        assertEquals(original, sidecar().readText())
    }
}
