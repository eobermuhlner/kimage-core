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
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.astro.process.findStackedMetadataFile
import ch.obermuhlner.kimage.astro.process.readStackedMetadata
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Three panels of a synthetic star field with a fake WCS resolver, from the lights to the output image. */
class MosaicStitchIntegrationTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val panelWidth = 200
    private val panelHeight = 160
    private val scale = 0.01
    private val raCenter = 150.0
    private val decCenter = 30.0

    /** The panels are 130 pixels apart in x (70 pixels overlap), the star field is defined in the pixels of the first panel. */
    private val offsets = listOf("p1" to 0.0, "p2" to 130.0, "p3" to 260.0)
    private val stars = syntheticStars(60, 460, 0.8, 0.7, maxPeak = 0.4)

    /** The star field is the pixel grid of the first panel, a panel at [offsetX] sees the field shifted by it. */
    private fun wcsOf(offsetX: Double) =
        TanWcs(raCenter, decCenter, 229.5 - offsetX, 79.5, -scale, 0.0, 0.0, -scale)

    private fun writeLights() {
        for ((name, offset) in offsets) {
            val shifted = stars.map { SyntheticStar(it.x - offset, it.y, it.peak, it.redToGreen, it.blueToGreen) }
            val image: Image = syntheticStarField(shifted, panelWidth, panelHeight, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false)
            for (index in 1..3) {
                val file = workDir.resolve("$name/light_60.0s_000$index.tif")
                file.parentFile.mkdirs()
                ImageWriter.write(image, file)
            }
        }
    }

    private fun config() = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_{stackedCount}", outputImageExtensions = mutableListOf("tif")),
        mosaic = MosaicConfig(enabled = true),
    )

    private val fakeResolver = object : PanelWcsResolver {
        override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? =
            offsets.firstOrNull { it.first == panel.name }?.let { PanelPlacement(wcsOf(it.second), PlacementSource.PlateSolver, PlacementConfidence.Normal) }
    }

    @Test
    fun `three panels give one stitched image that flows into the output`() = stitchAndCheck(1.0)

    @Test
    fun `output scale one half halves the stitched image and the wcs still lines up with the stars`() = stitchAndCheck(0.5)

    private fun stitchAndCheck(outputScale: Double) {
        writeLights()

        val process = AstroProcess(config().also { it.mosaic = it.mosaic.copy(outputScale = outputScale) })
        process.workingDirectory = workDir
        process.panelWcsResolver = fakeResolver
        process.processAstro()

        // one stitched stack, the panel stacks stay in their directories
        val stackedDirectory = workDir.resolve("astro-process/stacked")
        val stitchedFiles = stackedDirectory.listFiles().orEmpty().filter { it.name.startsWith("mosaic_stacked_") && it.extension == "fits" }
        assertEquals(1, stitchedFiles.size, stitchedFiles.toString())
        val stitched = ImageReader.read(stitchedFiles.single())
        assertTrue(stitched.width in (455 * outputScale).toInt()..(470 * outputScale).toInt(), "width ${stitched.width}")
        assertTrue(stitched.height in (158 * outputScale).toInt()..(165 * outputScale).toInt(), "height ${stitched.height}")

        // the output stage ran on the stitched image
        val outputs = workDir.walkTopDown().filter { it.isFile }.toList()
        val output = outputs.firstOrNull { it.name.startsWith("mosaic_9") && it.extension == "tif" }
        assertNotNull(output, "output file in ${outputs.map { it.name }}")
        assertEquals(stitched.width, ImageReader.read(output!!).width)

        // the metadata has a TAN WCS and the counts of all panels
        val metadata = readStackedMetadata(findStackedMetadataFile(stackedDirectory, null))
        assertEquals(9, metadata.stackedCount)
        assertEquals("9x60s = 9m", metadata.tokens["integration"])
        val wcs = TanWcs.fromMap(metadata.wcs ?: error("no wcs"))
        assertNotNull(wcs)

        // a star of the star field lies at the position that the WCS predicts
        val brightStars = stars.sortedByDescending { it.peak }.take(8)
        var checked = 0
        for (star in brightStars) {
            // sky position of the star from the first panel, whose pixel grid is the star field
            val (ra, dec) = wcsOf(0.0).pixelToSky(star.x, star.y)
            val (px, py) = wcs!!.skyToPixel(ra, dec) ?: continue
            val cx = px.toInt()
            val cy = py.toInt()
            if (cx < 3 || cy < 3 || cx >= stitched.width - 3 || cy >= stitched.height - 3) continue
            var bestX = cx
            var bestY = cy
            var best = -1.0
            for (y in cy - 3..cy + 3) for (x in cx - 3..cx + 3) {
                val v = stitched[Channel.Green][y, x]
                if (v > best) { best = v; bestX = x; bestY = y }
            }
            assertTrue(kotlin.math.abs(bestX - px) <= 1.5 && kotlin.math.abs(bestY - py) <= 1.5, "star at ($px, $py) but the maximum is at ($bestX, $bestY)")
            checked++
        }
        assertTrue(checked >= 3, "checked $checked stars")
    }
}
