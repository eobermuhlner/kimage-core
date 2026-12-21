package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.File

/** The light frames are found among thumbnails, previews and other images in the same folder. */
class SmartInitMixedFilesTest {

    @TempDir
    lateinit var directory: File

    private fun create(vararg names: String) = names.forEach { directory.resolve(it).writeText("") }

    private val lights = listOf(
        "Light_M42_30.0s_Bin1_533MC_gain100_20231227-205343_-20.0C_0001",
        "Light_M42_30.0s_Bin1_533MC_gain100_20231227-205415_-20.1C_0002",
        "Light_M42_30.0s_Bin1_533MC_gain100_20231227-205511_-20.0C_0003",
    )

    @Test
    fun `thumbnails of the capture software are not light frames`() {
        create(*lights.flatMap { listOf("$it.fit", "${it}_thn.jpg") }.toTypedArray())

        val (files, _) = detectLightFiles(directory)

        assertEquals(lights.map { "$it.fit" }, files.map { it.name }.sorted())
    }

    @Test
    fun `a single stray image does not count as light frame`() {
        create(*lights.map { "$it.fit" }.toTypedArray(), "Autosave.tif")

        val detection = detectSmartInitConfig(directory)

        assertEquals("fit", detection.inputExtension)
        assertEquals(3, detection.lightFileCount)
    }

    @Test
    fun `the raw format wins over previews when there are as many of each`() {
        create("a.fit", "b.fit", "a.jpg", "b.jpg")

        val (files, _) = detectLightFiles(directory)

        assertEquals(listOf("a.fit", "b.fit"), files.map { it.name }.sorted())
    }

    @Test
    fun `the most frequent format wins`() {
        create("stacked.fit", "a.tif", "b.tif", "c.tif")

        val (files, _) = detectLightFiles(directory)

        assertEquals(listOf("a.tif", "b.tif", "c.tif"), files.map { it.name }.sorted())
    }

    @Test
    fun `the filename tokens are enabled although the folder has thumbnails and other images`() {
        create(*lights.flatMap { listOf("$it.fit", "${it}_thn.jpg") }.toTypedArray(), "Autosave.tif", "Autosave.html")

        val text = generateSmartConfigText(detectSmartInitConfig(directory), WorkflowRegistry.loadFromClasspath("osc-broadband"))
        val config = Yaml().loadAs(text, ProcessConfig::class.java)

        assertEquals(true, config.format.filenameTokens.enabled)
        assertEquals("fit", config.format.inputImageExtension)
    }
}
