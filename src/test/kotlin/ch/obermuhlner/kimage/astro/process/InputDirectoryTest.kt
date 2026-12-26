package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The light frames are read from `format.inputDirectory`, everything else stays relative to the working directory. */
class InputDirectoryTest {

    @TempDir
    lateinit var workDir: File

    private fun writeFrame(path: String, value: Double) {
        val file = workDir.resolve(path)
        file.parentFile.mkdirs()
        val image = MatrixImage(40, 40, Channel.Gray)
        image[Channel.Gray].applyEach { _, _, _ -> value }
        ImageWriter.write(image, file)
    }

    private fun process(inputDirectory: String): AstroProcess {
        val process = AstroProcess(ProcessConfig(
            format = FormatConfig(inputDirectory = inputDirectory, debayer = DebayerConfig(enabled = false, cleanupBadPixels = false)),
            calibrate = CalibrateConfig(searchParentDirectories = false, pedestal = 0.0),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Average),
            enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
            output = OutputFormatConfig(outputName = "out", outputImageExtensions = mutableListOf("tif")),
        ))
        process.workingDirectory = workDir
        return process
    }

    @Test
    fun `process reads the light frames from the input directory`() {
        writeFrame("light/light1.fit", 0.5)
        writeFrame("stray.fit", 0.9)
        writeFrame("bias/bias1.fit", 0.1)

        process("light").processAstro()

        assertEquals(listOf("light1.tif"), workDir.resolve("astro-process/calibrated").list()!!.toList())
        // the calibration directory is relative to the working directory: 0.5 - 0.1
        val output = ImageReader.read(workDir.resolve("astro-process/output/out.tif"))
        assertEquals(0.4, output[20, 20, output.channels[0]], 0.001)
        assertFalse(workDir.resolve("light/astro-process").exists())
    }

    @Test
    fun `process accepts an absolute input directory`() {
        writeFrame("elsewhere/light1.fit", 0.5)

        process(workDir.resolve("elsewhere").absolutePath).processAstro()

        assertTrue(workDir.resolve("astro-process/calibrated/light1.tif").exists())
    }

    @Test
    fun `stars analyzes the light frames of the input directory`() {
        writeFrame("light/light1.fit", 0.5)
        writeFrame("stray.fit", 0.9)

        val analysis = process("light").imageAnalysis()

        assertEquals(listOf("light1.fit"), analysis.frames.map { it.first.name })
    }

    @Test
    fun `a missing input directory is reported`() {
        writeFrame("stray.fit", 0.9)

        val e = assertThrows<IllegalStateException> { process("missing").processAstro() }

        assertTrue(e.message!!.contains(workDir.resolve("missing").absoluteFile.normalize().path), e.message)
    }
}
