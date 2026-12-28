package ch.obermuhlner.kimage.core.image.io

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AtomicWriteTest {

    @TempDir
    lateinit var dir: File

    private fun image(value: Double) = MatrixImage(4, 3, Channel.Gray to FloatMatrix(3, 4).also { it.applyEach { _ -> value } })

    @Test
    fun `a failing write leaves neither the final file nor a tmp file`() {
        val target = dir.resolve("frame.tif")

        assertThrows<IllegalStateException> {
            writeAtomically(target) { tmp ->
                tmp.writeText("partial")
                throw IllegalStateException("disk full")
            }
        }

        assertFalse(target.exists())
        assertEquals(emptyList<String>(), dir.list()!!.toList())
        assertEquals(0, dir.listFiles { f -> f.extension == "tif" }!!.size)
    }

    @Test
    fun `the temporary file does not look like an image while writing`() {
        val target = dir.resolve("frame.tif")

        writeAtomically(target) { tmp ->
            tmp.writeText("data")
            assertTrue(tmp.parentFile == dir)
            assertTrue(tmp.extension != "tif")
            assertEquals(0, dir.listFiles { f -> f.extension == "tif" }!!.size)
        }

        assertEquals(listOf("frame.tif"), dir.list()!!.toList())
        assertEquals("data", target.readText())
    }

    @Test
    fun `an existing file is replaced`() {
        val target = dir.resolve("frame.tif")
        target.writeText("old")

        writeAtomically(target) { tmp -> tmp.writeText("new") }

        assertEquals("new", target.readText())
        assertEquals(listOf("frame.tif"), dir.list()!!.toList())
    }

    @Test
    fun `an image is written atomically in the format of the file name`() {
        val target = dir.resolve("frame.tif")

        writeImageAtomically(image(0.5), target)

        assertEquals(listOf("frame.tif"), dir.list()!!.toList())
        val read = ImageReader.read(target)
        assertEquals(4, read.width)
        assertEquals(3, read.height)
    }

    @Test
    fun `the stage start cleanup removes leftover tmp files only`() {
        dir.resolve("a.tif").writeText("complete")
        dir.resolve("b.tif.tmp").writeText("partial")
        dir.resolve("c.transform.tmp").writeText("partial")
        dir.resolve("c.transform").writeText("complete")

        deleteTemporaryFiles(dir)

        assertEquals(listOf("a.tif", "c.transform"), dir.list()!!.sorted())
    }

    @Test
    fun `the cleanup of a missing directory does nothing`() {
        deleteTemporaryFiles(dir.resolve("missing"))
    }
}
