package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.RadialVignette
import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.mosaic.Panel
import ch.obermuhlner.kimage.astro.mosaic.PanelPlacement
import ch.obermuhlner.kimage.astro.mosaic.PanelWcsResolver
import ch.obermuhlner.kimage.astro.mosaic.PlacementConfidence
import ch.obermuhlner.kimage.astro.mosaic.PlacementSource
import ch.obermuhlner.kimage.astro.mosaic.TanWcs
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.math.median
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Without flat frames the vignette is measured from the sky background of the light frames with `calibrate.vignette.fromLights`. */
class VignetteFromLightsIntegrationTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val width = 200
    private val height = 160
    private val vignette = RadialVignette(0.5, 0.5, -0.3, -0.1)
    private val stars = syntheticStars(60, 460, 0.8, 0.7, maxPeak = 0.4)

    private fun vignettedLight(offset: Double): Image {
        val shifted = stars.map { SyntheticStar(it.x - offset, it.y, it.peak, it.redToGreen, it.blueToGreen) }
        val image = syntheticStarField(shifted, width, height, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false)
        for (channel in image.channels) {
            image[channel].applyEach { row, col, value -> value * vignette.factor(col, row, width, height) }
        }
        return image
    }

    private fun writeLights(directory: String, offset: Double) {
        for (index in 1..3) {
            val file = workDir.resolve("$directory/light_000$index.tif")
            file.parentFile.mkdirs()
            ImageWriter.write(vignettedLight(offset), file)
        }
    }

    private fun config(fromLights: Boolean, mosaic: Boolean = false) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false, vignette = VignetteConfig(fromLights = fromLights)),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "out", outputImageExtensions = mutableListOf("tif")),
        mosaic = MosaicConfig(enabled = mosaic),
    )

    private fun run(config: ProcessConfig): AstroProcess {
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        process.panelWcsResolver = object : PanelWcsResolver {
            override fun resolve(panel: Panel, stackedFile: File, image: Image) =
                PanelPlacement(TanWcs(150.0, 30.0, 99.5, 79.5, -0.01, 0.0, 0.0, -0.01), PlacementSource.PlateSolver, PlacementConfidence.Normal)
        }
        process.processAstro()
        return process
    }

    /** Median brightness of the corners divided by the median brightness of the center. */
    private fun cornerToCenter(file: File): Double {
        val matrix = ImageReader.read(file)[Channel.Red]
        fun region(rows: IntRange, cols: IntRange) = rows.flatMap { r -> cols.map { c -> matrix[r, c] } }.median()
        val corner = listOf(
            region(0..15, 0..15), region(0..15, width - 16 until width),
            region(height - 16 until height, 0..15), region(height - 16 until height, width - 16 until width),
        ).average()
        return corner / region(height / 2 - 8..height / 2 + 8, width / 2 - 8..width / 2 + 8)
    }

    private fun calibratedFile(path: String) = workDir.resolve(path).listFiles().orEmpty().first { it.extension == "tif" || it.extension == "fits" }

    @Test
    fun `the vignette of the lights stays without the option`() {
        writeLights(".", 0.0)

        run(config(fromLights = false))

        val expected = cornerToCenter(workDir.resolve("light_0001.tif"))
        assertTrue(expected < 0.75, "the lights have a vignette: $expected")
        assertEquals(expected, cornerToCenter(calibratedFile("astro-process/calibrated")), 0.02)
    }

    @Test
    fun `the vignette is measured from the lights and corrected`() {
        writeLights(".", 0.0)

        run(config(fromLights = true))

        assertEquals(1.0, cornerToCenter(calibratedFile("astro-process/calibrated")), 0.05)
    }

    @Test
    fun `the lights of all panels of a mosaic share one measured vignette`() {
        writeLights("p1", 0.0)
        writeLights("p2", 130.0)

        run(config(fromLights = true, mosaic = true))

        for (panel in listOf("p1", "p2")) {
            assertEquals(1.0, cornerToCenter(calibratedFile("astro-process/panels/$panel/calibrated")), 0.05, panel)
        }
    }

    @Test
    fun `frames that were calibrated without the vignette are calibrated again when it is measured later`() {
        writeLights(".", 0.0)
        run(config(fromLights = false))
        assertTrue(cornerToCenter(calibratedFile("astro-process/calibrated")) < 0.75)

        run(config(fromLights = true))

        assertEquals(1.0, cornerToCenter(calibratedFile("astro-process/calibrated")), 0.05)
        // the aligned and stacked frames follow
        val stacked = workDir.resolve("astro-process/stacked").listFiles().orEmpty().first { "_stacked_3" in it.name && it.extension == "tif" }
        assertEquals(1.0, cornerToCenter(stacked), 0.05)
    }

    @Test
    fun `an unchanged rerun with a measured vignette does not calibrate the frames again`() {
        writeLights(".", 0.0)
        run(config(fromLights = true))
        val before = workDir.resolve("astro-process/calibrated").listFiles().orEmpty().filter { it.extension == "tif" }.associate { it.name to it.lastModified() }
        Thread.sleep(50)

        run(config(fromLights = true))

        val after = workDir.resolve("astro-process/calibrated").listFiles().orEmpty().filter { it.extension == "tif" }.associate { it.name to it.lastModified() }
        assertEquals(before, after)
    }

    @Test
    fun `fromLights is a documented key with default false`() {
        assertEquals(false, VignetteConfig().fromLights)
        assertTrue(VignetteConfig(fromLights = true).fromLights)
    }
}
