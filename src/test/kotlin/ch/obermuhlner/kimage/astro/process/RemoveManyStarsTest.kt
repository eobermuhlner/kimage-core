package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.Star
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.exp
import kotlin.random.Random

/** `removeStars` and the `Stars` mask use all stars, not only `align.maxStars` (100) like the alignment. */
class RemoveManyStarsTest {

    @TempDir
    lateinit var tempDir: File

    private val size = 320
    private val centers = (0 until 15).flatMap { row -> (0 until 15).map { col -> Pair(20 + col * 20, 20 + row * 20) } }

    private fun starField(): Image {
        val random = Random(1)
        val gray = FloatMatrix(size, size) { _, _ -> (0.05 + random.nextDouble() * 0.002).toFloat() }
        centers.forEachIndexed { index, (cx, cy) ->
            val peak = 0.4 + 0.4 * index / centers.size
            for (dy in -6..6) for (dx in -6..6) {
                gray[cy + dy, cx + dx] += peak * exp(-(dx * dx + dy * dy) / (2 * 1.5 * 1.5))
            }
        }
        return MatrixImage(size, size, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, _, _ -> gray.copy() }
    }

    private fun run(step: EnhanceStepConfig): Image {
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = tempDir
        val config = EnhanceConfig(
            steps = mutableListOf(step),
            histogram = HistogramConfig(enabled = false),
            enhancedOutputDirectory = "enhanced",
        )
        return process.processEnhance(starField(), true, FormatConfig(outputImageExtension = "tif"), config)
    }

    @Test
    fun `removeStars removes more stars than align maxStars`() {
        val result = run(EnhanceStepConfig(removeStars = RemoveStarsConfig(factor = 3.0)))
        assertEquals(0, centers.count { (x, y) -> result.getPixel(x, y, Channel.Red) > 0.2 }, "remaining stars")
    }

    private fun star(width: Double, height: Double = width) = Star(10.0, 10.0, 0.5, width, height)

    @Test
    fun `large and elongated detections are not stars`() {
        val stars = List(20) { star(6.0) } + star(40.0) + star(10.0, 5.0)
        val others = listOf(star(200.0, 180.0), star(45.0, 10.0), star(10.0, 60.0))
        assertEquals(stars, withoutExtendedObjects(stars + others))
    }

    @Test
    fun `large detections are only stars if they are bright`() {
        val stars = List(20) { star(6.0) } + star(6.0).copy(brightness = 0.2) + star(40.0).copy(brightness = 0.95)
        val galaxy = listOf(star(25.0, 20.0).copy(brightness = 0.25), star(14.0, 13.0).copy(brightness = 0.6))
        assertEquals(stars, withoutExtendedObjects(stars + galaxy))
    }

    @Test
    fun `nothing is dropped if there are too few detections to know the star size`() {
        val stars = listOf(star(3.0), star(3.0), star(100.0))
        assertEquals(stars, withoutExtendedObjects(stars))
    }

    @Test
    fun `the Stars mask contains more stars than align maxStars`() {
        val darken = BranchConfig(name = "inside", steps = mutableListOf(EnhanceStepConfig(quantize = QuantizeConfig(levels = 2))))
        val result = run(EnhanceStepConfig(maskedProcess = MaskedProcessConfig(mask = MaskConfig(source = MaskSource.Stars, blur = 0), insideMask = darken)))
        // quantized to 0 or 0.5, unlike the peaks of the stars
        val unchanged = centers.count { (x, y) -> result.getPixel(x, y, Channel.Red).let { it > 0.01 && kotlin.math.abs(it - 0.5) > 0.001 } }
        assertEquals(0, unchanged, "stars outside of the mask")
    }
}
