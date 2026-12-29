package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class GalleryTest {

    @TempDir
    lateinit var dir: File

    private fun session(name: String, annotated: List<String> = emptyList(), output: List<String> = emptyList()): File {
        val session = dir.resolve(name)
        for (file in annotated) session.resolve("astro-process/annotated/$file").apply { parentFile.mkdirs() }.writeText("$name/annotated/$file")
        for (file in output) session.resolve("astro-process/output/$file").apply { parentFile.mkdirs() }.writeText("$name/output/$file")
        return session
    }

    private fun gallery() = dir.resolve("gallery")

    private fun copy(session: File, extensions: List<String> = listOf("jpg", "png")) =
        copyToGallery(session, "astro-process/annotated", "astro-process/output", gallery(), extensions)

    @Test
    fun copiesAnnotatedImagesWithConfiguredExtensions() {
        val session = session("m42", annotated = listOf("M42.jpg", "M42.png", "M42.tif", "M42.wcs"))

        copy(session)

        assertEquals(listOf("M42.jpg", "M42.png"), gallery().listFiles()!!.map { it.name }.filter { !it.startsWith(".") }.sorted())
        assertEquals("m42/annotated/M42.jpg", gallery().resolve("M42.jpg").readText())
    }

    @Test
    fun fallsBackToOutputImagesWithoutAnnotatedImages() {
        val session = session("m42", output = listOf("M42.jpg", "M42.tif"))

        copy(session)

        assertEquals("m42/output/M42.jpg", gallery().resolve("M42.jpg").readText())
        assertFalse(gallery().resolve("M42.tif").exists())
    }

    @Test
    fun doesNothingWithoutImages() {
        val session = session("m42")

        assertTrue(copy(session).isEmpty())
        assertFalse(gallery().exists())
    }

    @Test
    fun rerunOverwritesWhenSourceChanged() {
        val session = session("m42", annotated = listOf("M42.jpg"))
        copy(session)

        session.resolve("astro-process/annotated/M42.jpg").writeText("new content that is longer")
        copy(session)

        assertEquals("new content that is longer", gallery().resolve("M42.jpg").readText())
        assertEquals(listOf("M42.jpg"), gallery().listFiles()!!.map { it.name }.filter { !it.startsWith(".") })
    }

    @Test
    fun sameNameFromOtherSessionGetsSessionSuffix() {
        val first = session("night1", annotated = listOf("M42.jpg"))
        val second = session("night2", annotated = listOf("M42.jpg"))

        copy(first)
        copy(second)

        assertEquals("night1/annotated/M42.jpg", gallery().resolve("M42.jpg").readText())
        assertEquals("night2/annotated/M42.jpg", gallery().resolve("M42_night2.jpg").readText())

        // rerunning the second session reuses its suffixed file
        copy(second)
        assertEquals(setOf("M42.jpg", "M42_night2.jpg"), gallery().listFiles()!!.map { it.name }.filter { !it.startsWith(".") }.toSet())
    }

    @Test
    fun globalConfigMissingFileIsDisabled() {
        val config = loadGlobalConfig(dir.resolve("missing.yaml"))

        assertEquals("", config.gallery.directory)
    }

    @Test
    fun globalConfigReadsGallery() {
        val file = dir.resolve("config.yaml")
        file.writeText("gallery:\n  directory: \"E:/Astro/Gallery\"\n  extensions: [jpg]\n")

        val config = loadGlobalConfig(file)

        assertEquals("E:/Astro/Gallery", config.gallery.directory)
        assertEquals(listOf("jpg"), config.gallery.extensions)
    }

    @Test
    fun globalConfigInvalidFileIsDisabled() {
        val file = dir.resolve("config.yaml")
        file.writeText("gallery: [unbalanced")

        assertEquals("", loadGlobalConfig(file).gallery.directory)
    }

    @Test
    fun processArgsGalleryOption() {
        assertEquals("G:/gal", parseProcessArgs(listOf("--gallery", "G:/gal")).gallery)
        assertNull(parseProcessArgs(emptyList()).gallery)
        val both = parseProcessArgs(listOf("--from-stacked", "--gallery", "g"))
        assertTrue(both.fromStacked)
        assertEquals("g", both.gallery)
    }
}
