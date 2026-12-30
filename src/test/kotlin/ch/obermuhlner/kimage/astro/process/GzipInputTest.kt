package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.zip.GZIPOutputStream

/** Gzip compressed frames (`.fit.gz`) are used like uncompressed `.fit` frames. */
class GzipInputTest : AbstractAstroProcessIntegrationTest() {

    private fun writeGzipFit(path: String, value: Double) {
        val plain = File(testDir, "tmp.fit")
        val image = MatrixImage(40, 40, Channel.Gray)
        image[Channel.Gray].applyEach { _, _, _ -> value }
        ImageWriter.write(image, plain)
        val gz = File(testDir, path)
        gz.parentFile.mkdirs()
        GZIPOutputStream(gz.outputStream()).use { out -> plain.inputStream().use { it.copyTo(out) } }
        plain.delete()
    }

    @Test
    fun `init detects gzip fits light frames`() {
        initTestRun()
        writeGzipFit("Light_M42_0001.fit.gz", 0.1)
        writeGzipFit("Light_M42_0002.fit.gz", 0.1)
        writeGzipFit("Light_M42_0003.fit.gz", 0.1)

        val detection = detectSmartInitConfig(testDir)

        assertEquals("fit", detection.inputExtension)
        assertEquals(3, detection.lightFileCount)
        assertEquals(listOf("Light_M42_0001", "Light_M42_0002", "Light_M42_0003"), detection.lightFileNames.sorted())
    }

    @Test
    fun `process reads gzip fits light frames and names outputs without the fit suffix`() {
        initTestRun()
        writeGzipFit("light1.fit.gz", 0.2)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "fit", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false, cleanupBadPixels = false)),
            calibrate = CalibrateConfig(inputImageExtension = "fit", searchParentDirectories = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(reject = FrameRejectConfig(enabled = false), autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        assertTrue(File(testDir, "astro-process/calibrated/light1.tif").exists())
        val stacked = File(testDir, "astro-process/stacked").list()!!.sorted()
        assertEquals(listOf("light1_stacked-max_1.tif", "light1_stacked_1.json", "light1_stacked_1.tif", "stack-settings.txt"), stacked)
    }
}
