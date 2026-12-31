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
import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.astro.process.MosaicConfig
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** A rerun of a mosaic only repeats the panels and stages that are affected by a change. */
class MosaicIncrementalRerunIntegrationTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val scale = 0.01
    private val offsets = listOf("p1" to 0.0, "p2" to 130.0, "p3" to 260.0)
    private val stars = syntheticStars(60, 460, 0.8, 0.7, maxPeak = 0.4)

    private fun wcsOf(offsetX: Double) = TanWcs(150.0, 30.0, 229.5 - offsetX, 79.5, -scale, 0.0, 0.0, -scale)

    private fun writeLight(name: String, offset: Double, index: Int) {
        val shifted = stars.map { SyntheticStar(it.x - offset, it.y, it.peak, it.redToGreen, it.blueToGreen) }
        val image: Image = syntheticStarField(shifted, 200, 160, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false)
        val file = workDir.resolve("$name/light_000$index.tif")
        file.parentFile.mkdirs()
        ImageWriter.write(image, file)
    }

    private fun writeLights() {
        for ((name, offset) in offsets) for (index in 1..3) writeLight(name, offset, index)
    }

    private fun config(matchBackground: MatchBackground = MatchBackground.Plane) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_out", outputImageExtensions = mutableListOf("tif")),
        mosaic = MosaicConfig(enabled = true, matchBackground = matchBackground),
    )

    private val fakeResolver = object : PanelWcsResolver {
        override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? =
            offsets.firstOrNull { it.first == panel.name }?.let { PanelPlacement(wcsOf(it.second), PlacementSource.PlateSolver, PlacementConfidence.Normal) }
    }

    private fun run(config: ProcessConfig = config()) {
        Thread.sleep(50) // a rewritten file gets a different modification time
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        process.panelWcsResolver = fakeResolver
        process.processAstro()
    }

    /** Modification times of the files below [relative], without logs. */
    private fun times(relative: String): Map<String, Long> =
        workDir.resolve(relative).walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(workDir).path to it.lastModified() }.toSortedMap()

    /** The image and transform files of a panel (reports and metadata are written again by every run). */
    private fun panelTimes(name: String) = times("astro-process/panels/$name").filterKeys { it.substringAfterLast('.') in setOf("fits", "transform", "jpg") }
    private fun stitchTimes() = times("astro-process/stacked")
    private fun outputTimes() = workDir.walkTopDown().filter { it.isFile && it.name.startsWith("mosaic_out") }
        .associate { it.relativeTo(workDir).path to it.lastModified() }.toSortedMap()

    private fun assertUnchanged(before: Map<String, Long>, after: Map<String, Long>) {
        val changed = (before.keys + after.keys).filter { before[it] != after[it] }
        assertTrue(changed.isEmpty(), "rewritten or added or removed: $changed")
    }

    private fun assertOutputRewritten(before: Map<String, Long>) {
        val after = outputTimes()
        assertTrue(after.isNotEmpty())
        assertTrue(after.values.all { it > before.values.max() }, "output not rewritten: $after vs $before")
    }

    @Test
    fun `an unchanged rerun reprocesses no panel and does not rewrite the stitched image`() {
        writeLights()
        run()
        val panels = offsets.associate { it.first to panelTimes(it.first) }
        val stitch = stitchTimes()
        assertTrue(stitch.keys.any { it.endsWith(".fits") }, stitch.toString())

        run()

        for ((name, before) in panels) assertUnchanged(before, panelTimes(name))
        assertUnchanged(stitch, stitchTimes())
        // the output files are written again by the output stage of every run
    }

    @Test
    fun `adding a frame to one panel restacks only that panel and stitches again`() {
        writeLights()
        run()
        val p1 = panelTimes("p1")
        val p3 = panelTimes("p3")
        val stitch = stitchTimes()
        val output = outputTimes()

        writeLight("p2", 130.0, 4)
        run()

        assertUnchanged(p1, panelTimes("p1"))
        assertUnchanged(p3, panelTimes("p3"))
        assertTrue(panelTimes("p2").keys.any { it.contains("_stacked_4") }, panelTimes("p2").keys.toString())
        assertTrue(stitchTimes().keys.any { it.endsWith(".fits") })
        assertNotEquals(stitch, stitchTimes())
        assertOutputRewritten(output)
    }

    @Test
    fun `deleting the stacked output of a panel recomputes only that panel`() {
        writeLights()
        run()
        val p1 = panelTimes("p1")
        val p2 = panelTimes("p2")
        val stitch = stitchTimes()
        val output = outputTimes()

        workDir.resolve("astro-process/panels/p3/stacked").listFiles().orEmpty().forEach { it.delete() }
        run()

        assertUnchanged(p1, panelTimes("p1"))
        assertUnchanged(p2, panelTimes("p2"))
        assertTrue(panelTimes("p3").keys.any { it.contains("_stacked_3") && it.endsWith(".fits") })
        assertNotEquals(stitch, stitchTimes())
        assertOutputRewritten(output)
    }

    @Test
    fun `changing a mosaic setting stitches again without restacking the panels`() {
        writeLights()
        run()
        val panels = offsets.associate { it.first to panelTimes(it.first) }
        val stitch = stitchTimes()
        val output = outputTimes()

        run(config(MatchBackground.Offset))

        for ((name, before) in panels) assertUnchanged(before, panelTimes(name))
        assertNotEquals(stitch, stitchTimes())
        assertOutputRewritten(output)
    }
}
