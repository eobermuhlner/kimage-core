package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.math.abs

/**
 * The alignment reference can be the first frame, the frame with the best star quality or a named frame.
 */
class ReferenceSelectionIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private fun config(reference: AlignReference = AlignReference.First, referenceFile: String? = null, platesolve: Boolean = false) = ProcessConfig(
        target = TargetConfig(ra = 83.82, dec = -5.39),
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        platesolve = PlatesolveConfig(enabled = platesolve),
        align = AlignConfig(reference = reference, referenceFile = referenceFile, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
    )

    private fun run(config: ProcessConfig, plateSolver: PlateSolver? = null) {
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        plateSolver?.let { solver -> process.plateSolverFactory = { solver } }
        process.processAstro()
    }

    private fun isIdentityTransform(frameName: String): Boolean {
        val file = testDir.resolve("astro-process/aligned/$frameName.transform")
        assertTrue(file.exists(), "$file should exist")
        val values = file.readLines().filter { it.isNotBlank() }.map { line -> line.trim().split(" ").map { it.toDouble() } }
        for (row in 0..2) {
            for (col in 0..2) {
                val expected = if (row == col) 1.0 else 0.0
                if (abs(values[row][col] - expected) > 1e-9) return false
            }
        }
        return true
    }

    private fun referenceFrames(count: Int): List<String> =
        (1..count).map { "light$it" }.filter { isIdentityTransform(it) }

    /** Frame 3 has the sharpest stars, all other frames are blurred. */
    private fun createFramesWithSharpestThird() {
        createRandomAstroImages(testDir, "light", 5, starWidthForFrame = { index -> if (index == 3) 0.4 else 0.9 })
    }

    @Test
    fun `first frame is the reference by default`() {
        initTestRun()
        createFramesWithSharpestThird()

        run(config())

        assertEquals(listOf("light1"), referenceFrames(5))
    }

    @Test
    fun `best reference is the frame with the sharpest stars`() {
        initTestRun()
        createFramesWithSharpestThird()

        run(config(reference = AlignReference.Best))

        assertEquals(listOf("light3"), referenceFrames(5))
    }

    @Test
    fun `reference file selects the named frame`() {
        initTestRun()
        createFramesWithSharpestThird()

        run(config(referenceFile = "light4.png"))

        assertEquals(listOf("light4"), referenceFrames(5))
    }

    @Test
    fun `unknown reference file fails with a clear message`() {
        initTestRun()
        createFramesWithSharpestThird()

        val exception = org.junit.jupiter.api.assertThrows<IllegalArgumentException> {
            run(config(referenceFile = "light99"))
        }
        assertTrue(exception.message!!.contains("light99"), exception.message)
    }

    @Test
    fun `changing the reference realigns cached frames`() {
        initTestRun()
        createFramesWithSharpestThird()

        run(config())
        assertEquals(listOf("light1"), referenceFrames(5))

        run(config(referenceFile = "light2"))
        assertEquals(listOf("light2"), referenceFrames(5))
    }

    private class FakePlateSolver : PlateSolver {
        var solvedFile: File? = null
        override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? {
            solvedFile = inputFile
            return null
        }
    }

    @Test
    fun `platesolve solves the selected reference frame`() {
        initTestRun()
        createFramesWithSharpestThird()
        val solver = FakePlateSolver()

        run(config(reference = AlignReference.Best, platesolve = true), solver)

        assertEquals("light3", solver.solvedFile!!.nameWithoutExtension)
        assertFalse(solver.solvedFile!!.path.contains("calibrated"), "the input frame should be solved: ${solver.solvedFile}")
    }
}
