package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.RadialVignette
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.File

/** `calibrate.vignette`, `calibrate.blackLevel` and the `vignette` command. */
class VignettePipelineTest {

    @TempDir
    lateinit var workDir: File

    private val size = 120
    private val black = 0.05
    private val sky = 0.1
    private val curve = RadialVignette(0.5, 0.6, -0.2, 0.0)
    private val enabled = VignetteConfig(enabled = true, centerX = 0.5, centerY = 0.6, quadratic = -0.2)

    private fun write(path: String, value: (x: Int, y: Int) -> Double) {
        val file = workDir.resolve(path)
        file.parentFile.mkdirs()
        val image = MatrixImage(size, size, Channel.Gray)
        image[Channel.Gray].applyEach { row, col, _ -> value(col, row) }
        ImageWriter.write(image, file)
    }

    private fun writeLight() = write("light1.fit") { x, y -> black + sky * curve.factor(x, y, size, size) }
    private fun writeFlat() = write("flat/flat1.fit") { x, y -> black + 0.5 * curve.factor(x, y, size, size) }
    private fun writeBias() = write("bias/bias1.fit") { _, _ -> black }

    private fun process(calibrate: CalibrateConfig): AstroProcess {
        calibrate.searchParentDirectories = false
        val process = AstroProcess(ProcessConfig(
            format = FormatConfig(debayer = DebayerConfig(enabled = false, cleanupBadPixels = false)),
            calibrate = calibrate,
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
            output = OutputFormatConfig(outputName = "out", outputImageExtensions = mutableListOf("tif")),
        ))
        process.workingDirectory = workDir
        return process
    }

    /** Runs the pipeline and returns the brightness at the center of the vignette and at the farthest corner. */
    private fun centerAndCorner(calibrate: CalibrateConfig): Pair<Double, Double> {
        process(calibrate).processAstro()
        val m = ImageReader.read(workDir.resolve("astro-process/calibrated/light1.tif")).let { it[it.channels[0]] }
        return Pair(m[72, 60], m[0, 0])
    }

    private fun log(): String = workDir.resolve("astro-process/logs").listFiles()!!.joinToString("") { it.readText() }

    @Test
    fun `vignette and black level even out the sky`() {
        writeLight()
        val (center, corner) = centerAndCorner(CalibrateConfig(pedestal = 0.0, blackLevel = black, vignette = enabled))

        assertEquals(sky, center, 0.0005)
        assertEquals(sky, corner, 0.0005)
        assertTrue(log().contains("- vignette"), "vignette not listed")
        assertFalse(log().contains("WARNING"), log())
    }

    @Test
    fun `the default configuration changes nothing`() {
        writeLight()
        val (center, corner) = centerAndCorner(CalibrateConfig())

        assertEquals(black + sky, center, 0.0005)
        assertEquals(black + sky * curve.factor(0, 0, size, size), corner, 0.0005)
    }

    @Test
    fun `a bias is used instead of the black level`() {
        writeLight()
        writeBias()
        val (center, corner) = centerAndCorner(CalibrateConfig(pedestal = 0.0, blackLevel = 0.01, vignette = enabled))

        assertEquals(sky, center, 0.0005)
        assertEquals(sky, corner, 0.0005)
    }

    @Test
    fun `a missing black level is reported`() {
        writeLight()
        centerAndCorner(CalibrateConfig(vignette = enabled))

        assertTrue(log().lines().any { it.contains("WARNING") && it.contains("calibrate.blackLevel") }, log())
    }

    @Test
    fun `a flat without bias reports the missing black level and works with it`() {
        writeLight()
        writeFlat()
        val (badCenter, badCorner) = centerAndCorner(CalibrateConfig(pedestal = 0.0))
        assertTrue(badCorner > badCenter * 1.03, "$badCenter $badCorner")
        assertTrue(log().lines().any { it.contains("WARNING") && it.contains("calibrate.blackLevel") }, log())

        workDir.resolve("astro-process").deleteRecursively()
        val (center, corner) = centerAndCorner(CalibrateConfig(pedestal = 0.0, blackLevel = black))
        assertEquals(1.0, corner / center, 0.005)
    }

    @Test
    fun `the vignette is ignored if there is a flat`() {
        writeLight()
        writeFlat()
        val (center, corner) = centerAndCorner(CalibrateConfig(pedestal = 0.0, blackLevel = black, vignette = enabled))

        assertEquals(1.0, corner / center, 0.005)
        assertTrue(log().contains("calibrate.vignette is ignored"), log())
    }

    @Test
    fun `disabled calibration also disables vignette and black level`() {
        writeLight()
        val (center, _) = centerAndCorner(CalibrateConfig(enabled = false, blackLevel = black, vignette = enabled))

        assertEquals(black + sky, center, 0.0005)
    }

    @Test
    fun `invalid settings stop the run at the start`() {
        writeLight()
        fun message(calibrate: CalibrateConfig) =
            assertThrows<IllegalArgumentException> { process(calibrate).processAstro() }.message!!

        assertTrue(message(CalibrateConfig(blackLevel = 1.0)).contains("calibrate.blackLevel"))
        assertTrue(message(CalibrateConfig(blackLevel = -0.1)).contains("calibrate.blackLevel"))
        assertTrue(message(CalibrateConfig(vignette = enabled.copy(centerX = 1200.0))).contains("calibrate.vignette.centerX"))
        assertTrue(message(CalibrateConfig(vignette = enabled.copy(centerY = -0.1))).contains("calibrate.vignette.centerY"))
        assertTrue(message(CalibrateConfig(vignette = enabled.copy(quadratic = -2.0))).contains("calibrate.vignette.quadratic"))
        assertTrue(message(CalibrateConfig(vignette = VignetteConfig(enabled = true))).contains("vignette command"))
        assertFalse(workDir.resolve("astro-process/calibrated").exists())
    }

    @Test
    fun `the vignette command measures the flats and prints a usable configuration`() {
        writeFlat()
        writeBias()
        val yaml = process(CalibrateConfig()).measureVignette()

        val config = Yaml().loadAs(yaml, ProcessConfig::class.java)
        assertTrue(config.calibrate.vignette.enabled)
        assertEquals(black, config.calibrate.blackLevel!!, 0.0005)

        workDir.resolve("flat").deleteRecursively()
        workDir.resolve("bias").deleteRecursively()
        writeLight()
        val (center, corner) = centerAndCorner(config.calibrate.copy(pedestal = 0.0))
        assertEquals(1.0, corner / center, 0.005)
    }

    @Test
    fun `the vignette command accepts another flat directory and fails without flats`() {
        assertThrows<IllegalStateException> { process(CalibrateConfig()).measureVignette() }

        write("old/flats/flat1.fit") { x, y -> black + 0.5 * curve.factor(x, y, size, size) }
        assertTrue(process(CalibrateConfig(blackLevel = black)).measureVignette("old/flats").contains("quadratic:"))
    }
}
