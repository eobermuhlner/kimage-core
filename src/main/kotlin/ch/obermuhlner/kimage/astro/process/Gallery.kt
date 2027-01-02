package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.ColorTheme
import ch.obermuhlner.kimage.util.Log
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Settings that are shared by all sessions of a user, read from `~/.kimage-astro-process/config.yaml`. */
data class GlobalConfig(
    var gallery: GalleryConfig = GalleryConfig(),
)

/** Central directory that receives a copy of the final images of every processed session. */
data class GalleryConfig(
    /** The gallery directory, empty to disable the gallery. */
    var directory: String = "",
    /** The image file extensions that are copied. */
    var extensions: List<String> = listOf("jpg", "png"),
    /**
     * The branches (the `{branchName}` of the output) to copy, empty to copy all.
     * Overridden by `output.galleryBranches` of a session.
     */
    var branches: List<String> = emptyList(),
)

/** Remembers the branch of every output file written by a run, so that the gallery can select by branch. */
class WrittenOutputs {
    /** Canonical path of the written file to its branch name, empty for outputs without a branch. */
    val branchByPath = mutableMapOf<String, String>()

    fun record(file: File, infoTokens: Map<String, String>) {
        branchByPath[file.canonicalPath] = infoTokens[InfoTokens.branchName.name] ?: ""
    }
}

/** The branches of the session ([local], `output.galleryBranches`) replace the [global] ones if the session has any. */
fun effectiveGalleryBranches(local: List<String>, global: List<String>): List<String> =
    local.ifEmpty { global }

/**
 * Selects the [candidates] that go to the gallery.
 *
 * Without [branches] all candidates are selected. Otherwise only the files of the run (in [branchByPath])
 * of one of the branches, compared ignoring case. All files of the run are selected if the run has no branches,
 * if no file matches (a warning names the branches), or if nothing is known about the files.
 */
internal fun selectGalleryFiles(candidates: List<File>, branchByPath: Map<String, String>, branches: List<String>): List<File> {
    if (branches.isEmpty()) return candidates
    val known = candidates.filter { it.canonicalPath in branchByPath }
    if (known.isEmpty()) return candidates
    if (known.all { branchByPath.getValue(it.canonicalPath).isEmpty() }) return known

    val wanted = branches.map { it.lowercase() }.toSet()
    fun branchOf(file: File) = branchByPath.getValue(file.canonicalPath)
    val matching = known.filter { branchOf(it).isEmpty() || branchOf(it).lowercase() in wanted }
    if (matching.none { branchOf(it).isNotEmpty() }) {
        Log.info("WARNING: none of the gallery branches ${branches.joinToString()} exist (found: ${known.map { branchOf(it) }.distinct().joinToString()}), copying all")
        return known
    }
    return matching
}

/** The end of the file name of an annotated image with an additional theme of `annotate.decorate.colorThemes`. */
internal fun additionalThemeSuffix(theme: ColorTheme): String = "_${theme.name}"

/**
 * Removes the annotated images with an additional theme, also those of earlier runs:
 * the name is the one of another image with the name of a theme as suffix, and it is not a normal output of this run (in [branchByPath]).
 */
private fun withoutAdditionalThemes(files: List<File>, branchByPath: Map<String, String>): List<File> {
    val names = files.map { it.name }.toSet()
    return files.filter { file ->
        file.canonicalPath in branchByPath || ColorTheme.entries.none { theme ->
            val suffix = additionalThemeSuffix(theme)
            file.nameWithoutExtension.endsWith(suffix) && "${file.nameWithoutExtension.removeSuffix(suffix)}.${file.extension}" in names
        }
    }
}

val globalConfigFile: File
    get() = File(System.getProperty("user.home"), ".kimage-astro-process/config.yaml")

/** Loads the global configuration, a missing or invalid file results in the default (disabled) configuration. */
fun loadGlobalConfig(file: File = globalConfigFile): GlobalConfig {
    if (!file.isFile) return GlobalConfig()
    return try {
        file.reader().use { Yaml().loadAs(it, GlobalConfig::class.java) } ?: GlobalConfig()
    } catch (e: Exception) {
        Log.info("WARNING: ignoring invalid global configuration $file: ${e.message}")
        GlobalConfig()
    }
}

/**
 * Copies the final images of the session in the current directory to the gallery,
 * given by [galleryOverride] or by the global configuration. A failure only logs a warning.
 */
fun copyResultsToGallery(config: ProcessConfig, galleryOverride: String?, writtenOutputs: WrittenOutputs = WrittenOutputs()) {
    try {
        val global = loadGlobalConfig()
        val directory = galleryOverride ?: global.gallery.directory
        if (directory.isBlank()) return
        copyToGallery(
            File("."),
            config.annotate.annotatedOutputDirectory,
            config.output.outputDirectory,
            File(directory),
            global.gallery.extensions,
            effectiveGalleryBranches(config.output.galleryBranches, global.gallery.branches),
            writtenOutputs.branchByPath,
        )
    } catch (e: Exception) {
        Log.info("WARNING: could not copy to the gallery: ${e.message}")
    }
}

private const val GALLERY_INDEX = ".gallery-index.properties"

/**
 * Copies the final images of a session into the [gallery] directory.
 *
 * Takes the images with one of the [extensions] from [annotatedDirectory], or from [outputDirectory]
 * if the session has no annotated images.
 * The gallery remembers the source of every file, so that a rerun of a session overwrites its own files,
 * while the same file name from another session gets the session directory name as suffix.
 * A file that was copied before and has been deleted from the gallery is not copied again.
 *
 * The additional themes of `annotate.decorate.colorThemes` are not copied.
 * With [branches] only the files of these branches are copied, see [selectGalleryFiles].
 *
 * @return the files in the gallery
 */
fun copyToGallery(
    sessionDirectory: File,
    annotatedDirectory: String,
    outputDirectory: String,
    gallery: File,
    extensions: List<String>,
    branches: List<String> = emptyList(),
    branchByPath: Map<String, String> = emptyMap(),
): List<File> {
    val wanted = extensions.map { it.lowercase().removePrefix(".") }.toSet()
    fun imagesIn(directory: String) = sessionDirectory.resolve(directory).listFiles { file ->
        file.isFile && file.extension.lowercase() in wanted
    }?.sortedBy { it.name } ?: emptyList()

    val annotated = withoutAdditionalThemes(imagesIn(annotatedDirectory), branchByPath)
    val sources = selectGalleryFiles(annotated.ifEmpty { imagesIn(outputDirectory) }, branchByPath, branches)
    if (sources.isEmpty()) return emptyList()

    gallery.mkdirs()
    val indexFile = gallery.resolve(GALLERY_INDEX)
    val index = Properties()
    if (indexFile.isFile) indexFile.inputStream().use { index.load(it) }
    val sessionName = sessionDirectory.canonicalFile.name

    val result = mutableListOf<File>()
    for (source in sources) {
        val sourcePath = source.canonicalPath
        val name = index.stringPropertyNames().firstOrNull { index.getProperty(it) == sourcePath }
            ?: freeName(source, sessionName, gallery, index)
        val target = gallery.resolve(name)
        if (!target.exists() && index.containsKey(name)) {
            // copied before and deleted from the gallery since: stays deleted
            continue
        }
        if (!target.exists() || target.length() != source.length() || target.lastModified() != source.lastModified()) {
            Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            Log.info("Copied $source to $target")
        }
        index.setProperty(name, sourcePath)
        result.add(target)
    }

    indexFile.outputStream().use { index.store(it, "Source of the gallery files") }
    return result
}

private fun freeName(source: File, sessionName: String, gallery: File, index: Properties): String {
    fun taken(name: String) = gallery.resolve(name).exists() || index.containsKey(name)
    if (!taken(source.name)) return source.name
    val base = source.nameWithoutExtension + "_" + sessionName
    var candidate = "$base.${source.extension}"
    var counter = 2
    while (taken(candidate)) {
        candidate = "${base}_$counter.${source.extension}"
        counter++
    }
    return candidate
}
