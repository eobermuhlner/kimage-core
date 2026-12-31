package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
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
import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.astro.process.MosaicConfig
import ch.obermuhlner.kimage.astro.process.OnUnsolvedPanel
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.SessionConfig
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.File

/** Mosaic configuration, panel discovery and the per-panel stacks. */
class MosaicPanelsTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val width = 200
    private val height = 160
    private val stars = syntheticStars(40, width, 0.8, 0.7)

    private fun writeLights(directory: String, count: Int, shift: Double = 0.0) {
        for (index in 1..count) {
            val moved = stars.map { SyntheticStar(it.x + shift + index, it.y - index / 2.0, it.peak, it.redToGreen, it.blueToGreen) }
            val image: Image = syntheticStarField(moved, width, height, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false, noise = 0.001)
            val file = tempDir.resolve("target/$directory/light_000$index.tif")
            file.parentFile.mkdirs()
            ImageWriter.write(image, file)
        }
    }

    private fun config(mosaic: MosaicConfig = MosaicConfig(enabled = true), algorithm: StackAlgorithm = StackAlgorithm.Average) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = algorithm),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_{firstInput}", outputImageExtensions = mutableListOf("tif")),
        mosaic = mosaic,
    )

    private fun run(config: ProcessConfig) {
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        // the panels are the subject of these tests, the stitching only needs some position
        process.panelWcsResolver = object : PanelWcsResolver {
            override fun resolve(panel: Panel, stackedFile: File, image: Image) = PanelPlacement(
                TanWcs(150.0, 30.0, (image.width - 1) / 2.0, (image.height - 1) / 2.0, -0.01, 0.0, 0.0, -0.01),
                PlacementSource.PlateSolver,
                PlacementConfidence.Normal,
            )
        }
        process.processAstro()
    }

    private fun stacked(panel: String): List<File> =
        workDir.resolve("astro-process/panels/$panel/stacked").listFiles { f -> f.extension == "fits" && "_stacked_" in f.name }.orEmpty().sorted()

    @Test
    fun `mosaic defaults match the specification`() {
        val mosaic = ProcessConfig().mosaic
        assertFalse(mosaic.enabled)
        assertEquals(null, mosaic.panels)
        assertEquals(OnUnsolvedPanel.Skip, mosaic.onUnsolvedPanel)
        assertTrue(mosaic.normalizeScale)
        assertEquals(MatchBackground.Plane, mosaic.matchBackground)
        assertEquals(1.0, mosaic.outputScale)
        assertEquals(Resampling.Lanczos3, mosaic.resampling)
    }

    @Test
    fun `mosaic section is parsed from yaml`() {
        val config = Yaml().loadAs(
            """
            mosaic:
              enabled: true
              onUnsolvedPanel: Abort
              matchBackground: Offset
              normalizeScale: false
              outputScale: 0.5
              panels:
                - name: b
                  directory: pb
            """.trimIndent(),
            ProcessConfig::class.java
        )
        assertTrue(config.mosaic.enabled)
        assertEquals(OnUnsolvedPanel.Abort, config.mosaic.onUnsolvedPanel)
        assertEquals(MatchBackground.Offset, config.mosaic.matchBackground)
        assertFalse(config.mosaic.normalizeScale)
        assertEquals(0.5, config.mosaic.outputScale)
        assertEquals("pb", config.mosaic.panels!![0].directory)
    }

    @Test
    fun `panels are discovered from the subdirectories with frames in alphabetical order`() {
        writeLights("p2", 3)
        writeLights("p1", 3)
        tempDir.resolve("target/flat").mkdirs() // no frames
        writeLights("astro-process/aligned", 1) // never a panel

        val panels = findPanels(workDir, config())

        assertEquals(listOf("p1", "p2"), panels.map { it.name })
        assertEquals(workDir.resolve("p1").canonicalFile, workDir.resolve(panels[0].sessions.single().directory).canonicalFile)
    }

    @Test
    fun `explicit panels override the discovery and control names and order`() {
        writeLights("p1", 3)
        writeLights("p2", 3)
        val mosaic = MosaicConfig(enabled = true, panels = mutableListOf(
            SessionConfig(name = "second", directory = "p2"),
            SessionConfig(name = "first", directory = "p1"),
        ))

        assertEquals(listOf("second", "first"), findPanels(workDir, config(mosaic)).map { it.name })
    }

    @Test
    fun `no panels is an error naming mosaic`() {
        workDir.mkdirs()
        val error = assertThrows<IllegalStateException> { findPanels(workDir, config()) }
        assertTrue(error.message!!.contains("mosaic"), error.message)
    }

    @Test
    fun `outputScale out of range names the key`() {
        writeLights("p1", 3)
        for (scale in listOf(0.0, -1.0, 1.5)) {
            val error = assertThrows<IllegalArgumentException> { run(config(MosaicConfig(enabled = true, outputScale = scale))) }
            assertTrue(error.message!!.contains("mosaic.outputScale"), error.message)
        }
    }

    @Test
    fun `mosaic combined with sessions names the keys`() {
        writeLights("p1", 3)
        val config = config().apply { sessions = mutableListOf(SessionConfig(name = "n", directory = "p1")) }
        val error = assertThrows<IllegalArgumentException> { run(config) }
        assertTrue(error.message!!.contains("mosaic") && error.message!!.contains("sessions"), error.message)
    }

    @Test
    fun `every panel is stacked into its own directory`() {
        writeLights("p1", 3)
        writeLights("p2", 3, shift = 5.0)
        writeLights("p3", 3, shift = -5.0)

        run(config())

        for (panel in listOf("p1", "p2", "p3")) {
            assertEquals(1, stacked(panel).size, "stacked $panel")
            assertTrue(workDir.resolve("astro-process/panels/$panel/aligned").isDirectory)
            assertTrue(workDir.resolve("astro-process/panels/$panel/calibrated").isDirectory)
        }
        assertFalse(workDir.resolve("astro-process/stacked").listFiles().orEmpty().any { it.extension == "tif" })
    }

    @Test
    fun `a panel with three frames gives a valid stack with the default median`() {
        writeLights("p1", 3)

        run(config(algorithm = StackAlgorithm.Median))

        val image = ImageReader.read(stacked("p1").single())
        assertEquals(width, image.width)
        assertEquals(height, image.height)
    }

    @Test
    fun `explicit panels are stacked under their names`() {
        writeLights("p1", 3)
        writeLights("p2", 3)
        val mosaic = MosaicConfig(enabled = true, panels = mutableListOf(SessionConfig(name = "only", directory = "p2")))

        run(config(mosaic))

        assertEquals(1, stacked("only").size)
        assertTrue(stacked("p1").isEmpty())
    }

    @Test
    fun `without mosaic the frames are stacked as before`() {
        writeLights(".", 3)

        run(config(MosaicConfig(enabled = false)))

        assertTrue(workDir.resolve("astro-process/stacked").listFiles().orEmpty().any { it.name.endsWith("_stacked_3.tif") })
        assertFalse(workDir.resolve("astro-process/panels").exists())
    }
}
