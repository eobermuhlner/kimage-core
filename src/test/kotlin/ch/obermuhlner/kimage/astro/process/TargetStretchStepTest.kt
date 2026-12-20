package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.StretchLook
import ch.obermuhlner.kimage.astro.color.levels
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import kotlin.random.Random

class TargetStretchStepTest {

    @TempDir
    lateinit var directory: File

    private fun linearImage(): Image {
        val random = Random(1)
        return MatrixImage(100, 100, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, _, _ ->
            DoubleMatrix(100, 100) { row, _ -> (if (row < 5) 0.5 else 0.02) + (random.nextDouble() - 0.5) * 0.002 }
        }
    }

    private fun run(config: TargetStretchConfig): Pair<Image, String> {
        val enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(targetStretch = config)), histogram = HistogramConfig(enabled = false))
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = directory
        val output = ByteArrayOutputStream()
        val originalOut = System.out
        System.setOut(PrintStream(output))
        try {
            return process.processEnhance(linearImage(), true, FormatConfig(), enhance) to output.toString()
        } finally {
            System.setOut(originalOut)
        }
    }

    @Test
    fun `look selects the targets and can be overridden`() {
        assertEquals(StretchLook.Natural, TargetStretchConfig().look)
        assertEquals(0.12, run(TargetStretchConfig()).first.levels().background, 0.005)
        assertEquals(0.22, run(TargetStretchConfig(look = StretchLook.FaintDetail)).first.levels().background, 0.005)
        assertEquals(0.3, run(TargetStretchConfig(targetBackground = 0.3)).first.levels().background, 0.005)
    }

    @Test
    fun `levels and solved curve are logged`() {
        val log = run(TargetStretchConfig()).second

        assertTrue(Regex("Levels after TargetStretch: background 0\\.1[12]\\d*, highlights 0\\.8\\d+").containsMatchIn(log), log)
        assertTrue(log.contains("asinh strength"), log)
    }

    @Test
    fun `targetStretch deserializes from YAML`() {
        val config = Yaml().loadAs(
            """
            steps:
              - targetStretch:
                  look: FaintDetail
                  targetHighlight: 0.9
            """.trimIndent(),
            EnhanceConfig::class.java
        )
        assertEquals(TargetStretchConfig(look = StretchLook.FaintDetail, targetHighlight = 0.9), config.steps[0].targetStretch)
        assertEquals(EnhanceStepType.TargetStretch, config.steps[0].type)
    }
}
