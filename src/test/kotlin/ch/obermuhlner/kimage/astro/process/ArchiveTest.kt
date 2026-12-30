package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream

class ArchiveTest {

    @TempDir
    lateinit var dir: File

    private fun write(path: String, size: Int = 5000): File {
        val file = File(dir, path)
        file.parentFile.mkdirs()
        file.writeBytes(ByteArray(size) { (it % 7).toByte() })
        return file
    }

    private fun names(files: List<File>) = files.map { it.relativeTo(dir).invariantSeparatorsPath }.sorted()

    private fun config() = ProcessConfig()

    private fun plan(config: ProcessConfig = config(), working: File = dir, options: ArchiveOptions = ArchiveOptions()) =
        planArchive(config, working, options)

    // parseArchiveArgs

    @Test
    fun `parse defaults`() {
        val options = parseArchiveArgs(emptyList())
        assertFalse(options.dryRun)
        assertFalse(options.yes)
        assertFalse(options.force)
        assertTrue(options.intermediates)
        assertTrue(options.originals)
    }

    @Test
    fun `parse all flags`() {
        val options = parseArchiveArgs(listOf("--dry-run", "--yes", "--force", "--no-intermediates", "--no-originals"))
        assertTrue(options.dryRun)
        assertTrue(options.yes)
        assertTrue(options.force)
        assertFalse(options.intermediates)
        assertFalse(options.originals)
    }

    @Test
    fun `parse unknown flag fails`() {
        assertThrows(IllegalArgumentException::class.java) { parseArchiveArgs(listOf("--bogus")) }
    }

    // planArchive

    @Test
    fun `plan selects fit and fits frames in all frame directories`() {
        write("light1.fit")
        write("light2.FITS")
        write("bias/b1.fit")
        write("dark/d1.fits")
        write("flat/f1.fit")
        write("darkflat/df1.fit")

        assertEquals(
            listOf("bias/b1.fit", "dark/d1.fits", "darkflat/df1.fit", "flat/f1.fit", "light1.fit", "light2.FITS"),
            names(plan().compressFiles)
        )
    }

    @Test
    fun `plan ignores other formats gz subdirectories and tmp files`() {
        write("a.tif")
        write("a.png")
        write("a.jpg")
        write("a.cr2")
        write("a.fit.gz")
        write("a.fit.gz.tmp")
        write("sub/deep.fit")
        write("keep.fit")

        assertEquals(listOf("keep.fit"), names(plan().compressFiles))
    }

    @Test
    fun `plan uses configured directory names and ignores missing directories`() {
        val config = config().apply {
            format.inputDirectory = "lights"
            calibrate.biasDirectory = "my-bias"
        }
        write("lights/l.fit")
        write("my-bias/b.fit")
        write("bias/ignored.fit")

        assertEquals(listOf("lights/l.fit", "my-bias/b.fit"), names(plan(config).compressFiles))
    }

    @Test
    fun `plan does not list a file twice when directories coincide`() {
        val config = config().apply {
            calibrate.biasDirectory = "."
            calibrate.darkDirectory = "."
        }
        write("l.fit")
        assertEquals(listOf("l.fit"), names(plan(config).compressFiles))
    }

    @Test
    fun `plan excludes directories outside the working directory`() {
        val working = File(dir, "target").also { it.mkdirs() }
        write("target/l.fit")
        write("bias/shared.fit")
        write("elsewhere/dark/d.fit")
        val outside = File(dir, "outside-flat").also { it.mkdirs() }
        File(outside, "f.fit").writeBytes(ByteArray(10))

        val config = config().apply {
            calibrate.biasDirectory = "../bias"
            calibrate.darkDirectory = File(dir, "elsewhere/dark").absolutePath
            calibrate.flatDirectory = outside.absolutePath
        }
        assertEquals(listOf("target/l.fit"), names(plan(config, working).compressFiles))
    }

    @Test
    fun `plan excludes symlink escaping the working directory`() {
        val working = File(dir, "target").also { it.mkdirs() }
        val outside = File(dir, "outside").also { it.mkdirs() }
        File(outside, "b.fit").writeBytes(ByteArray(10))
        try {
            Files.createSymbolicLink(File(working, "bias").toPath(), outside.toPath())
        } catch (e: Exception) {
            return // symlinks not permitted in this environment
        }
        assertEquals(emptyList<String>(), names(plan(config(), working).compressFiles))
    }

    @Test
    fun `plan with no-originals has no files`() {
        write("l.fit")
        assertEquals(emptyList<File>(), plan(options = ArchiveOptions(originals = false)).compressFiles)
    }

    // gzipVerified

    @Test
    fun `gzipVerified round trip removes original and tmp`() {
        val original = write("l.fit", 100_000)
        val content = original.readBytes()

        val saved = gzipVerified(original)

        val gz = File(dir, "l.fit.gz")
        assertTrue(gz.exists())
        assertFalse(original.exists())
        assertFalse(File(dir, "l.fit.gz.tmp").exists())
        assertArrayEquals(content, GZIPInputStream(gz.inputStream()).use { it.readBytes() })
        assertEquals(content.size - gz.length(), saved)
    }

    @Test
    fun `gzipVerified output can be read by ImageReader`() {
        val image = MatrixImage(20, 20, Channel.Gray)
        image[Channel.Gray].applyEach { row, col, _ -> (row + col) / 40.0 }
        val fit = File(dir, "img.fit")
        ImageWriter.write(image, fit)
        val expected = ImageReader.read(fit)

        gzipVerified(fit)

        val read = ImageReader.read(File(dir, "img.fit.gz"))
        assertEquals(expected.width, read.width)
        for (y in 0 until 20) for (x in 0 until 20) {
            assertEquals(expected[Channel.Gray][y, x], read[Channel.Gray][y, x], 1e-9)
        }
    }

    // executeArchive

    @Test
    fun `execute compresses all planned files and reports count and bytes`() {
        val a = write("a.fit", 20_000)
        val b = write("bias/b.fit", 20_000)
        val before = a.length() + b.length()

        val result = executeArchive(plan())

        assertTrue(File(dir, "a.fit.gz").exists())
        assertTrue(File(dir, "bias/b.fit.gz").exists())
        assertFalse(a.exists())
        assertFalse(b.exists())
        assertEquals(2, result.compressedFiles)
        assertEquals(before - File(dir, "a.fit.gz").length() - File(dir, "bias/b.fit.gz").length(), result.compressedBytesSaved)
        assertTrue(result.failures.isEmpty())
    }

    @Test
    fun `execute continues after a failing file and keeps its original`() {
        val bad = write("bad.fit")
        write("good.fit")

        val result = executeArchive(plan()) { file ->
            if (file.name == "bad.fit") throw java.io.IOException("boom") else gzipVerified(file)
        }

        assertTrue(bad.exists())
        assertTrue(File(dir, "good.fit.gz").exists())
        assertEquals(1, result.compressedFiles)
        assertEquals(1, result.failures.size)
        assertEquals("bad.fit", result.failures[0].file.name)
        val report = formatArchiveReport(result, dryRun = false).joinToString("\n")
        assertTrue(report.contains("bad.fit"), report)
    }

    @Test
    fun `gzipVerified keeps original and removes tmp when verification fails`() {
        val original = write("l.fit")
        assertThrows(Exception::class.java) {
            gzipVerified(original) { _, tmp -> tmp.writeBytes(ByteArray(3)) }
        }
        assertTrue(original.exists())
        assertFalse(File(dir, "l.fit.gz").exists())
        assertFalse(File(dir, "l.fit.gz.tmp").exists())
    }

    // idempotence and stale tmp

    private fun snapshot(): Map<String, Long> =
        dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).invariantSeparatorsPath to it.length() }

    @Test
    fun `second run is a no-op reporting zero files and bytes`() {
        write("a.fit", 20_000)
        write("bias/b.fits", 20_000)
        val first = executeArchive(plan())
        assertEquals(2, first.compressedFiles)
        val after = snapshot()

        val second = executeArchive(plan())

        assertEquals(after, snapshot())
        assertEquals(0, second.compressedFiles)
        assertEquals(0L, second.compressedBytesSaved)
        assertTrue(second.failures.isEmpty())
    }

    @Test
    fun `stale tmp next to a frame is overwritten and removed`() {
        val original = write("l.fit", 50_000)
        val content = original.readBytes()
        File(dir, "l.fit.gz.tmp").writeBytes(ByteArray(7) { 99 })

        val result = executeArchive(plan())

        assertTrue(result.failures.isEmpty())
        assertFalse(File(dir, "l.fit.gz.tmp").exists())
        assertFalse(original.exists())
        assertArrayEquals(content, GZIPInputStream(File(dir, "l.fit.gz").inputStream()).use { it.readBytes() })
    }

    @Test
    fun `stale tmp without original is neither input nor failure`() {
        val stale = write("orphan.fit.gz.tmp")
        val result = executeArchive(plan())

        assertEquals(0, result.compressedFiles)
        assertTrue(result.failures.isEmpty())
        assertTrue(stale.exists())
    }

    @Test
    fun `existing gz next to an original is replaced after verification`() {
        val original = write("l.fit", 30_000)
        val content = original.readBytes()
        File(dir, "l.fit.gz").writeBytes(ByteArray(5) { 1 })

        val result = executeArchive(plan())

        assertTrue(result.failures.isEmpty())
        assertFalse(original.exists())
        assertArrayEquals(content, GZIPInputStream(File(dir, "l.fit.gz").inputStream()).use { it.readBytes() })
    }

    @Test
    fun `existing gz is kept and original kept when verification fails`() {
        val original = write("l.fit", 30_000)
        val oldGz = File(dir, "l.fit.gz")
        oldGz.writeBytes(ByteArray(5) { 1 })

        assertThrows(Exception::class.java) {
            gzipVerified(original) { _, tmp -> tmp.writeBytes(ByteArray(3)) }
        }

        assertTrue(original.exists())
        assertArrayEquals(ByteArray(5) { 1 }, oldGz.readBytes())
        assertFalse(File(dir, "l.fit.gz.tmp").exists())
    }

    // report and config

    @Test
    fun `report shows count and net bytes`() {
        val result = ArchiveResult(compressedFiles = 3, compressedBytesSaved = 1234)
        val report = formatArchiveReport(result, dryRun = false).joinToString("\n")
        assertTrue(report.contains("3"), report)
        assertTrue(report.contains("1234"), report)
        assertTrue(report.contains("freed"), report)
    }

    @Test
    fun `missing config file is an error`() {
        val missing = File(dir, "kimage-astro-process.yaml")
        val ex = assertThrows(IllegalStateException::class.java) { loadArchiveConfig(missing) }
        assertTrue(ex.message!!.contains("kimage-astro-process.yaml"))
    }

    // intermediates

    private fun finishedTarget() {
        write("astro-process/calibrated/a.fit")
        write("astro-process/calibrated/a_preview.jpg")
        write("astro-process/normalized/a.fit")
        write("astro-process/aligned/a.fit")
        write("astro-process/aligned/a.transform")
        write("astro-process/aligned/a.match")
        write("astro-process/aligned/a_preview.jpg")
        write("astro-process/aligned/stars.yaml")
        write("astro-process/aligned/sub/b.tif")
        write("astro-process/stacked/s.fit")
        write("astro-process/enhanced/e.tif")
        write("astro-process/output/out.png")
        write("astro-process/reference.wcs")
        write("astro-process/master/bias.fit")
        write("l.fit")
    }

    private fun exists(path: String) = File(dir, path).exists()

    @Test
    fun `finished target deletes intermediates and keeps results`() {
        finishedTarget()
        val result = executeArchive(plan())
        assertFalse(exists("astro-process/calibrated/a.fit"))
        assertFalse(exists("astro-process/calibrated/a_preview.jpg"))
        assertFalse(exists("astro-process/calibrated"))
        assertFalse(exists("astro-process/normalized"))
        assertFalse(exists("astro-process/aligned/a.fit"))
        assertFalse(exists("astro-process/aligned/a.transform"))
        assertFalse(exists("astro-process/aligned/a.match"))
        assertFalse(exists("astro-process/aligned/sub"))
        assertTrue(exists("astro-process/aligned/stars.yaml"))
        assertTrue(exists("astro-process/stacked/s.fit"))
        assertTrue(exists("astro-process/enhanced/e.tif"))
        assertTrue(exists("astro-process/output/out.png"))
        assertTrue(exists("astro-process/reference.wcs"))
        assertTrue(exists("astro-process/master/bias.fit"))
        assertEquals(8, result.intermediateFiles)
        assertEquals(8L * 5000, result.intermediateBytes)
        assertFalse(result.refused)
    }

    @Test
    fun `configured intermediate directory names are used`() {
        val config = config()
        config.calibrate.calibratedOutputDirectory = "c"
        config.normalizeBackground.outputDirectory = "n"
        config.align.alignedOutputDirectory = "al"
        config.stack.stackedOutputDirectory = "st"
        config.output.outputDirectory = "out"
        write("c/a.fit"); write("n/a.fit"); write("al/a.fit"); write("st/s.fit"); write("out/o.png")
        write("astro-process/calibrated/keep.fit")
        executeArchive(plan(config))
        assertFalse(exists("c")); assertFalse(exists("n")); assertFalse(exists("al"))
        assertTrue(exists("st/s.fit")); assertTrue(exists("out/o.png"))
        assertTrue(exists("astro-process/calibrated/keep.fit"))
    }

    @Test
    fun `missing output keeps intermediates and still compresses originals`() {
        write("astro-process/aligned/a.fit")
        write("astro-process/stacked/s.fit")
        write("l.fit")
        val result = executeArchive(plan())
        assertTrue(exists("astro-process/aligned/a.fit"))
        assertTrue(result.refused)
        assertEquals(1, result.compressedFiles)
        assertTrue(exists("l.fit.gz"))
        val report = formatArchiveReport(result, false).joinToString("\n")
        assertTrue(report.contains("final output is missing"), report)
    }

    @Test
    fun `empty stacked keeps intermediates and names the stacked result`() {
        write("astro-process/aligned/a.fit")
        write("astro-process/output/o.png")
        File(dir, "astro-process/stacked").mkdirs()
        val result = executeArchive(plan())
        assertTrue(exists("astro-process/aligned/a.fit"))
        assertTrue(result.refused)
        val report = formatArchiveReport(result, false).joinToString("\n")
        assertTrue(report.contains("stacked result is missing"), report)
        assertFalse(report.contains("final output is missing"), report)
    }

    @Test
    fun `force deletes intermediates despite refused guard`() {
        write("astro-process/aligned/a.fit")
        val result = executeArchive(plan(options = ArchiveOptions(force = true)))
        assertFalse(exists("astro-process/aligned"))
        assertFalse(result.refused)
    }

    @Test
    fun `no-intermediates keeps intermediates and compresses originals`() {
        finishedTarget()
        executeArchive(plan(options = ArchiveOptions(intermediates = false)))
        assertTrue(exists("astro-process/aligned/a.fit"))
        assertTrue(exists("l.fit.gz"))
    }

    @Test
    fun `no-originals deletes intermediates and keeps originals`() {
        finishedTarget()
        executeArchive(plan(options = ArchiveOptions(originals = false)))
        assertFalse(exists("astro-process/aligned/a.fit"))
        assertTrue(exists("l.fit"))
        assertFalse(exists("l.fit.gz"))
    }

    @Test
    fun `no-intermediates does not refuse for missing output`() {
        write("l.fit")
        val result = executeArchive(plan(options = ArchiveOptions(intermediates = false)))
        assertFalse(result.refused)
    }

    @Test
    fun `dangerous intermediate directories are never deleted`() {
        val sub = File(dir, "target")
        sub.mkdirs()
        File(sub, "keep.fit").writeBytes(ByteArray(10))
        File(dir, "outer.fit").writeBytes(ByteArray(10))
        for (name in listOf(".", "..", "", sub.absolutePath, dir.absolutePath)) {
            val config = config()
            config.calibrate.calibratedOutputDirectory = name
            config.normalizeBackground.outputDirectory = name
            config.align.alignedOutputDirectory = name
            val p = planArchive(config, sub, ArchiveOptions(force = true, originals = false))
            executeArchive(p)
            assertTrue(File(sub, "keep.fit").exists(), name)
            assertTrue(File(dir, "outer.fit").exists(), name)
            assertTrue(sub.exists(), name)
        }
    }

    @Test
    fun `missing intermediate directories are skipped`() {
        write("astro-process/stacked/s.fit")
        write("astro-process/output/o.png")
        val result = executeArchive(plan())
        assertEquals(0, result.intermediateFiles)
        assertFalse(result.refused)
    }

    @Test
    fun `report has intermediates line compression line and total`() {
        val result = ArchiveResult(compressedFiles = 3, compressedBytesSaved = 1000, intermediateFiles = 4, intermediateBytes = 234)
        val lines = formatArchiveReport(result, false)
        assertTrue(lines.any { it.contains("intermediates") && it.contains("4") && it.contains("234") }, lines.toString())
        assertTrue(lines.any { it.contains("Total") && it.contains("7") && it.contains("1234") }, lines.toString())
    }

    // dry run and confirmation

    private fun reader(text: String) = java.io.BufferedReader(java.io.StringReader(text))

    @Test
    fun `dry run changes nothing and uses would free wording`() {
        finishedTarget()
        val before = snapshot()
        val result = dryRunArchive(plan())
        assertEquals(before, snapshot())
        val report = formatArchiveReport(result, true).joinToString("\n")
        assertTrue(report.contains("would free"), report)
        assertFalse(report.contains(" freed"), report)
    }

    @Test
    fun `dry run numbers equal a real run`() {
        finishedTarget()
        write("b/bias1.fit", 20000)
        val config = config()
        config.calibrate.biasDirectory = "b"
        val dry = dryRunArchive(plan(config))
        val real = executeArchive(plan(config))
        assertEquals(real.intermediateFiles, dry.intermediateFiles)
        assertEquals(real.intermediateBytes, dry.intermediateBytes)
        assertEquals(real.compressedFiles, dry.compressedFiles)
        assertEquals(real.compressedBytesSaved, dry.compressedBytesSaved)
        assertEquals(real.refused, dry.refused)
    }

    @Test
    fun `dry run reports refusal and does not delete`() {
        write("astro-process/aligned/a.fit")
        val result = dryRunArchive(plan())
        assertTrue(result.refused)
        assertEquals(0, result.intermediateFiles)
        assertTrue(exists("astro-process/aligned/a.fit"))
    }

    @Test
    fun `confirmation accepts y and yes in any case`() {
        for (answer in listOf("y", "yes", "YES", "Y", " Yes ")) {
            assertTrue(confirmArchive(plan(), reader("$answer\n"), {}), answer)
        }
    }

    @Test
    fun `confirmation declines n empty other and end of input`() {
        for (answer in listOf("n\n", "\n", "maybe\n", "")) {
            assertFalse(confirmArchive(plan(), reader(answer), {}), answer)
        }
    }

    @Test
    fun `confirmation shows plan summary before prompting`() {
        finishedTarget()
        val out = mutableListOf<String>()
        confirmArchive(plan(), reader("n\n"), { out.add(it) })
        val text = out.joinToString("\n")
        assertTrue(text.contains("would free"), text)
        assertTrue(text.contains("Continue"), text)
    }

    @Test
    fun `run without yes and declined input changes nothing and fails`() {
        finishedTarget()
        File(dir, "kimage-astro-process.yaml").writeText("version: \"${currentVersion()}\"")
        val before = snapshot()
        val status = runArchiveCommand(emptyList(), File(dir, "kimage-astro-process.yaml"), dir, reader("n\n"))
        assertEquals(1, status)
        assertEquals(before, snapshot())
    }

    @Test
    fun `run without yes and no input aborts`() {
        finishedTarget()
        File(dir, "kimage-astro-process.yaml").writeText("version: \"${currentVersion()}\"")
        val before = snapshot()
        assertEquals(1, runArchiveCommand(emptyList(), File(dir, "kimage-astro-process.yaml"), dir, null))
        assertEquals(before, snapshot())
    }

    @Test
    fun `run with confirmation proceeds`() {
        finishedTarget()
        File(dir, "kimage-astro-process.yaml").writeText("version: \"${currentVersion()}\"")
        assertEquals(0, runArchiveCommand(emptyList(), File(dir, "kimage-astro-process.yaml"), dir, reader("yes\n")))
        assertTrue(exists("l.fit.gz"))
        assertFalse(exists("astro-process/aligned/a.fit"))
    }

    @Test
    fun `run with dry run needs no confirmation and changes nothing`() {
        finishedTarget()
        File(dir, "kimage-astro-process.yaml").writeText("version: \"${currentVersion()}\"")
        val before = snapshot()
        assertEquals(0, runArchiveCommand(listOf("--dry-run"), File(dir, "kimage-astro-process.yaml"), dir, null))
        assertEquals(before, snapshot())
    }

    @Test
    fun `archived frame from the command is read back identical through ImageReader`() {
        finishedTarget()
        val image = MatrixImage(20, 20, Channel.Gray)
        image[Channel.Gray].applyEach { row, col, _ -> (row * 3 + col) / 80.0 }
        val fit = File(dir, "l.fit")
        ImageWriter.write(image, fit)
        val expected = ImageReader.read(fit)
        File(dir, "kimage-astro-process.yaml").writeText("version: \"${currentVersion()}\"")

        assertEquals(0, runArchiveCommand(listOf("--yes"), File(dir, "kimage-astro-process.yaml"), dir, null))

        assertFalse(exists("l.fit"))
        val read = ImageReader.read(File(dir, "l.fit.gz"))
        assertEquals(expected.width, read.width)
        assertEquals(expected.height, read.height)
        for (y in 0 until 20) for (x in 0 until 20) {
            assertEquals(expected[Channel.Gray][y, x], read[Channel.Gray][y, x], 0.0)
        }
    }
}
