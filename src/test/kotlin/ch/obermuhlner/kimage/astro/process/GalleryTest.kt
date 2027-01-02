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

    // ---- deleted files stay deleted ----

    @Test
    fun deletedGalleryFileIsNotCopiedAgain() {
        val session = session("m42", annotated = listOf("M42_RGB.jpg", "M42_HOO.jpg"))
        copy(session)

        gallery().resolve("M42_HOO.jpg").delete()
        session.resolve("astro-process/annotated/M42_HOO.jpg").writeText("changed and longer")
        copy(session)

        assertFalse(gallery().resolve("M42_HOO.jpg").exists())
        assertTrue(gallery().resolve("M42_RGB.jpg").exists())
    }

    @Test
    fun newFilesOfTheSameSessionAreStillCopiedAfterADeletion() {
        val session = session("m42", annotated = listOf("M42_RGB.jpg"))
        copy(session)
        gallery().resolve("M42_RGB.jpg").delete()

        session.resolve("astro-process/annotated/M42_Ha.jpg").writeText("new")
        copy(session)

        assertFalse(gallery().resolve("M42_RGB.jpg").exists())
        assertTrue(gallery().resolve("M42_Ha.jpg").exists())
    }

    // ---- additional color themes ----

    @Test
    fun additionalThemesOfAnEarlierRunAreNotCopied() {
        val session = session("m42", annotated = listOf("M42_RGB.jpg", "M42_RGB_Paper.jpg", "M42_Blue.jpg"))

        copy(session)

        assertEquals(setOf("M42_RGB.jpg", "M42_Blue.jpg"), gallery().list()!!.filter { !it.startsWith(".") }.toSet())
    }

    @Test
    fun branchesWithTheNameOfAThemeAreCopied() {
        val session = session("m42", annotated = listOf("M42.jpg", "M42_Red.jpg"))
        val map = listOf("M42.jpg" to "", "M42_Red.jpg" to "Red")
            .associate { (name, branch) -> session.resolve("astro-process/annotated/$name").canonicalPath to branch }

        copyToGallery(session, "astro-process/annotated", "astro-process/output", gallery(), listOf("jpg"), emptyList(), map)

        assertEquals(setOf("M42.jpg", "M42_Red.jpg"), gallery().list()!!.filter { !it.startsWith(".") }.toSet())
    }

    // ---- branch selection ----

    private fun files(vararg names: String) = names.map { File(dir, it).apply { writeText(it) } }

    private fun branchMap(files: List<File>, vararg branches: String) =
        files.zip(branches).associate { (file, branch) -> file.canonicalPath to branch }

    @Test
    fun noBranchesConfiguredSelectsAll() {
        val f = files("a_RGB.jpg", "a_HOO.jpg")

        assertEquals(f, selectGalleryFiles(f, branchMap(f, "RGB", "HOO"), emptyList()))
    }

    @Test
    fun configuredBranchesSelectOnlyMatchingFilesIgnoringCase() {
        val f = files("a_RGB.jpg", "a_HOO.jpg", "a_Ha.jpg")

        assertEquals(listOf(f[0], f[2]), selectGalleryFiles(f, branchMap(f, "RGB", "HOO", "Ha"), listOf("rgb", "Ha")))
    }

    @Test
    fun branchNamesMatchExactlyNotBySubstring() {
        val f = files("a_RGB.jpg", "a_SynLRGB_Full.jpg")

        assertEquals(listOf(f[0]), selectGalleryFiles(f, branchMap(f, "RGB", "SynLRGB_Full"), listOf("RGB")))
    }

    @Test
    fun nothingMatchingSelectsAllFilesOfTheRun() {
        val f = files("a_RGB.jpg", "a_HOO.jpg")

        assertEquals(f, selectGalleryFiles(f, branchMap(f, "RGB", "HOO"), listOf("Typo")))
    }

    @Test
    fun sessionWithoutBranchesIsAlwaysSelected() {
        val f = files("a.jpg")

        assertEquals(f, selectGalleryFiles(f, branchMap(f, ""), listOf("RGB")))
    }

    @Test
    fun filesNotWrittenByThisRunAreIgnoredWhenFiltering() {
        val f = files("a_RGB.jpg", "a_HOO.jpg", "a_old.jpg")
        val map = branchMap(f.take(2), "RGB", "HOO")

        assertEquals(listOf(f[0]), selectGalleryFiles(f, map, listOf("RGB")))
        // nothing recorded at all: no way to filter, take everything
        assertEquals(f, selectGalleryFiles(f, emptyMap(), listOf("RGB")))
    }

    @Test
    fun copyToGalleryCopiesOnlySelectedBranches() {
        val session = session("m42", annotated = listOf("M42_RGB.jpg", "M42_HOO.jpg", "M42_Ha.jpg"))
        val annotated = session.resolve("astro-process/annotated")
        val map = mapOf(
            annotated.resolve("M42_RGB.jpg").canonicalPath to "RGB",
            annotated.resolve("M42_HOO.jpg").canonicalPath to "HOO",
            annotated.resolve("M42_Ha.jpg").canonicalPath to "Ha",
        )

        copyToGallery(session, "astro-process/annotated", "astro-process/output", gallery(), listOf("jpg"), listOf("RGB", "HOO"), map)

        assertEquals(setOf("M42_RGB.jpg", "M42_HOO.jpg"), gallery().listFiles()!!.map { it.name }.filter { !it.startsWith(".") }.toSet())
    }

    @Test
    fun effectiveBranchesLocalReplacesGlobal() {
        assertEquals(listOf("B"), effectiveGalleryBranches(listOf("B"), listOf("A")))
        assertEquals(listOf("A"), effectiveGalleryBranches(emptyList(), listOf("A")))
        assertEquals(emptyList<String>(), effectiveGalleryBranches(emptyList(), emptyList()))
    }

    @Test
    fun globalConfigReadsBranches() {
        val file = dir.resolve("config.yaml")
        file.writeText("gallery:\n  directory: g\n  branches: [RGB, HOO]\n")

        assertEquals(listOf("RGB", "HOO"), loadGlobalConfig(file).gallery.branches)
        assertEquals(emptyList<String>(), GalleryConfig().branches)
        assertEquals(emptyList<String>(), OutputFormatConfig().galleryBranches)
    }

    // ---- recording the branch of written files ----

    @Test
    fun writtenOutputsRecordTheBranchName() {
        val outputs = WrittenOutputs()
        val a = dir.resolve("a.jpg")
        val b = dir.resolve("b.jpg")

        outputs.record(a, mapOf("branchName" to "RGB"))
        outputs.record(b, emptyMap())

        assertEquals(mapOf(a.canonicalPath to "RGB", b.canonicalPath to ""), outputs.branchByPath)
    }
}
