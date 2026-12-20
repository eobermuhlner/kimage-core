package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream

class CalibrationLogTest {

    @TempDir
    lateinit var directory: File

    private fun processFlats(debayer: Boolean): String {
        val flatDirectory = directory.resolve("flat").apply { mkdirs() }
        ImageWriter.write(MatrixImage(8, 8), flatDirectory.resolve("flat1.png"))

        val output = ByteArrayOutputStream()
        val originalOut = System.out
        System.setOut(PrintStream(output))
        try {
            processCalibrationImages("flat", directory, false, "flat", false, debayer, inputImageExtension = "png", debayerImage = { it })
        } finally {
            System.setOut(originalOut)
        }
        return output.toString()
    }

    @Test
    fun `frames that are only read are not logged as debayered`() {
        val log = processFlats(debayer = false)

        assertTrue(log.contains("Reading "), log)
        assertFalse(log.contains("Debayer", ignoreCase = true), log)
    }

    @Test
    fun `debayered frames are logged as debayered`() {
        val log = processFlats(debayer = true)

        assertTrue(log.contains("Reading and debayering "), log)
    }
}
