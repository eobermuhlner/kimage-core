package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.WCSParser
import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.stack.DrizzleConfig
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.scaling.Scaling
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The plate solve (WCS) of the reference frame must reach the annotate step,
 * must follow geometric changes of the image and must never be taken from a previous run.
 */
class PlatesolveIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private val solvedWcs = mapOf(
        "CTYPE1" to "RA---TAN",
        "CTYPE2" to "DEC--TAN",
        "CRVAL1" to "83.82",
        "CRVAL2" to "-5.39",
        "CRPIX1" to "25.0",
        "CRPIX2" to "20.0",
        "CD1_1" to "-0.001",
        "CD1_2" to "0.0",
        "CD2_1" to "0.0",
        "CD2_2" to "0.001",
        "CDELT1" to "-0.001",
        "CDELT2" to "0.001",
        "CROTA1" to "0.0",
        "CROTA2" to "0.0",
    )

    private class FakePlateSolver(val result: Map<String, String>?) : PlateSolver {
        var searchRa: Double? = null
        var searchDec: Double? = null
        var solvedFile: File? = null
        override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? {
            this.searchRa = searchRa
            this.searchDec = searchDec
            this.solvedFile = inputFile
            return result
        }
    }

    private fun config(
        platesolveEnabled: Boolean = true,
        steps: List<EnhanceStepConfig> = emptyList(),
        branches: List<BranchConfig>? = null,
        stack: StackConfig = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        outputName: String = "test_output",
    ) = ProcessConfig(
        target = TargetConfig(ra = 83.82, dec = -5.39),
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        platesolve = PlatesolveConfig(enabled = platesolveEnabled),
        align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = stack,
        enhance = EnhanceConfig(steps = steps.toMutableList(), branches = branches?.toMutableList(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = true),
        output = OutputFormatConfig(outputName = outputName, outputImageExtensions = mutableListOf("tif")),
    )

    private fun run(config: ProcessConfig, solver: PlateSolver) {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.plateSolverFactory = { solver }
        process.processAstro()
    }

    private fun annotatedWcsFile(name: String = "test_output"): File =
        testDir.resolve("astro-process/annotated/$name.wcs")

    private fun annotatedWcs(name: String = "test_output"): Map<String, String> {
        val file = annotatedWcsFile(name)
        assertTrue(file.exists(), "$file should exist")
        return WCSParser.parse(file)
    }

    private fun assertWcsValue(expected: Double, wcs: Map<String, String>, key: String) {
        assertEquals(expected, wcs[key]!!.toDouble(), 1e-9, key)
    }

    @Test
    fun `solved WCS of the reference frame is written next to the annotated image`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)
        val solver = FakePlateSolver(solvedWcs)

        run(config(), solver)

        assertEquals(83.82, solver.searchRa)
        assertEquals(-5.39, solver.searchDec)
        assertEquals("light1", solver.solvedFile!!.nameWithoutExtension)
        assertTrue(testDir.resolve("astro-process/reference.wcs").exists(), "reference.wcs should be written to the working directory")
        val wcs = annotatedWcs()
        assertWcsValue(25.0, wcs, "CRPIX1")
        assertWcsValue(20.0, wcs, "CRPIX2")
        assertWcsValue(-0.001, wcs, "CD1_1")
    }

    @Test
    fun `solved center coordinates are taken from RA and DEC or else from CRVAL`() {
        assertEquals(Pair(10.0, 20.0), solvedCenter(mapOf("RA" to "10.0", "DEC" to "20.0", "CRVAL1" to "11.0", "CRVAL2" to "21.0")))
        assertEquals(Pair(11.0, 21.0), solvedCenter(mapOf("CRVAL1" to "11.0", "CRVAL2" to "21.0")))
        assertEquals(null, solvedCenter(mapOf("CRPIX1" to "1.0")))
    }

    @Test
    fun `ra token uses the solved position of a WCS without RA and DEC keys`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)
        // ASTAP writes only CRVAL1/CRVAL2, the target position is different
        val astapLikeWcs = solvedWcs + mapOf("CRVAL1" to "150.0")

        run(config(outputName = "{ra}"), FakePlateSolver(astapLikeWcs))

        val expectedName = raToString(150.0)
        assertTrue(testDir.resolve("astro-process/output/$expectedName.tif").exists(),
            "expected output named '$expectedName' but found ${testDir.resolve("astro-process/output").list()?.toList()}")
    }

    @Test
    fun `WCS follows crop followed by scale`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)

        run(config(steps = listOf(
            EnhanceStepConfig(crop = RectangleConfig(x = 5, y = 3, width = 30, height = 20)),
            EnhanceStepConfig(scale = ScaleConfig(factor = 2.0, scaling = Scaling.Bilinear)),
        )), FakePlateSolver(solvedWcs))

        val wcs = annotatedWcs()
        assertWcsValue((25.0 - 5.0) * 2.0, wcs, "CRPIX1")
        assertWcsValue((20.0 - 3.0) * 2.0, wcs, "CRPIX2")
    }

    @Test
    fun `WCS follows scale and crop enhance steps`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)

        run(config(steps = listOf(
            EnhanceStepConfig(scale = ScaleConfig(factor = 2.0, scaling = Scaling.Bilinear)),
            EnhanceStepConfig(crop = RectangleConfig(x = 10, y = 6, width = 60, height = 40)),
        )), FakePlateSolver(solvedWcs))

        val wcs = annotatedWcs()
        assertWcsValue(25.0 * 2.0 - 10.0, wcs, "CRPIX1")
        assertWcsValue(20.0 * 2.0 - 6.0, wcs, "CRPIX2")
        assertWcsValue(-0.0005, wcs, "CD1_1")
        assertWcsValue(0.0005, wcs, "CD2_2")
    }

    @Test
    fun `WCS follows rotate enhance step`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)

        run(config(steps = listOf(
            EnhanceStepConfig(rotate = RotateConfig(angle = 90.0)),
        )), FakePlateSolver(solvedWcs))

        val wcs = annotatedWcs()
        // rotateRight: x' = height - 1 - y, y' = x (height = 50)
        assertWcsValue(50.0 - 1.0 - 20.0, wcs, "CRPIX1")
        assertWcsValue(25.0, wcs, "CRPIX2")
    }

    @Test
    fun `WCS follows drizzle scale`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)

        run(config(stack = StackConfig(
            algorithm = StackAlgorithm.Drizzle,
            drizzle = DrizzleConfig(scale = 2.0),
            autoStretchPreview = AutoStretchPreviewConfig(enabled = false),
        )), FakePlateSolver(solvedWcs))

        val wcs = annotatedWcs()
        assertWcsValue(25.0 * 2.0 + 0.5, wcs, "CRPIX1")
        assertWcsValue(20.0 * 2.0 + 0.5, wcs, "CRPIX2")
        assertWcsValue(-0.0005, wcs, "CD1_1")
    }

    @Test
    fun `each branch gets the WCS of its own geometry`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)

        run(config(
            outputName = "{branchName}",
            branches = listOf(
                BranchConfig(name = "full"),
                BranchConfig(name = "cropped", steps = mutableListOf(EnhanceStepConfig(crop = RectangleConfig(x = 10, y = 4, width = 20, height = 20)))),
            ),
        ), FakePlateSolver(solvedWcs))

        assertWcsValue(25.0, annotatedWcs("full"), "CRPIX1")
        assertWcsValue(15.0, annotatedWcs("cropped"), "CRPIX1")
        assertWcsValue(16.0, annotatedWcs("cropped"), "CRPIX2")
    }

    @Test
    fun `per frame output uses the WCS of the reference frame`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 2)

        run(config(
            outputName = "frame_{frameIndex}",
            stack = StackConfig(perFrame = true, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            steps = listOf(EnhanceStepConfig(crop = RectangleConfig(x = 5, y = 3, width = 30, height = 20))),
        ), FakePlateSolver(solvedWcs))

        assertWcsValue(20.0, annotatedWcs("frame_1"), "CRPIX1")
        assertWcsValue(20.0, annotatedWcs("frame_2"), "CRPIX1")
    }

    @Test
    fun `WCS from a previous run is not used when platesolve is disabled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)
        testDir.resolve("astro-process").mkdirs()
        testDir.resolve("astro-process/reference.wcs").writeText(solvedWcs.entries.joinToString("\n") { "${it.key} = ${it.value}" })

        run(config(platesolveEnabled = false), FakePlateSolver(solvedWcs))

        assertTrue(testDir.resolve("astro-process/annotated/test_output.tif").exists())
        assertFalse(annotatedWcsFile().exists(), "no WCS should be used without platesolving")
    }

    @Test
    fun `WCS from a previous run is not used when platesolving fails`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 3)
        testDir.resolve("astro-process").mkdirs()
        val staleFile = testDir.resolve("astro-process/reference.wcs")
        staleFile.writeText(solvedWcs.entries.joinToString("\n") { "${it.key} = ${it.value}" })

        run(config(), FakePlateSolver(null))

        assertFalse(staleFile.exists(), "stale reference.wcs should be removed")
        assertFalse(annotatedWcsFile().exists(), "no WCS should be used when platesolving failed")
    }
}
