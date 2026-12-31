package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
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
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The mosaic report: placement, offset, scale and overlap residual per panel, and the skipped panels. */
class MosaicReportTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val stars = syntheticStars(40, 600, 0.8, 0.7, maxPeak = 0.4)
    private val offsets = listOf("p1" to 0.0, "p2" to 130.0, "p3" to 260.0, "p4" to 390.0)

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

    private val config = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_{stackedCount}", outputImageExtensions = mutableListOf("tif")),
        mosaic = MosaicConfig(enabled = true, onUnsolvedPanel = OnUnsolvedPanel.Skip),
    )

    private val resolver = object : PanelWcsResolver {
        override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? = when (panel.name) {
            "p3" -> PanelPlacement(wcsOf(260.0), PlacementSource.Header, PlacementConfidence.Lower)
            "p4" -> null
            else -> PanelPlacement(wcsOf(offsets.first { it.first == panel.name }.second), PlacementSource.PlateSolver, PlacementConfidence.Normal)
        }
    }

    private fun run() {
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        process.panelWcsResolver = resolver
        process.processAstro()
    }

    private fun reportFile() = workDir.resolve("astro-process/stacked/mosaic-report.tsv")

    @Test
    fun `report lists placed and skipped panels`() {
        writeLights()

        run()

        val rows = readMosaicReport(reportFile())
        assertEquals(listOf("p1", "p2", "p3", "p4"), rows.map { it.panel })

        val p1 = rows.first { it.panel == "p1" }
        assertEquals("placed", p1.status)
        assertEquals("PlateSolver", p1.source)
        assertEquals("Normal", p1.confidence)
        assertTrue(p1.offsetX != null && p1.offsetY != null)
        assertEquals(0.01 * 3600, p1.pixelScale!!, 1e-3)
        assertTrue(p1.residual != null && p1.residual!! >= 0.0, "p1 overlaps p2: ${p1.residual}")

        val p3 = rows.first { it.panel == "p3" }
        assertEquals("Header", p3.source)
        assertEquals("Lower", p3.confidence)

        val p4 = rows.first { it.panel == "p4" }
        assertEquals("skipped", p4.status)
        assertTrue(p4.reason.contains("placed"), p4.reason)
        assertEquals(null, p4.offsetX)
        // offsets increase to the right: p2 starts further right than p1 on the canvas
        assertTrue(rows.first { it.panel == "p2" }.offsetX!! > p1.offsetX!!)
    }

    @Test
    fun `the log prints a short summary`() {
        writeLights()

        run()

        val log = workDir.resolve("astro-process/logs").listFiles().orEmpty().joinToString("\n") { it.readText() }
        assertTrue(log.contains("Mosaic report") && log.contains("lower confidence"), log)
    }
}
