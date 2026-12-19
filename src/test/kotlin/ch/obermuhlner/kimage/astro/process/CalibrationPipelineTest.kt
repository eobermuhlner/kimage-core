package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.prepareMasterFlat
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Random

class CalibrationPipelineTest : AbstractAstroProcessIntegrationTest() {

    private val size = 40

    private fun mosaic(value: (x: Int, y: Int) -> Double): MatrixImage {
        val image = MatrixImage(size, size, Channel.Gray)
        image[Channel.Gray].applyEach { row, col, _ -> value(col, row) }
        return image
    }

    /** RGGB mosaic of a uniformly colored surface. */
    private fun rggb(red: Double, green: Double, blue: Double) = mosaic { x, y ->
        when {
            x % 2 == 0 && y % 2 == 0 -> red
            x % 2 == 1 && y % 2 == 1 -> blue
            else -> green
        }
    }

    private fun write(path: String, image: MatrixImage) {
        val file = File(testDir, path)
        file.parentFile.mkdirs()
        ImageWriter.write(image, file)
    }

    private fun runCalibration(debayer: Boolean) {
        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "tif", outputImageExtension = "tif", debayer = DebayerConfig(enabled = debayer, cleanupBadPixels = false)),
            calibrate = CalibrateConfig(inputImageExtension = "tif", searchParentDirectories = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(reject = FrameRejectConfig(enabled = false), autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()
    }

    private fun calibrated() = ImageReader.read(File(testDir, "astro-process/calibrated/light1.tif"))

    @Test
    fun `calibration works on the raw mosaic by default`() {
        assertFalse(CalibrateConfig().debayer.enabled)
    }

    @Test
    fun `mosaic flat is normalized separately for each bayer color`() {
        val flat = prepareMasterFlat(rggb(0.2, 0.4, 0.3), null, null, bayerMosaic = true)

        val m = flat[Channel.Gray]
        for (row in 0 until size) {
            for (col in 0 until size) {
                assertEquals(1.0, m[row, col], 1e-6)
            }
        }
    }

    @Test
    fun `colored flat light does not change the colors of the light frames`() {
        initTestRun()
        write("light1.tif", rggb(0.1, 0.2, 0.15))
        write("flat/flat1.tif", rggb(0.2, 0.4, 0.3))

        runCalibration(debayer = true)

        val image = calibrated()
        assertEquals(0.1, image[20, 20, Channel.Red], 1e-3)
        assertEquals(0.2, image[20, 20, Channel.Green], 1e-3)
        assertEquals(0.15, image[20, 20, Channel.Blue], 1e-3)
    }

    @Test
    fun `dark subtraction does not clip the noise of a faint background`() {
        initTestRun()
        val random = Random(1)
        val sky = 0.001
        write("light1.tif", mosaic { _, _ -> 0.05 + sky + 0.002 * random.nextGaussian() })
        write("dark/dark1.tif", mosaic { _, _ -> 0.05 })

        runCalibration(debayer = false)

        val values = calibrated()[Channel.Gray]
        val pixels = (0 until size * size).map { values[it] }
        val pedestal = CalibrateConfig().pedestal
        assertEquals(pedestal + sky, pixels.average(), 0.0003)
        assertTrue(pixels.none { it == 0.0 }, "clipped pixels")
    }

    @Test
    fun `no pedestal is added if nothing is subtracted`() {
        initTestRun()
        write("light1.tif", mosaic { _, _ -> 0.1 })

        runCalibration(debayer = false)

        assertEquals(0.1, calibrated()[Channel.Gray][20, 20], 1e-4)
    }
}
