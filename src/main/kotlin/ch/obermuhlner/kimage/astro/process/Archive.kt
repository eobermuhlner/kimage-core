package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.calibrationDirectory
import ch.obermuhlner.kimage.core.image.io.imageExtension
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Options of the `archive` command. */
data class ArchiveOptions(
    val dryRun: Boolean = false,
    val yes: Boolean = false,
    val intermediates: Boolean = true,
    val originals: Boolean = true,
    val force: Boolean = false,
)

/** Parses the arguments after `archive`. Throws [IllegalArgumentException] for an unknown flag. */
fun parseArchiveArgs(args: List<String>): ArchiveOptions {
    var options = ArchiveOptions()
    for (arg in args) {
        options = when (arg) {
            "--dry-run" -> options.copy(dryRun = true)
            "--yes" -> options.copy(yes = true)
            "--force" -> options.copy(force = true)
            "--no-intermediates" -> options.copy(intermediates = false)
            "--no-originals" -> options.copy(originals = false)
            else -> throw IllegalArgumentException("Unknown archive option: $arg")
        }
    }
    return options
}

/** What `archive` would do, computed without changing anything on disk. */
data class ArchivePlan(
    val workingDirectory: File,
    val options: ArchiveOptions,
    val compressFiles: List<File>,
    /** Existing intermediate directories strictly below the working directory. */
    val intermediateDirectories: List<File> = emptyList(),
    /** Reasons why the guard refuses to delete intermediates; empty if the guard passes. */
    val guardProblems: List<String> = emptyList(),
    /** Which directories are not touched and why. */
    val skippedMessages: List<String> = emptyList(),
) {
    /** True if intermediates are requested but the guard refuses (and `--force` is not given). */
    val refused: Boolean get() = options.intermediates && guardProblems.isNotEmpty() && !options.force

    val deleteIntermediates: Boolean get() = options.intermediates && !refused
}

class ArchiveFailure(val file: File, val message: String)

data class ArchiveResult(
    val compressedFiles: Int = 0,
    val compressedBytesSaved: Long = 0,
    val failures: List<ArchiveFailure> = emptyList(),
    val intermediateFiles: Int = 0,
    val intermediateBytes: Long = 0,
    val refused: Boolean = false,
    val refusalMessages: List<String> = emptyList(),
    val skippedMessages: List<String> = emptyList(),
)

private val intermediateFileExtensions = setOf("fit", "fits", "tif", "tiff", "png", "jpg", "jpeg", "bmp", "gif", "dimg", "transform", "match")

private fun isIntermediateFile(file: File) = file.imageExtension in intermediateFileExtensions

private fun hasRegularFile(directory: File): Boolean {
    if (!directory.isDirectory) return false
    return Files.walk(directory.toPath()).use { stream -> stream.anyMatch { Files.isRegularFile(it) } }
}

private fun intermediateFilesIn(directory: File): List<File> =
    Files.walk(directory.toPath()).use { stream ->
        stream.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }
            .map { it.toFile() }
            .filter { isIntermediateFile(it) }
            .toList()
    }

/** Loads the config of the working directory, failing clearly if it does not exist (no default fallback). */
fun loadArchiveConfig(configFile: File): ProcessConfig {
    check(configFile.exists()) { "Configuration file ${configFile.name} not found in ${configFile.absoluteFile.parent}; nothing archived." }
    return loadProcessConfig(configFile)
}

private fun canonicalOrNull(file: File): File? = try {
    file.canonicalFile
} catch (e: IOException) {
    null
}

/**
 * The existing directories with original frames: the input and calibration directories of the working directory and of
 * every session, inside or outside the working directory.
 */
private fun originalDirectories(config: ProcessConfig, workingDirectory: File): List<File> {
    fun directories(baseDirectory: File, calibrate: CalibrateConfig, searchParentDirectories: Boolean): List<File> =
        listOf(baseDirectory.resolve(config.format.inputDirectory)) +
            listOf(calibrate.biasDirectory, calibrate.darkDirectory, calibrate.flatDirectory, calibrate.darkflatDirectory)
                .mapNotNull { calibrationDirectory(baseDirectory, it, searchParentDirectories) }

    val sessions = config.sessions.orEmpty()
    // the sessions search the calibration frames in the parent directories themselves
    val searchParentDirectories = config.calibrate.searchParentDirectories
    val directories = directories(workingDirectory, config.calibrate, searchParentDirectories && sessions.isEmpty()) +
        sessions.flatMap { directories(sessionDirectory(workingDirectory, it), it.calibrate.applyTo(config.calibrate), searchParentDirectories) }
    return directories.mapNotNull { canonicalOrNull(it) }.filter { it.isDirectory }.distinct()
}

fun planArchive(config: ProcessConfig, workingDirectory: File, options: ArchiveOptions): ArchivePlan {
    val root = workingDirectory.canonicalFile
    val skippedMessages = mutableListOf<String>()
    val (originalDirectories, outsideDirectories) = originalDirectories(config, workingDirectory).partition { it.toPath().startsWith(root.toPath()) }
    val files = mutableListOf<File>()
    if (options.originals) {
        for (directory in originalDirectories) {
            val listed = directory.listFiles() ?: continue
            for (file in listed.sortedBy { it.name }) {
                if (!file.isFile) continue
                if (!file.name.lowercase().let { it.endsWith(".fit") || it.endsWith(".fits") }) continue
                if (file.imageExtension !in listOf("fit", "fits")) continue
                files.add(file)
            }
        }
        outsideDirectories.mapTo(skippedMessages) { "$it is outside of the working directory, its frames are not compressed" }
    }

    val intermediateDirectories = mutableListOf<File>()
    val guardProblems = mutableListOf<String>()
    if (options.intermediates) {
        val names = listOf(
            config.calibrate.calibratedOutputDirectory,
            config.normalizeBackground.outputDirectory,
            config.align.alignedOutputDirectory,
        )
        for (name in names) {
            val directory = canonicalOrNull(workingDirectory.resolve(name)) ?: continue
            if (!directory.isDirectory) continue
            val path = directory.toPath()
            if (path == root.toPath() || !path.startsWith(root.toPath())) continue
            // the output directories may be inside the working directory, even if this is also the input directory
            val originals = originalDirectories.find { it.toPath().startsWith(path) || (it != root && path.startsWith(it.toPath())) }
            if (originals != null) {
                skippedMessages.add("$directory is not deleted because it shares files with the directory $originals of the original frames")
                continue
            }
            if (directory !in intermediateDirectories) intermediateDirectories.add(directory)
        }
        if (!hasRegularFile(workingDirectory.resolve(config.output.outputDirectory))) {
            guardProblems.add("the final output is missing (no file in ${config.output.outputDirectory})")
        }
        if (!hasRegularFile(workingDirectory.resolve(config.stack.stackedOutputDirectory))) {
            guardProblems.add("the stacked result is missing (no file in ${config.stack.stackedOutputDirectory})")
        }
    }
    return ArchivePlan(workingDirectory, options, files, intermediateDirectories, guardProblems, skippedMessages.distinct())
}

private fun deleteIntermediates(plan: ArchivePlan, failures: MutableList<ArchiveFailure>): Pair<Int, Long> {
    val root = plan.workingDirectory.canonicalFile.toPath()
    var count = 0
    var bytes = 0L
    for (directory in plan.intermediateDirectories) {
        val path = directory.canonicalFile.toPath()
        if (path == root || !path.startsWith(root)) continue
        if (!directory.isDirectory) continue
        for (file in intermediateFilesIn(directory)) {
            try {
                val size = file.length()
                Files.delete(file.toPath())
                count++
                bytes += size
            } catch (e: Exception) {
                failures.add(ArchiveFailure(file, e.message ?: e.javaClass.simpleName))
            }
        }
        // remove directories that became empty, deepest first
        val directories = Files.walk(directory.toPath()).use { stream ->
            stream.filter { Files.isDirectory(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }.map { it.toFile() }.toList()
        }
        for (sub in directories.sortedByDescending { it.path.length }) {
            if (sub.list()?.isEmpty() == true) sub.delete()
        }
    }
    return count to bytes
}

/**
 * Compresses [file] into `file.gz`, verifies the result byte-for-byte against the original and only then removes the
 * original. Returns the net bytes saved. On any failure the original is kept, the temporary file removed and an
 * exception thrown.
 *
 * [afterWrite] is a test seam called with the original and the temporary file before verification.
 */
fun gzipVerified(file: File, afterWrite: (File, File) -> Unit = { _, _ -> }): Long {
    val target = File(file.parentFile, file.name + ".gz")
    val tmp = File(file.parentFile, file.name + ".gz.tmp")
    try {
        file.inputStream().buffered().use { input ->
            GZIPOutputStream(tmp.outputStream().buffered()).use { out -> input.copyTo(out) }
        }
        afterWrite(file, tmp)
        val identical = file.inputStream().buffered().use { a ->
            tmp.inputStream().buffered().use { raw -> GZIPInputStream(raw).use { b -> sameContent(a, b) } }
        }
        if (!identical) throw IOException("Verification failed: compressed content differs from ${file.name}")
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (e: Exception) {
        tmp.delete()
        throw e
    }
    val saved = file.length() - target.length()
    Files.delete(file.toPath())
    return saved
}

private fun sameContent(a: InputStream, b: InputStream): Boolean {
    val bufferA = ByteArray(64 * 1024)
    val bufferB = ByteArray(64 * 1024)
    while (true) {
        val readA = a.readNBytes(bufferA, 0, bufferA.size)
        val readB = b.readNBytes(bufferB, 0, bufferB.size)
        if (readA != readB) return false
        if (readA == 0) return true
        if (!bufferA.copyOf(readA).contentEquals(bufferB.copyOf(readB))) return false
    }
}

fun executeArchive(plan: ArchivePlan, compress: (File) -> Long = { gzipVerified(it) }): ArchiveResult {
    var count = 0
    var saved = 0L
    val failures = mutableListOf<ArchiveFailure>()
    for (file in plan.compressFiles) {
        try {
            saved += compress(file)
            count++
        } catch (e: Exception) {
            failures.add(ArchiveFailure(file, e.message ?: e.javaClass.simpleName))
        }
    }
    var deletedFiles = 0
    var deletedBytes = 0L
    if (plan.deleteIntermediates) {
        val (c, b) = deleteIntermediates(plan, failures)
        deletedFiles = c
        deletedBytes = b
    }
    return ArchiveResult(
        compressedFiles = count,
        compressedBytesSaved = saved,
        failures = failures,
        intermediateFiles = deletedFiles,
        intermediateBytes = deletedBytes,
        refused = plan.refused,
        refusalMessages = if (plan.refused) plan.guardProblems else emptyList(),
        skippedMessages = plan.skippedMessages,
    )
}

fun formatArchiveReport(result: ArchiveResult, dryRun: Boolean): List<String> {
    val verb = if (dryRun) "would free" else "freed"
    val lines = mutableListOf<String>()
    lines.add("Deleted intermediates: ${result.intermediateFiles} files, $verb ${result.intermediateBytes} bytes")
    lines.add("Compressed originals: ${result.compressedFiles} files, $verb ${result.compressedBytesSaved} bytes")
    lines.add("Total: ${result.intermediateFiles + result.compressedFiles} files, $verb ${result.intermediateBytes + result.compressedBytesSaved} bytes")
    if (result.refused) {
        lines.add("REFUSED: intermediates were not deleted because " + result.refusalMessages.joinToString(" and ") + ". Use --force to delete them anyway.")
    }
    result.skippedMessages.mapTo(lines) { "SKIPPED: $it" }
    for (failure in result.failures) {
        lines.add("FAILED: ${failure.file} (${failure.message})")
    }
    return lines
}

/** Size of [file] after gzip compression, measured by compressing into a counting sink (same size as a real run). */
private fun gzipSize(file: File): Long {
    var size = 0L
    val sink = object : java.io.OutputStream() {
        override fun write(b: Int) { size++ }
        override fun write(b: ByteArray, off: Int, len: Int) { size += len }
    }
    file.inputStream().buffered().use { input ->
        GZIPOutputStream(sink).use { out -> input.copyTo(out) }
    }
    return size
}

/**
 * Computes what [executeArchive] would report, without changing anything on disk. The compressed size is measured by
 * compressing in memory-free streaming fashion into a counting sink, so the numbers equal those of a real run.
 */
fun dryRunArchive(plan: ArchivePlan): ArchiveResult {
    var count = 0
    var saved = 0L
    val failures = mutableListOf<ArchiveFailure>()
    for (file in plan.compressFiles) {
        try {
            saved += file.length() - gzipSize(file)
            count++
        } catch (e: Exception) {
            failures.add(ArchiveFailure(file, e.message ?: e.javaClass.simpleName))
        }
    }
    var deletedFiles = 0
    var deletedBytes = 0L
    if (plan.deleteIntermediates) {
        val root = plan.workingDirectory.canonicalFile.toPath()
        for (directory in plan.intermediateDirectories) {
            val path = directory.canonicalFile.toPath()
            if (path == root || !path.startsWith(root) || !directory.isDirectory) continue
            for (file in intermediateFilesIn(directory)) {
                deletedFiles++
                deletedBytes += file.length()
            }
        }
    }
    return ArchiveResult(
        compressedFiles = count,
        compressedBytesSaved = saved,
        failures = failures,
        intermediateFiles = deletedFiles,
        intermediateBytes = deletedBytes,
        refused = plan.refused,
        refusalMessages = if (plan.refused) plan.guardProblems else emptyList(),
        skippedMessages = plan.skippedMessages,
    )
}

/**
 * Prints the plan summary (as a dry run report) and asks for confirmation. Only `y` or `yes` (case-insensitive)
 * confirms; any other answer or end of input declines.
 */
fun confirmArchive(plan: ArchivePlan, reader: java.io.BufferedReader, out: (String) -> Unit = { println(it) }): Boolean {
    out("The following would be done in ${plan.workingDirectory.canonicalFile}:")
    formatArchiveReport(dryRunArchive(plan), true).forEach { out(it) }
    out("Continue? [y/N]")
    val answer = try {
        reader.readLine()
    } catch (e: IOException) {
        null
    } ?: return false
    return answer.trim().lowercase().let { it == "y" || it == "yes" }
}

/**
 * Runs the `archive` command in [workingDirectory] and returns the process exit status.
 * [input] is used for the confirmation prompt; null means no standard input is available.
 */
fun runArchiveCommand(
    args: List<String>,
    configFile: File,
    workingDirectory: File,
    input: java.io.BufferedReader? = System.`in`.bufferedReader(),
): Int {
    val options = try {
        parseArchiveArgs(args)
    } catch (e: IllegalArgumentException) {
        println(e.message)
        return 1
    }
    val config = try {
        loadArchiveConfig(configFile)
    } catch (e: IllegalStateException) {
        println(e.message)
        return 1
    }
    val plan = planArchive(config, workingDirectory, options)
    if (options.dryRun) {
        val dry = dryRunArchive(plan)
        formatArchiveReport(dry, true).forEach { println(it) }
        return if (dry.failures.isEmpty() && !dry.refused) 0 else 1
    }
    if (!options.yes) {
        if (input == null || !confirmArchive(plan, input)) {
            println("Archive aborted, nothing changed.")
            return 1
        }
    }
    val result = executeArchive(plan)
    formatArchiveReport(result, false).forEach { println(it) }
    return if (result.failures.isEmpty() && !result.refused) 0 else 1
}
