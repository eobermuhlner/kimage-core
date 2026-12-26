package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StackSourcesWeightsTest {

    @TempDir
    lateinit var workDir: File

    private fun uniform(value: Double): Image =
        MatrixImage(4, 4, Channel.Red, Channel.Green, Channel.Blue).also { image ->
            image.channels.forEach { channel -> image[channel].applyEach { _, _, _ -> value } }
        }

    private fun stackSources(algorithm: StackAlgorithm, weights: List<Double>?): Double {
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = workDir
        val step = EnhanceStepConfig(stackSources = StackSourcesConfig(
            images = mutableListOf("night1", "night2"),
            algorithm = algorithm,
            weights = weights?.toMutableList(),
        ))
        val result = process.processEnhance(
            uniform(0.0),
            true,
            FormatConfig(),
            EnhanceConfig(steps = mutableListOf(step), histogram = HistogramConfig(enabled = false)),
            mutableMapOf("night1" to uniform(0.2), "night2" to uniform(0.6)),
        )
        return result[1, 1, Channel.Red]
    }

    @Test
    fun `weights are used`() {
        // (3 * 0.2 + 1 * 0.6) / 4
        assertEquals(0.3, stackSources(StackAlgorithm.Average, listOf(3.0, 1.0)), 0.0001)
    }

    @Test
    fun `without weights all sources are equal`() {
        assertEquals(0.4, stackSources(StackAlgorithm.Average, null), 0.0001)
    }

    @Test
    fun `an algorithm without weights still stacks`() {
        assertEquals(0.4, stackSources(StackAlgorithm.Median, listOf(3.0, 1.0)), 0.0001)
    }

    @Test
    fun `the number of weights must match the images`() {
        val e = assertThrows<IllegalArgumentException> { stackSources(StackAlgorithm.Average, listOf(1.0)) }
        assertTrue(e.message!!.contains("stackSources.weights"), e.message)
    }
}
