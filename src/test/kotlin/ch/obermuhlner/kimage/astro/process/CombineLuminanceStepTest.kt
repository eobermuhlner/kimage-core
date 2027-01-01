package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.lrgb.perceivedGray
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CombineLuminanceStepTest {

    @TempDir
    lateinit var workDir: File

    private val size = 16

    private fun colorImage(): Image = MatrixImage(
        DoubleMatrix(size, size) { row, col -> 0.1 + 0.8 * row * col / 225.0 },
        DoubleMatrix(size, size) { row, _ -> 0.05 + 0.5 * row / 15.0 },
        DoubleMatrix(size, size) { _, col -> 0.1 + 0.3 * col / 15.0 },
    )

    private fun enhance(image: Image, step: EnhanceStepConfig, sources: Map<String, Image> = emptyMap()): Image {
        val config = EnhanceConfig(steps = mutableListOf(step), histogram = HistogramConfig(enabled = false))
        val process = AstroProcess(ProcessConfig()).also { it.workingDirectory = workDir }
        return process.processEnhance(image, true, FormatConfig(outputImageExtension = "tif"), config, sources.toMutableMap())
    }

    private fun assertSame(expected: Image, actual: Image, tolerance: Double) {
        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            for (row in 0 until size) for (col in 0 until size) {
                assertEquals(expected[channel][row, col], actual[channel][row, col], tolerance, "$channel $row,$col")
            }
        }
    }

    @Test
    fun `decompose LRGB without any change returns the same image`() {
        val image = colorImage()
        assertSame(image, enhance(image, EnhanceStepConfig(decompose = DecomposeConfig(mode = DecomposeMode.LRGB))), 1e-5)
    }

    @Test
    fun `decompose LRGB combines a processed luminance with the original color`() {
        val image = colorImage()
        val brighter = enhance(image, EnhanceStepConfig(decompose = DecomposeConfig(
            mode = DecomposeMode.LRGB,
            luminance = BranchConfig("luminance", mutableListOf(EnhanceStepConfig(arcsinh = AsinhConfig(beta = 3.0)))),
        )))
        assertTrue(brighter.perceivedGray()[8, 8] > image.perceivedGray()[8, 8] + 0.05)
        assertTrue(brighter[Channel.Red][15, 15] > brighter[Channel.Blue][15, 15])
    }

    @Test
    fun `combineLuminance uses the named source`() {
        val image = colorImage()
        val ha = MatrixImage(DoubleMatrix(size, size) { row, _ -> 0.1 + 0.05 * row })
        val step = CombineLuminanceConfig(image = "ha", strength = 1.0, matchBrightness = false)
        val result = enhance(image, EnhanceStepConfig(combineLuminance = step), mapOf("ha" to ha)).perceivedGray()
        for (row in 0 until size) assertEquals(0.1 + 0.05 * row, result[row, 5], 1e-5)
    }

    @Test
    fun `combineLuminance with matchBrightness ignores the brightness of the source`() {
        val image = colorImage()
        fun result(factor: Double): Image {
            val source = MatrixImage(DoubleMatrix(size, size) { row, col -> factor * (1 + row * size + col) })
            return enhance(image, EnhanceStepConfig(combineLuminance = CombineLuminanceConfig(image = "ha", strength = 1.0)), mapOf("ha" to source))
        }
        assertSame(result(0.0005), result(0.003), 1e-3)
        val expected = image.perceivedGray().let { m -> (0 until size * size).map { m[it / size, it % size] }.average() }
        val actual = result(0.0005).perceivedGray().let { m -> (0 until size * size).map { m[it / size, it % size] }.average() }
        assertEquals(expected, actual, 0.01)
    }

    @Test
    fun `combineLuminance names a missing source, another size and a wrong strength`() {
        fun message(config: CombineLuminanceConfig) = assertThrows(Exception::class.java) {
            enhance(colorImage(), EnhanceStepConfig(combineLuminance = config), mapOf("small" to MatrixImage(DoubleMatrix(4, 4))))
        }.message!!
        assertTrue(message(CombineLuminanceConfig(image = "missing")).contains("'missing'"))
        assertTrue(message(CombineLuminanceConfig(image = "small")).contains("4x4"))
        assertTrue(message(CombineLuminanceConfig(image = "small", strength = 1.5)).contains("strength"))
    }

    @Test
    fun `combineLuminance defaults and type`() {
        assertEquals(CombineLuminanceConfig(image = "", strength = 0.5, matchBrightness = true, saturation = 1.0), CombineLuminanceConfig())
        assertEquals(EnhanceStepType.CombineLuminance, EnhanceStepConfig(combineLuminance = CombineLuminanceConfig()).type)
    }
}
