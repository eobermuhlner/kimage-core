package ch.obermuhlner.kimage.astro.process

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
)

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
fun copyResultsToGallery(config: ProcessConfig, galleryOverride: String?) {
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
 *
 * @return the files in the gallery
 */
fun copyToGallery(
    sessionDirectory: File,
    annotatedDirectory: String,
    outputDirectory: String,
    gallery: File,
    extensions: List<String>,
): List<File> {
    val wanted = extensions.map { it.lowercase().removePrefix(".") }.toSet()
    fun imagesIn(directory: String) = sessionDirectory.resolve(directory).listFiles { file ->
        file.isFile && file.extension.lowercase() in wanted
    }?.sortedBy { it.name } ?: emptyList()

    val sources = imagesIn(annotatedDirectory).ifEmpty { imagesIn(outputDirectory) }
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
