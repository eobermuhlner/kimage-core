package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.CropRectangle
import org.yaml.snakeyaml.Yaml
import java.io.File

/**
 * Everything the enhance, annotate and output steps need to know about a stacked image, written next to it
 * (`<stacked name>.json`) so that `process --from-stacked` does not need the calibrated, normalized or aligned frames.
 */
data class StackedMetadata(
    val version: Int = CURRENT_VERSION,
    /** File name of the stacked image, in the same directory as the metadata. */
    val stackedFile: String,
    val algorithm: String,
    val stackedCount: Int,
    val inputCount: Int,
    /** The tokens of the output and annotation file names (first input, file name tokens, calibration, solved position, `wcs.*`). */
    val tokens: Map<String, String>,
    /** Size of the reference frame, which has the geometry of the (not drizzled) stacked image. */
    val referenceWidth: Int,
    val referenceHeight: Int,
    /** The part of the stacked image that is covered by enough frames, `null` if the image is not cropped. */
    val autoCrop: CropRectangle?,
    /** The `stack.autoCrop.minCoverage` that [autoCrop] was computed with. */
    val minCoverage: Double?,
    /** The plate solve of the reference frame, `null` if the plate solve is disabled. */
    val wcs: Map<String, String>?,
    /** Names of the frames that were stacked. */
    val frames: List<String>,
    /** Names of the frames that were rejected, with the reason. */
    val rejected: Map<String, String>,
    /** File name of the coverage mask of a stitched mosaic (in the same directory), `null` if there is none (not a mosaic, or an older file). */
    val coverageFile: String? = null,
    /** Exposure time in seconds of every stacked frame (of all panels of a mosaic), `null` in a file of an older version. */
    val exposures: List<Double?>? = null,
    /** Observation time (`yyyy-MM-ddTHH:mm:ss` or `yyyy-MM-dd`) of every stacked frame, `null` in a file of an older version. */
    val observationTimes: List<String?>? = null,
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

/** Returns the metadata file that belongs to the [stackedImage]. */
fun stackedMetadataFile(stackedImage: File): File =
    stackedImage.resolveSibling("${stackedImage.nameWithoutExtension}.json")

fun writeStackedMetadata(file: File, metadata: StackedMetadata) {
    file.parentFile?.mkdirs()
    val crop = metadata.autoCrop
    val fields = listOf(
        "version" to metadata.version.toString(),
        "stackedFile" to jsonString(metadata.stackedFile),
        "algorithm" to jsonString(metadata.algorithm),
        "stackedCount" to metadata.stackedCount.toString(),
        "inputCount" to metadata.inputCount.toString(),
        "tokens" to jsonStringMap(metadata.tokens),
        "referenceWidth" to metadata.referenceWidth.toString(),
        "referenceHeight" to metadata.referenceHeight.toString(),
        "autoCrop" to if (crop == null) "null" else "{\"x\": ${crop.x}, \"y\": ${crop.y}, \"width\": ${crop.width}, \"height\": ${crop.height}}",
        "minCoverage" to (metadata.minCoverage?.toString() ?: "null"),
        "wcs" to (metadata.wcs?.let { jsonStringMap(it) } ?: "null"),
        "frames" to metadata.frames.joinToString(", ", "[", "]") { jsonString(it) },
        "rejected" to jsonStringMap(metadata.rejected),
        "coverageFile" to (metadata.coverageFile?.let { jsonString(it) } ?: "null"),
        "exposures" to (metadata.exposures?.joinToString(", ", "[", "]") { it?.toString() ?: "null" } ?: "null"),
        "observationTimes" to (metadata.observationTimes?.joinToString(", ", "[", "]") { time -> time?.let { jsonString(it) } ?: "null" } ?: "null"),
    )
    file.writeText(fields.joinToString(",\n", "{\n", "\n}\n") { (key, value) -> "  ${jsonString(key)}: $value" })
}

fun readStackedMetadata(file: File): StackedMetadata {
    val root = file.inputStream().use { Yaml().load<Any?>(it) } as? Map<*, *>
        ?: error("The stacked metadata ${file.name} is not a JSON object")

    fun text(key: String): String = root[key]?.toString() ?: error("The stacked metadata ${file.name} has no '$key'")
    fun number(key: String): Number = root[key] as? Number ?: error("The stacked metadata ${file.name} has no number '$key'")
    fun stringMap(value: Any?): Map<String, String>? =
        (value as? Map<*, *>)?.entries?.associate { it.key.toString() to (it.value?.toString() ?: "") }

    val version = number("version").toInt()
    check(version <= StackedMetadata.CURRENT_VERSION) {
        "The stacked metadata ${file.name} has version $version, this program only understands up to ${StackedMetadata.CURRENT_VERSION}"
    }

    val crop = (root["autoCrop"] as? Map<*, *>)?.let {
        CropRectangle((it["x"] as Number).toInt(), (it["y"] as Number).toInt(), (it["width"] as Number).toInt(), (it["height"] as Number).toInt())
    }
    return StackedMetadata(
        version = version,
        stackedFile = text("stackedFile"),
        algorithm = text("algorithm"),
        stackedCount = number("stackedCount").toInt(),
        inputCount = number("inputCount").toInt(),
        tokens = stringMap(root["tokens"]) ?: emptyMap(),
        referenceWidth = number("referenceWidth").toInt(),
        referenceHeight = number("referenceHeight").toInt(),
        autoCrop = crop,
        minCoverage = (root["minCoverage"] as? Number)?.toDouble(),
        wcs = stringMap(root["wcs"]),
        frames = (root["frames"] as? List<*>)?.map { it.toString() } ?: emptyList(),
        rejected = stringMap(root["rejected"]) ?: emptyMap(),
        coverageFile = root["coverageFile"] as? String,
        exposures = (root["exposures"] as? List<*>)?.map { (it as? Number)?.toDouble() },
        observationTimes = (root["observationTimes"] as? List<*>)?.map { it?.toString() },
    )
}

/**
 * Finds the metadata of the stacked image to start from.
 *
 * With [requested] null the directory must contain exactly one metadata file. [requested] is the name of the stacked image,
 * of its metadata file, or the name without extension.
 */
fun findStackedMetadataFile(stackedDirectory: File, requested: String?): File {
    check(stackedDirectory.isDirectory) {
        "No stacked result found: the directory ${stackedDirectory.path} does not exist. Run `process` once to create it."
    }
    val available = (stackedDirectory.listFiles() ?: emptyArray()).filter { it.isFile && it.extension == "json" }.sortedBy { it.name }

    if (requested != null) {
        val name = File(requested).name
        val candidates = if (name.endsWith(".json")) {
            listOf(name)
        } else {
            listOf("$name.json", "${name.substringBeforeLast('.')}.json")
        }
        return candidates.map { stackedDirectory.resolve(it) }.firstOrNull { it.isFile }
            ?: error("No stacked metadata for '$requested' in ${stackedDirectory.path}, available: ${available.joinToString { it.nameWithoutExtension }.ifEmpty { "none" }}")
    }

    if (available.isEmpty()) {
        val hasImages = (stackedDirectory.listFiles() ?: emptyArray()).any { it.isFile && it.extension != "json" && it.name.contains("_stacked_") }
        error(
            if (hasImages) {
                "The stacked image in ${stackedDirectory.path} has no metadata file (.json). Run `process` once without --from-stacked to create it."
            } else {
                "No stacked result found in ${stackedDirectory.path}. Run `process` once to create it."
            }
        )
    }
    check(available.size == 1) {
        "Several stacked results in ${stackedDirectory.path}: ${available.joinToString { it.nameWithoutExtension }}. Name the one to use: process --from-stacked <name>"
    }
    return available.single()
}

/** Options of the `process` command. */
data class ProcessOptions(
    val fromStacked: Boolean = false,
    /** Name of the stacked image to start from, `null` to use the only one. */
    val stackedFile: String? = null,
    /** Gallery directory that overrides the global configuration, `null` to use the global configuration. */
    val gallery: String? = null,
)

/** Parses the arguments after `process`. Throws [IllegalArgumentException] for an unknown argument. */
fun parseProcessArgs(args: List<String>): ProcessOptions {
    var options = ProcessOptions()
    var index = 0
    while (index < args.size) {
        val arg = args[index]
        when {
            arg == "--from-stacked" -> {
                options = options.copy(fromStacked = true)
                val next = args.getOrNull(index + 1)
                if (next != null && !next.startsWith("--")) {
                    options = options.copy(stackedFile = next)
                    index++
                }
            }
            arg == "--gallery" -> {
                val next = args.getOrNull(index + 1)
                    ?: throw IllegalArgumentException("--gallery needs a directory")
                options = options.copy(gallery = next)
                index++
            }
            else -> throw IllegalArgumentException("Unknown process option: $arg")
        }
        index++
    }
    return options
}

private fun jsonString(value: String): String {
    val sb = StringBuilder("\"")
    for (c in value) {
        when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u%04x".format(c.code))
            else -> sb.append(c)
        }
    }
    return sb.append('"').toString()
}

private fun jsonStringMap(map: Map<String, String>): String =
    if (map.isEmpty()) "{}" else map.entries.joinToString(",\n", "{\n", "\n  }") { "    ${jsonString(it.key)}: ${jsonString(it.value)}" }
