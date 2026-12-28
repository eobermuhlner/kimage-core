package ch.obermuhlner.kimage.core.image.io

import ch.obermuhlner.kimage.astro.align.processCalibrationImages
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.zip.GZIPOutputStream

class GzipFitsReadTest {

    @TempDir
    lateinit var tempDir: File

    private fun writeFit(file: File) {
        val matrix = DoubleMatrix(4, 5) { row, col -> (row * 5 + col) / 20.0 }
        ImageWriter.write(MatrixImage(5, 4, Channel.Gray to matrix), file)
    }

    private fun gzip(source: File, target: File) {
        GZIPOutputStream(target.outputStream()).use { out -> source.inputStream().use { it.copyTo(out) } }
    }

    @Test
    fun `reads fit gz like fit`() {
        val plain = File(tempDir, "frame.fit")
        writeFit(plain)
        val gz = File(tempDir, "frame_gz.fit.gz")
        gzip(plain, gz)

        val expected = ImageReader.read(plain)
        val actual = ImageReader.read(gz)

        assertEquals(expected.width, actual.width)
        assertEquals(expected.height, actual.height)
        for (y in 0 until expected.height) {
            for (x in 0 until expected.width) {
                assertEquals(expected.getPixel(x, y, Channel.Gray), actual.getPixel(x, y, Channel.Gray), 1e-9)
            }
        }
    }

    @Test
    fun `calibration finds fit gz files with input extension fit`() {
        val dir = File(tempDir, "bias").also { it.mkdirs() }
        val plain = File(tempDir, "tmp.fit")
        writeFit(plain)
        gzip(plain, File(dir, "bias1.fit.gz"))
        gzip(plain, File(dir, "bias2.fit.gz"))

        val (master, _) = processCalibrationImages(
            calibrationName = "bias",
            baseDirectory = tempDir,
            dirty = false,
            calibrationImageDirectoryPath = "bias",
            searchParentDirectories = false,
            debayer = false,
            inputImageExtension = "fit",
            outputImageExtension = "tif",
        )

        assertNotNull(master)
    }
}
