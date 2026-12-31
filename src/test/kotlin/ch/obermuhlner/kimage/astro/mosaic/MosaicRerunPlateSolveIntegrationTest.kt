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
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.PlatesolveConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.astro.process.readStackedMetadata
import ch.obermuhlner.kimage.astro.process.stackedMetadataFile
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Plate solves and panel placements are kept: a rerun of a mosaic does not solve the panels again and never loses their placement. */
class MosaicRerunPlateSolveIntegrationTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val scale = 0.01
    private val offsets = listOf("p1" to 0.0, "p2" to 130.0, "p3" to 260.0)
    private val stars = syntheticStars(60, 460, 0.8, 0.7, maxPeak = 0.4)

    private fun wcsOf(offsetX: Double) = TanWcs(150.0, 30.0, 229.5 - offsetX, 79.5, -scale, 0.0, 0.0, -scale)

    private fun writeLights() {
        for ((name, offset) in offsets) for (index in 1..3) {
            val shifted = stars.map { SyntheticStar(it.x - offset, it.y, it.peak, it.redToGreen, it.blueToGreen) }
            val image: Image = syntheticStarField(shifted, 200, 160, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false)
            val file = workDir.resolve("$name/light_000$index.tif")
            file.parentFile.mkdirs()
            ImageWriter.write(image, file)
        }
    }

    private fun config(platesolve: Boolean) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_out", outputImageExtensions = mutableListOf("tif")),
        platesolve = PlatesolveConfig(enabled = platesolve),
        mosaic = MosaicConfig(enabled = true),
    )

    private val solved = mutableListOf<String>()

    /** Knows the sky position of every panel by the name of its directory. */
    private val solver = object : PlateSolver {
        override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? {
            val panel = inputFile.parentFile.parentFile.name.takeIf { name -> offsets.any { it.first == name } } ?: inputFile.parentFile.name
            val offset = offsets.firstOrNull { it.first == panel }?.second ?: return null
            solved += panel
            return wcsOf(offset).toMap(image.width, image.height)
        }
    }

    private fun run(config: ProcessConfig) {
        Thread.sleep(50) // a rewritten file gets a different modification time
        val process = AstroProcess(config)
        process.workingDirectory = workDir
        process.plateSolverFactory = { solver }
        process.processAstro()
    }

    private fun panelMetadataFile(name: String): File {
        val stacked = workDir.resolve("astro-process/panels/$name/stacked").listFiles().orEmpty()
            .single { it.extension == "fits" && "_stacked_" in it.name && "stacked-max" !in it.name }
        return stackedMetadataFile(stacked)
    }

    @Test
    fun `an unchanged rerun does not plate solve any panel again`() {
        writeLights()
        run(config(platesolve = true))
        assertTrue(solved.isNotEmpty(), "the first run solves the panels")
        solved.clear()

        run(config(platesolve = true))

        assertEquals(emptyList<String>(), solved)
    }

    @Test
    fun `an unchanged rerun does not rewrite the metadata of the panels`() {
        writeLights()
        run(config(platesolve = true))
        val before = offsets.associate { it.first to panelMetadataFile(it.first).let { f -> f.lastModified() to f.readText() } }

        run(config(platesolve = true))

        for ((name, _) in offsets) {
            val file = panelMetadataFile(name)
            assertEquals(before.getValue(name).first, file.lastModified(), "metadata of $name rewritten")
            assertEquals(before.getValue(name).second, file.readText())
        }
    }

    @Test
    fun `switching plate solving off after a solved run keeps the placement of the panels`() {
        writeLights()
        run(config(platesolve = true))

        run(config(platesolve = false))

        for ((name, _) in offsets) {
            val wcs = readStackedMetadata(panelMetadataFile(name)).wcs
            assertNotNull(wcs, "placement of $name lost")
        }
        assertTrue(workDir.resolve("astro-process/stacked").listFiles().orEmpty().any { it.name.startsWith("mosaic_stacked_") && it.extension == "fits" })
    }
}
