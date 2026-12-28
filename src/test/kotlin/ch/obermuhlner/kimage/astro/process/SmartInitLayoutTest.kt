package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/**
 * Layout `<session>/<target>/` with the lights in the target directory:
 * calibration frames shared by all targets are in the session directory.
 */
class SmartInitLayoutTest {

    @TempDir
    lateinit var tempDir: Path

    private val root: File get() = tempDir.toFile()

    private fun dir(path: String, vararg files: String): File =
        root.resolve(path).also { it.mkdirs(); files.forEach { f -> it.resolve(f).createNewFile() } }

    private fun detect(path: String) = detectSmartInitConfig(root.resolve(path))

    @Test
    fun `calibration directories in the session directory are found from the target directory`() {
        dir("session/Flats"); dir("session/darks"); dir("session/Biases"); dir("session/M20", "a.fit", "b.fit")

        val detection = detect("session/M20")

        assertEquals("Flats", detection.flatDirectory)
        assertEquals("darks", detection.darkDirectory)
        assertEquals("Biases", detection.biasDirectory)
        assertEquals(2, detection.lightFileCount)
        assertEquals(".", detection.inputDirectory)
    }

    @Test
    fun `calibration directories two levels up are found`() {
        dir("year/session/M20", "a.fit"); dir("year/Dark_Flats")
        dir("year/flats")

        assertEquals("flats", detect("year/session/M20").flatDirectory)
    }

    @Test
    fun `a calibration directory in the target directory wins over the one in the session directory`() {
        dir("session/flat"); dir("session/M20/Flats"); dir("session/M20", "a.fit")

        assertEquals("Flats", detect("session/M20").flatDirectory)
    }

    @Test
    fun `a relative working directory with a dot is searched like the absolute one`() {
        dir("session/Flats"); dir("session/M20", "a.fit")

        assertEquals("Flats", detectSmartInitConfig(root.resolve("session/M20/.")).flatDirectory)
        assertEquals("Flats", detectSmartInitConfig(root.resolve("session/M20/../M20")).flatDirectory)
    }

    @Test
    fun `without calibration directories the defaults are kept`() {
        dir("session/M20", "a.fit")

        val detection = detect("session/M20")

        assertEquals("bias", detection.biasDirectory)
        assertEquals("dark", detection.darkDirectory)
        assertEquals("flat", detection.flatDirectory)
        assertEquals("darkflat", detection.darkflatDirectory)
    }

    @Test
    fun `a darkflat directory is not mistaken for a dark directory`() {
        dir("session/darkflats"); dir("session/M20", "a.fit")

        val detection = detect("session/M20")

        assertEquals("darkflats", detection.darkflatDirectory)
        assertEquals("dark", detection.darkDirectory)
    }
}
