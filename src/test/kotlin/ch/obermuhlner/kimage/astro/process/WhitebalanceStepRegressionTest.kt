package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The pixels were recorded with version 2.1.0, before the type Stars was added. They must never change. */
class WhitebalanceStepRegressionTest {

    @TempDir
    lateinit var tempDir: File

    private val colorChannels = listOf(Channel.Red, Channel.Green, Channel.Blue)

    /** 4x3 pixels, one of them above the default valueRangeMax of 0.9. */
    private fun testImage(): Image = MatrixImage(4, 3, colorChannels) { channel, rows, cols ->
        val factor = when (channel) { Channel.Red -> 0.9; Channel.Green -> 1.0; else -> 0.5 }
        FloatMatrix(rows, cols) { row, col ->
            val v = if (row == 1 && col == 2) 0.95 else 0.1 + 0.03 * row + 0.017 * col * col
            (v * factor + 0.001 * channel.ordinal * col).toFloat()
        }
    }

    private fun assertStep(config: WhitebalanceConfig, vararg expected: String) {
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = tempDir
        val enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(whitebalance = config)), histogram = HistogramConfig(enabled = false))
        val result = process.processEnhance(testImage(), true, FormatConfig(outputImageExtension = "tif"), enhance)

        val actual = colorChannels.map { channel ->
            (0 until 12).joinToString(" ") { result[it % 4, it / 4, channel].toFloat().toString() }
        }
        assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
    }

    @Test
    fun `Global gives the same pixels as before`() {
        assertStep(
            WhitebalanceConfig(type = WhitebalanceType.Global),
            "0.09855073 0.11530435 0.16556522 0.24933334 0.12811594 0.14486957 0.9362319 0.27889857 0.15768115 0.17443478 0.22469565 0.30846375",
            "0.1 0.118 0.17 0.256 0.13 0.148 0.952 0.286 0.16 0.178 0.23 0.316",
            "0.0952381 0.1152381 0.16761905 0.25238094 0.123809524 0.14380953 0.912381 0.28095236 0.15238096 0.17238095 0.22476192 0.30952382",
        )
    }

    @Test
    fun `Local gives the same pixels as before`() {
        assertStep(
            WhitebalanceConfig(type = WhitebalanceType.Local, fixPoints = FixPointsConfig(borderDistance = 1), localMedianRadius = 1),
            "0.100877196 0.118026316 0.16947368 0.25521928 0.13114035 0.14828949 0.9583334 0.28548247 0.1614035 0.17855263 0.23 0.3157456",
            "0.1 0.118 0.17 0.256 0.13 0.148 0.952 0.286 0.16 0.178 0.23 0.316",
            "0.09745763 0.11792373 0.17152542 0.2582627 0.12669492 0.147161 0.93364406 0.2875 0.1559322 0.1763983 0.23 0.3167373",
        )
    }

    @Test
    fun `Custom gives the same pixels as before`() {
        assertStep(
            WhitebalanceConfig(type = WhitebalanceType.Custom, customRed = 1.5, customGreen = 0.9, customBlue = 1.8),
            "0.135 0.15795 0.2268 0.34155 0.1755 0.19845 1.2825 0.38205 0.21599999 0.23895 0.3078 0.42254996",
            "0.09 0.1062 0.153 0.23040001 0.117 0.1332 0.8568 0.2574 0.144 0.1602 0.207 0.28440002",
            "0.09 0.108899996 0.1584 0.23849998 0.117 0.13589999 0.8622 0.26549998 0.144 0.1629 0.2124 0.2925",
        )
    }
}
