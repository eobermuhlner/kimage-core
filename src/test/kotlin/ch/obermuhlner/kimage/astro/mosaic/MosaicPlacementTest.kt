package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.astro.process.AlignConfig
import ch.obermuhlner.kimage.astro.process.AstroProcess
import ch.obermuhlner.kimage.astro.process.CalibrateConfig
import ch.obermuhlner.kimage.astro.process.DebayerConfig
import ch.obermuhlner.kimage.astro.process.EnhanceConfig
import ch.obermuhlner.kimage.astro.process.FormatConfig
import ch.obermuhlner.kimage.astro.process.FrameRejectConfig
import ch.obermuhlner.kimage.astro.process.HistogramConfig
import ch.obermuhlner.kimage.astro.process.MosaicConfig
import ch.obermuhlner.kimage.astro.process.OnUnsolvedPanel
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.SessionConfig
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Placement of the panels: plate solver with header hint, header WCS, and the policy for unplaceable panels. */
class MosaicPlacementTest {

    @TempDir
    lateinit var tempDir: File

    private val panel = Panel("p1", emptyList())
    private val known = TanWcs(150.0, 30.0, 99.5, 79.5, -0.01, 0.0, 0.0, -0.01)

    private fun image(): Image = MatrixImage(200, 160, listOf(Channel.Gray), listOf(FloatMatrix(160, 200)))

    private fun stackedFile(header: Map<String, String>): File {
        val file = tempDir.resolve("p1_stacked_3.fits")
        writeFitsWithWcs(image(), header, file)
        return file
    }

    private class FakeSolver(val result: Map<String, String>?) : PlateSolver {
        var calls = 0
        var ra: Double? = null
        var dec: Double? = null
        override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? {
            calls++
            ra = searchRa
            dec = searchDec
            return result
        }
    }

    @Test
    fun `solver result is used and receives the header RA and DEC as hint`() {
        val file = stackedFile(mapOf("RA" to "150.5", "DEC" to "30.25"))
        val solver = FakeSolver(known.toMap(200, 160))
        val resolver = SolverPanelWcsResolver(solver, tempDir)

        val placement = resolver.resolve(panel, file, image())!!

        assertEquals(known, placement.wcs)
        assertEquals(PlacementSource.PlateSolver, placement.source)
        assertEquals(PlacementConfidence.Normal, placement.confidence)
        assertEquals(150.5, solver.ra!!, 1e-9)
        assertEquals(30.25, solver.dec!!, 1e-9)
    }

    @Test
    fun `sexagesimal OBJCTRA and OBJCTDEC are converted to degrees for the hint`() {
        val file = stackedFile(mapOf("OBJCTRA" to "10 00 00", "OBJCTDEC" to "-30 30 00"))
        val solver = FakeSolver(known.toMap(200, 160))

        SolverPanelWcsResolver(solver, tempDir).resolve(panel, file, image())

        assertEquals(150.0, solver.ra!!, 1e-6)
        assertEquals(-30.5, solver.dec!!, 1e-6)
    }

    @Test
    fun `the first light frame of the panel supplies the hint if the stack has none`() {
        val lights = tempDir.resolve("lights/p1").also { it.mkdirs() }
        writeFitsWithWcs(image(), mapOf("RA" to "12.5", "DEC" to "-7.5"), lights.resolve("light_0001.fits"))
        val file = stackedFile(emptyMap())
        val solver = FakeSolver(null)
        val withDirectory = Panel("p1", listOf(SessionConfig(name = "p1", directory = "lights/p1")))

        SolverPanelWcsResolver(solver, tempDir).resolve(withDirectory, file, image())

        assertEquals(12.5, solver.ra!!, 1e-9)
        assertEquals(-7.5, solver.dec!!, 1e-9)
    }

    @Test
    fun `solver failure falls back to the header WCS with lower confidence`() {
        val file = stackedFile(known.toMap(200, 160).filterKeys { it.startsWith("C") && it != "CTYPE1" && it != "CTYPE2" })
        val solver = FakeSolver(null)
        val resolver = FallbackPanelWcsResolver(SolverPanelWcsResolver(solver, tempDir), HeaderPanelWcsResolver())

        val placement = resolver.resolve(panel, file, image())!!

        assertEquals(1, solver.calls)
        assertEquals(PlacementSource.Header, placement.source)
        assertEquals(PlacementConfidence.Lower, placement.confidence)
        assertEquals(known.crval1, placement.wcs.crval1, 1e-9)
        assertEquals(known.cd11, placement.wcs.cd11, 1e-9)
    }

    @Test
    fun `solver failure without coordinates in the header gives no placement`() {
        val file = stackedFile(emptyMap())
        val resolver = FallbackPanelWcsResolver(SolverPanelWcsResolver(FakeSolver(null), tempDir), HeaderPanelWcsResolver())

        assertNull(resolver.resolve(panel, file, image()))
    }

    @Test
    fun `incomplete solver result is treated as failure`() {
        val file = stackedFile(emptyMap())
        val resolver = SolverPanelWcsResolver(FakeSolver(mapOf("CRVAL1" to "1.0")), tempDir)

        assertNull(resolver.resolve(panel, file, image()))
    }

    // ---- policy, from the lights to the stitched image

    private val workDir: File get() = tempDir.resolve("target")
    private val stars = syntheticStars(40, 460, 0.8, 0.7, maxPeak = 0.4)
    private val offsets = listOf("p1" to 0.0, "p2" to 130.0, "p3" to 260.0)

    private fun wcsOf(offsetX: Double) = TanWcs(150.0, 30.0, 229.5 - offsetX, 79.5, -0.01, 0.0, 0.0, -0.01)

    private fun writeLights() {
        for ((name, offset) in offsets) {
            val shifted = stars.map { SyntheticStar(it.x - offset, it.y, it.peak, it.redToGreen, it.blueToGreen) }
            val image = syntheticStarField(shifted, 200, 160, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false)
            for (index in 1..3) {
                val file = workDir.resolve("$name/light_000$index.tif")
                file.parentFile.mkdirs()
                ImageWriter.write(image, file)
            }
        }
    }

    private fun config(policy: OnUnsolvedPanel) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_{stackedCount}", outputImageExtensions = mutableListOf("tif")),
        mosaic = MosaicConfig(enabled = true, onUnsolvedPanel = policy),
    )

    private fun resolverWithout(unplaceable: Set<String>) = object : PanelWcsResolver {
        override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? =
            if (panel.name in unplaceable) null
            else PanelPlacement(wcsOf(offsets.first { it.first == panel.name }.second), PlacementSource.PlateSolver, PlacementConfidence.Normal)
    }

    private fun stitchedFiles() = workDir.resolve("astro-process/stacked").listFiles().orEmpty().filter { it.name.startsWith("mosaic_stacked_") && it.extension == "fits" }

    private fun logText() = workDir.resolve("astro-process/logs").listFiles().orEmpty().joinToString("\n") { it.readText() }

    private fun run(policy: OnUnsolvedPanel, unplaceable: Set<String>) {
        val process = AstroProcess(config(policy))
        process.workingDirectory = workDir
        process.panelWcsResolver = resolverWithout(unplaceable)
        process.processAstro()
    }

    @Test
    fun `skip policy warns with the panel name and stitches the other panels`() {
        writeLights()

        run(OnUnsolvedPanel.Skip, setOf("p3"))

        assertTrue(logText().lines().any { it.contains("WARNING") && it.contains("p3") }, logText())
        val stitched = stitchedFiles()
        assertEquals(1, stitched.size)
        assertEquals("mosaic_stacked_2.fits", stitched.single().name)
    }

    @Test
    fun `abort policy fails naming the panel and writes no stitched image`() {
        writeLights()

        val error = assertThrows<IllegalStateException> { run(OnUnsolvedPanel.Abort, setOf("p2")) }

        assertTrue(error.message!!.contains("p2"), error.message)
        assertTrue(stitchedFiles().isEmpty())
    }

    @Test
    fun `all panels unplaceable fails under skip and abort`() {
        writeLights()
        for (policy in OnUnsolvedPanel.entries) {
            val error = assertThrows<IllegalStateException> { run(policy, setOf("p1", "p2", "p3")) }
            assertTrue(error.message!!.contains("p1") && error.message!!.contains("p3"), error.message)
            assertTrue(stitchedFiles().isEmpty())
        }
    }
}
