package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.math.pow

/** `init` suggests the narrowband workflow when the stars of the first light frame look like dual-band stars. */
class SmartInitDualBandTest {

    @TempDir
    lateinit var tempDir: Path

    private fun stars(redSpread: Double, blueSpread: Double): List<SyntheticStar> =
        syntheticStars(150, width = 600, redToGreen = 1.0, blueToGreen = 0.5).mapIndexed { i, star ->
            val r = ((i * 37) % 101) / 50.0 - 1.0
            val b = ((i * 53) % 103) / 51.0 - 1.0
            SyntheticStar(star.x, star.y, star.peak, (1.0 + redSpread).pow(r), 0.5 * (1.0 + blueSpread).pow(b))
        }

    private fun field(redSpread: Double, blueSpread: Double) =
        syntheticStarField(stars(redSpread, blueSpread), width = 600, height = 500, sky = listOf(0.02, 0.02, 0.02))

    /** RGGB mosaic of an RGB image, as the camera records it. */
    private fun mosaic(rgb: Image): Image = MatrixImage(rgb.width, rgb.height, Channel.Gray).also { gray ->
        for (y in 0 until rgb.height) for (x in 0 until rgb.width) {
            val channel = when {
                y % 2 == 0 && x % 2 == 0 -> Channel.Red
                y % 2 == 1 && x % 2 == 1 -> Channel.Blue
                else -> Channel.Green
            }
            gray[Channel.Gray][y, x] = rgb[x, y, channel]
        }
    }

    private fun write(name: String, image: Image): File = tempDir.resolve(name).toFile().also { ImageWriter.write(image, it) }

    @Test
    fun `a dual band mosaic frame is detected`() {
        val file = write("light1.tif", mosaic(field(redSpread = 0.6, blueSpread = 0.02)))

        assertTrue(looksDualBand(file, debayerEnabled = true, bayerPattern = "RGGB"))
    }

    @Test
    fun `a broadband mosaic frame is not detected`() {
        val file = write("light1.tif", mosaic(field(redSpread = 0.4, blueSpread = 0.4)))

        assertFalse(looksDualBand(file, debayerEnabled = true, bayerPattern = "RGGB"))
    }

    @Test
    fun `an RGB frame without debayering is analysed as it is`() {
        val file = write("light1.tif", field(redSpread = 0.6, blueSpread = 0.02))

        assertTrue(looksDualBand(file, debayerEnabled = false, bayerPattern = "RGGB"))
    }

    @Test
    fun `a file that cannot be read never fails and is not detected`() {
        val file = tempDir.resolve("light1.fit").toFile().apply { writeText("no fits") }

        assertFalse(looksDualBand(file, debayerEnabled = true, bayerPattern = "RGGB"))
    }

    @Test
    fun `a monochrome frame is not detected`() {
        val gray = MatrixImage(100, 100, Channel.Gray)
        val file = write("light1.tif", gray)

        assertFalse(looksDualBand(file, debayerEnabled = false, bayerPattern = "RGGB"))
    }

    @Test
    fun `the smart init detection of a directory with a dual band frame sets the flag`() {
        write("light1.tif", field(redSpread = 0.6, blueSpread = 0.02))

        val detection = detectSmartInitConfig(tempDir.toFile())

        assertTrue(detection.dualBandLikely)
    }

    @Test
    fun `the smart init detection of a directory without lights does not set the flag`() {
        assertFalse(detectSmartInitConfig(tempDir.toFile()).dualBandLikely)
    }

    private val registryDir: Path get() = tempDir.resolve("workflows").also { it.toFile().mkdirs() }

    private fun detection(dualBand: Boolean) = SmartInitDetection(
        inputExtension = "fit", inputDirectory = ".", debayerEnabled = true, bayerPattern = "RGGB",
        biasDirectory = "bias", darkDirectory = "dark", flatDirectory = "flat", darkflatDirectory = "darkflat",
        targetName = null, lightFileCount = 3, dualBandLikely = dualBand,
    )

    private fun init(workflow: String, dualBand: Boolean): List<String> {
        val logs = mutableListOf<String>()
        val config = tempDir.resolve("out-$workflow-$dualBand").toFile().also { it.mkdirs() }.resolve("kimage-astro-process.yaml")
        assertEquals(0, handleInitCommand(listOf(workflow), config, WorkflowRegistry(registryDir), detection(dualBand)) { logs += it })
        return logs
    }

    @Test
    fun `init of a broadband workflow suggests the narrowband workflow for dual band stars`() {
        val logs = init("osc-broadband", dualBand = true)

        assertTrue(logs.any { "osc-narrowband-ha-oiii" in it }, logs.toString())
    }

    @Test
    fun `init of a broadband workflow does not suggest anything for broadband stars`() {
        val logs = init("osc-broadband", dualBand = false)

        assertFalse(logs.any { "osc-narrowband-ha-oiii" in it }, logs.toString())
    }

    @Test
    fun `init of a narrowband workflow does not suggest the narrowband workflow`() {
        val logs = init("osc-narrowband-ha-oiii", dualBand = true)

        assertFalse(logs.any { "osc-narrowband-ha-oiii" in it }, logs.toString())
    }
}
