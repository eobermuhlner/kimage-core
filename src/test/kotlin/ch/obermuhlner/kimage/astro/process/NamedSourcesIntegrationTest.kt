package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.exp
import kotlin.random.Random

/** Named sources are not processed: their stacked images are used if they exist, otherwise a warning is logged. */
class NamedSourcesIntegrationTest {

    @TempDir
    lateinit var workDir: File

    private val size = 80

    /** An image with a few round stars on a dark sky. */
    private fun starField(): Image {
        val random = Random(1)
        val stars = List(20) { Triple(random.nextDouble(8.0, size - 8.0), random.nextDouble(8.0, size - 8.0), random.nextDouble(0.3, 0.7)) }
        fun matrix() = DoubleMatrix(size, size) { row, col ->
            (0.05 + stars.sumOf { (x, y, peak) ->
                peak * exp(-((col - x) * (col - x) + (row - y) * (row - y)) / (2 * 1.5 * 1.5))
            }).coerceAtMost(1.0)
        }
        return MatrixImage(matrix(), matrix(), matrix())
    }

    private fun uniform(value: Double): Image {
        fun matrix() = DoubleMatrix(size, size) { _, _ -> value }
        return MatrixImage(matrix(), matrix(), matrix())
    }

    private fun run(sources: List<String>, vararg steps: EnhanceStepConfig) {
        for (index in 1..3) ImageWriter.write(starField(), workDir.resolve("light_$index.tif"))
        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false, searchParentDirectories = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Average),
            enhance = EnhanceConfig(steps = steps.toMutableList(), histogram = HistogramConfig(enabled = false)),
            annotate = AnnotateConfig(enabled = false),
            output = OutputFormatConfig(outputName = "result", outputImageExtensions = mutableListOf("tif")),
            sources = sources.map { SourceConfig(name = it) }.toMutableList(),
        )
        AstroProcess(config).also { it.workingDirectory = workDir }.processAstro()
    }

    private fun sourceDirectory(name: String) = workDir.resolve("astro-process/$name/stacked")

    private fun warnings(): List<String> =
        workDir.resolve("astro-process/logs").listFiles()!!.single().readLines().filter { it.contains("WARNING: Source ") }

    @Test
    fun `every source without a stacked image is named in one warning with the expected directory`() {
        // another image format than format.outputImageExtension is not found
        sourceDirectory("OIII").mkdirs()
        ImageWriter.write(uniform(0.2), sourceDirectory("OIII").resolve("stack.png"))

        run(listOf("Ha", "OIII"))

        val warnings = warnings()
        assertEquals(2, warnings.size, warnings.toString())
        for ((warning, name) in warnings.zip(listOf("Ha", "OIII"))) {
            assertTrue(warning.contains("'$name'"), warning)
            assertTrue(warning.contains(sourceDirectory(name).absoluteFile.normalize().path), warning)
            assertTrue(warning.contains("*.tif"), warning)
        }
        assertTrue(workDir.resolve("astro-process/output/result.tif").exists(), "the run continues")
    }

    @Test
    fun `an existing stacked image of a source is used without a warning`() {
        sourceDirectory("night2").mkdirs()
        ImageWriter.write(uniform(0.4), sourceDirectory("night2").resolve("stack.tif"))

        run(
            listOf("night2"),
            EnhanceStepConfig(stackSources = StackSourcesConfig(images = mutableListOf("main", "night2"), algorithm = StackAlgorithm.Average)),
        )

        assertEquals(emptyList<String>(), warnings())
        val main = ImageReader.read(workDir.resolve("astro-process/stacked/light_1_stacked_3.tif"))
        val result = ImageReader.read(workDir.resolve("astro-process/output/result.tif"))
        for (y in 0 until size step 7) {
            for (x in 0 until size step 7) {
                assertEquals((main[x, y, Channel.Red] + 0.4) / 2, result[x, y, Channel.Red], 1e-3, "$x,$y")
            }
        }
    }
}
