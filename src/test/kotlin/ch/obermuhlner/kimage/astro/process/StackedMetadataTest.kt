package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.CropRectangle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StackedMetadataTest {

    @TempDir
    lateinit var dir: File

    private fun metadata(autoCrop: CropRectangle? = CropRectangle(3, 4, 40, 30), wcs: Map<String, String>? = mapOf("CRPIX1" to "100.0", "CTYPE1" to "RA---TAN")) = StackedMetadata(
        stackedFile = "M42_stacked_53.tif",
        algorithm = "Average",
        stackedCount = 53,
        inputCount = 77,
        tokens = mapOf("firstInput" to "Light \"M42\" 001", "stackedCount" to "53", "targetName" to "M42", "calibration" to "bias,flat"),
        referenceWidth = 100,
        referenceHeight = 80,
        autoCrop = autoCrop,
        minCoverage = 1.0,
        wcs = wcs,
        frames = listOf("a", "b"),
        rejected = mapOf("c" to "fwhm too large"),
    )

    @Test
    fun `metadata file is written next to the stacked image`() {
        val image = dir.resolve("M42_stacked_53.tif")
        assertEquals(dir.resolve("M42_stacked_53.json"), stackedMetadataFile(image))
    }

    @Test
    fun `metadata survives a write and read`() {
        val file = dir.resolve("M42_stacked_53.json")
        val original = metadata()
        writeStackedMetadata(file, original)
        assertEquals(original, readStackedMetadata(file))
    }

    @Test
    fun `exposures and observation times survive a write and read`() {
        val file = dir.resolve("m.json")
        val original = metadata().copy(exposures = listOf(180.0, null), observationTimes = listOf("2026-12-16T23:25:09", null))
        writeStackedMetadata(file, original)
        assertEquals(original, readStackedMetadata(file))
    }

    @Test
    fun `metadata without crop and wcs survives a write and read`() {
        val file = dir.resolve("m.json")
        val original = metadata(autoCrop = null, wcs = null)
        writeStackedMetadata(file, original)
        val read = readStackedMetadata(file)
        assertNull(read.autoCrop)
        assertNull(read.wcs)
        assertEquals(original, read)
    }

    @Test
    fun `numeric looking tokens stay strings`() {
        val file = dir.resolve("m.json")
        val original = metadata().copy(tokens = mapOf("iso" to "800", "exposureTime" to "30.0", "flag" to "true", "empty" to ""))
        writeStackedMetadata(file, original)
        assertEquals(original.tokens, readStackedMetadata(file).tokens)
    }

    @Test
    fun `metadata file is plain json`() {
        val file = dir.resolve("m.json")
        writeStackedMetadata(file, metadata())
        val text = file.readText()
        assertTrue(text.trimStart().startsWith("{"), text)
        assertTrue(text.contains("\"stackedCount\": 53"), text)
    }

    @Test
    fun `a single metadata file is found without naming it`() {
        val stacked = dir.resolve("stacked")
        stacked.mkdirs()
        writeStackedMetadata(stacked.resolve("M42_stacked_53.json"), metadata())
        stacked.resolve("M42_stacked_53.tif").writeText("image")
        stacked.resolve("M42_stacked-max_53.tif").writeText("image")

        assertEquals(stacked.resolve("M42_stacked_53.json"), findStackedMetadataFile(stacked, null))
    }

    @Test
    fun `a metadata file is found from the image name`() {
        val stacked = dir.resolve("stacked")
        stacked.mkdirs()
        writeStackedMetadata(stacked.resolve("A_stacked_5.json"), metadata())
        writeStackedMetadata(stacked.resolve("B_stacked_7.json"), metadata())

        assertEquals(stacked.resolve("B_stacked_7.json"), findStackedMetadataFile(stacked, "B_stacked_7.tif"))
        assertEquals(stacked.resolve("B_stacked_7.json"), findStackedMetadataFile(stacked, "B_stacked_7.json"))
        assertEquals(stacked.resolve("B_stacked_7.json"), findStackedMetadataFile(stacked, "B_stacked_7"))
    }

    @Test
    fun `several metadata files require a name`() {
        val stacked = dir.resolve("stacked")
        stacked.mkdirs()
        writeStackedMetadata(stacked.resolve("A_stacked_5.json"), metadata())
        writeStackedMetadata(stacked.resolve("B_stacked_7.json"), metadata())

        val error = assertThrows<IllegalStateException> { findStackedMetadataFile(stacked, null) }
        assertTrue(error.message!!.contains("A_stacked_5") && error.message!!.contains("B_stacked_7"), error.message)
    }

    @Test
    fun `a stacked image without metadata names the way to create it`() {
        val stacked = dir.resolve("stacked")
        stacked.mkdirs()
        stacked.resolve("M42_stacked_53.tif").writeText("image")

        val error = assertThrows<IllegalStateException> { findStackedMetadataFile(stacked, null) }
        assertTrue(error.message!!.contains("process"), error.message)
    }

    @Test
    fun `a missing stacked directory is reported`() {
        val error = assertThrows<IllegalStateException> { findStackedMetadataFile(dir.resolve("nothing"), null) }
        assertTrue(error.message!!.contains("stacked"), error.message)
    }

    @Test
    fun `an unknown requested name is reported`() {
        val stacked = dir.resolve("stacked")
        stacked.mkdirs()
        writeStackedMetadata(stacked.resolve("A_stacked_5.json"), metadata())

        assertThrows<IllegalStateException> { findStackedMetadataFile(stacked, "nope.tif") }
    }

    @Test
    fun `process arguments default to a full run`() {
        val options = parseProcessArgs(emptyList())
        assertFalse(options.fromStacked)
        assertNull(options.stackedFile)
    }

    @Test
    fun `process arguments accept from-stacked with and without a file`() {
        assertTrue(parseProcessArgs(listOf("--from-stacked")).fromStacked)
        assertNull(parseProcessArgs(listOf("--from-stacked")).stackedFile)
        val named = parseProcessArgs(listOf("--from-stacked", "B_stacked_7.tif"))
        assertTrue(named.fromStacked)
        assertEquals("B_stacked_7.tif", named.stackedFile)
    }

    @Test
    fun `unknown process arguments are rejected`() {
        assertThrows<IllegalArgumentException> { parseProcessArgs(listOf("--bogus")) }
        assertThrows<IllegalArgumentException> { parseProcessArgs(listOf("B_stacked_7.tif")) }
    }
}
