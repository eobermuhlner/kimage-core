package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class SmartInitTest {

    @TempDir
    lateinit var tempDir: Path

    private val templateText = WorkflowRegistry.loadFromClasspath("osc-broadband")

    // ---- detectLightFiles ----

    @Test
    fun `detectLightFiles returns empty and dot when directory is empty`() {
        val (files, dir) = detectLightFiles(tempDir.toFile())
        assertTrue(files.isEmpty())
        assertEquals(".", dir)
    }

    @Test
    fun `detectLightFiles finds fit files in root directory`() {
        tempDir.resolve("frame1.fit").toFile().createNewFile()
        tempDir.resolve("frame2.fit").toFile().createNewFile()
        val (files, dir) = detectLightFiles(tempDir.toFile())
        assertEquals(2, files.size)
        assertEquals(".", dir)
    }

    @Test
    fun `detectLightFiles finds fits files in root directory`() {
        tempDir.resolve("frame1.fits").toFile().createNewFile()
        val (files, dir) = detectLightFiles(tempDir.toFile())
        assertEquals(1, files.size)
        assertEquals(".", dir)
    }

    @Test
    fun `detectLightFiles finds files in light subdirectory`() {
        val lightDir = tempDir.resolve("light").toFile()
        lightDir.mkdirs()
        lightDir.resolve("frame1.fit").createNewFile()
        lightDir.resolve("frame2.fit").createNewFile()
        val (files, dir) = detectLightFiles(tempDir.toFile())
        assertEquals(2, files.size)
        assertEquals("light", dir)
    }

    @Test
    fun `detectLightFiles finds files in Lights subdirectory`() {
        val lightsDir = tempDir.resolve("Lights").toFile()
        lightsDir.mkdirs()
        lightsDir.resolve("frame1.tif").createNewFile()
        val (files, dir) = detectLightFiles(tempDir.toFile())
        assertEquals(1, files.size)
        assertEquals("Lights", dir)
    }

    @Test
    fun `detectLightFiles prefers root directory over light subdirectory`() {
        tempDir.resolve("frame1.fit").toFile().createNewFile()
        val lightDir = tempDir.resolve("light").toFile()
        lightDir.mkdirs()
        lightDir.resolve("frame2.fit").createNewFile()
        val (files, dir) = detectLightFiles(tempDir.toFile())
        assertEquals(1, files.size)
        assertEquals(".", dir)
    }

    // ---- findCalibrationDir ----

    @Test
    fun `findCalibrationDir returns null when no matching directory exists`() {
        val result = findCalibrationDir(tempDir.toFile(), listOf("bias", "biases"))
        assertNull(result)
    }

    @Test
    fun `findCalibrationDir finds default-named directory`() {
        tempDir.resolve("dark").toFile().mkdirs()
        val result = findCalibrationDir(tempDir.toFile(), listOf("dark", "darks"))
        assertEquals("dark", result)
    }

    @Test
    fun `findCalibrationDir finds plural alias`() {
        tempDir.resolve("darks").toFile().mkdirs()
        val result = findCalibrationDir(tempDir.toFile(), listOf("dark", "darks"))
        assertEquals("darks", result)
    }

    @Test
    fun `findCalibrationDir finds dark underscore flat alias`() {
        tempDir.resolve("dark_flat").toFile().mkdirs()
        val result = findCalibrationDir(tempDir.toFile(), listOf("darkflat", "darkflats", "dark_flat", "dark_flats"))
        assertEquals("dark_flat", result)
    }

    @Test
    fun `findCalibrationDir finds case-variant directory`() {
        tempDir.resolve("BIAS").toFile().mkdirs()
        val result = findCalibrationDir(tempDir.toFile(), listOf("bias", "biases"))
        assertEquals("BIAS", result)
    }

    @Test
    fun `findCalibrationDir prefers exact match over case variant`() {
        tempDir.resolve("bias").toFile().mkdirs()
        tempDir.resolve("BIAS").toFile().mkdirs()
        val result = findCalibrationDir(tempDir.toFile(), listOf("bias", "biases"))
        assertEquals("bias", result)
    }

    // ---- generateSmartConfigText ----

    private fun defaultDetection() = SmartInitDetection(
        inputExtension = "fit",
        inputDirectory = ".",
        debayerEnabled = true,
        bayerPattern = "RGGB",
        biasDirectory = "bias",
        darkDirectory = "dark",
        flatDirectory = "flat",
        darkflatDirectory = "darkflat",
        targetName = null,
        lightFileCount = 10,
    )

    @Test
    fun `generateSmartConfigText default detection preserves default extension`() {
        val text = generateSmartConfigText(defaultDetection(), templateText)
        assertTrue(text.contains("inputImageExtension: fit"), "Should contain default extension")
    }

    @Test
    fun `generateSmartConfigText uses detected fits extension`() {
        val text = generateSmartConfigText(defaultDetection().copy(inputExtension = "fits"), templateText)
        assertTrue(text.contains("inputImageExtension: fits"))
        assertFalse(text.contains("inputImageExtension: fit\n") || text.contains("inputImageExtension: fit "), "Should not contain the old 'fit' value")
    }

    @Test
    fun `generateSmartConfigText uses detected tif extension`() {
        val text = generateSmartConfigText(defaultDetection().copy(inputExtension = "tif"), templateText)
        assertTrue(text.contains("inputImageExtension: tif"))
    }

    @Test
    fun `generateSmartConfigText injects inputDirectory for light subdirectory`() {
        val text = generateSmartConfigText(defaultDetection().copy(inputDirectory = "light"), templateText)
        assertTrue(text.contains("inputDirectory: light"))
    }

    @Test
    fun `generateSmartConfigText does not inject inputDirectory for root`() {
        val text = generateSmartConfigText(defaultDetection(), templateText)
        assertFalse(text.contains("inputDirectory:"))
    }

    @Test
    fun `generateSmartConfigText disables debayer for tiff`() {
        val text = generateSmartConfigText(defaultDetection().copy(debayerEnabled = false), templateText)
        assertTrue(text.contains("enabled: false"))
        assertFalse(text.contains("    enabled: true               # Convert Bayer"))
    }

    @Test
    fun `generateSmartConfigText replaces bayer pattern`() {
        val text = generateSmartConfigText(defaultDetection().copy(bayerPattern = "GRBG"), templateText)
        assertTrue(text.contains("bayerPattern: GRBG"))
        assertFalse(text.contains("bayerPattern: RGGB"))
    }

    @Test
    fun `generateSmartConfigText does not inject calibrate section for default directory names`() {
        val text = generateSmartConfigText(defaultDetection(), templateText)
        assertFalse(text.contains("calibrate:"))
    }

    @Test
    fun `generateSmartConfigText injects calibrate section when dark dir is non-default`() {
        val text = generateSmartConfigText(defaultDetection().copy(darkDirectory = "darks"), templateText)
        assertTrue(text.contains("calibrate:"))
        assertTrue(text.contains("darkDirectory: darks"))
    }

    @Test
    fun `generateSmartConfigText calibrate section appears before enhance section`() {
        val text = generateSmartConfigText(defaultDetection().copy(flatDirectory = "flats"), templateText)
        val calibratePos = text.indexOf("calibrate:")
        val enhancePos = text.indexOf("enhance:")
        assertTrue(calibratePos < enhancePos, "calibrate section should precede enhance section")
    }

    @Test
    fun `generateSmartConfigText sets target name in annotation title`() {
        val text = generateSmartConfigText(defaultDetection().copy(targetName = "M42"), templateText)
        assertTrue(text.contains("title: \"M42\""))
        assertFalse(text.contains("title: \"{targetName}\""))
    }

    @Test
    fun `generateSmartConfigText leaves default annotation title when target name absent`() {
        val text = generateSmartConfigText(defaultDetection(), templateText)
        assertTrue(text.contains("title: \"{targetName}\""))
    }

}
