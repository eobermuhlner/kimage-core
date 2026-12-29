package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.measureStarColorSpread
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.imageExtension
import ch.obermuhlner.kimage.core.image.io.imageNameWithoutExtension
import nom.tam.fits.Fits
import nom.tam.fits.ImageHDU
import java.io.File

data class SmartInitDetection(
    val inputExtension: String,
    val inputDirectory: String,
    val debayerEnabled: Boolean,
    val bayerPattern: String,
    val biasDirectory: String,
    val darkDirectory: String,
    val flatDirectory: String,
    val darkflatDirectory: String,
    val targetName: String?,
    val lightFileCount: Int,
    val lightFileNames: List<String> = emptyList(),
    /** The stars of the first light frame look like they were recorded through a dual-band filter. */
    val dualBandLikely: Boolean = false,
)

private val KNOWN_IMAGE_EXTENSIONS = setOf("fit", "fits", "tif", "tiff", "jpg", "jpeg", "png", "cr2", "nef", "arw", "orf")
private val PRE_DEBAYERED_EXTENSIONS = setOf("tif", "tiff", "jpg", "jpeg", "png")
private val FITS_EXTENSIONS = setOf("fit", "fits")
private val LIGHT_SUBDIRECTORY_LOWER_NAMES = setOf("light", "lights")

private val BIAS_ALIASES = listOf("bias", "biases")
private val DARK_ALIASES = listOf("dark", "darks")
private val FLAT_ALIASES = listOf("flat", "flats")
private val DARKFLAT_ALIASES = listOf("darkflat", "darkflats", "dark_flat", "dark_flats")

/** Preferred image formats for light frames, when there are as many files of two formats. */
private val EXTENSION_PRIORITY = listOf("fit", "fits", "cr2", "nef", "arw", "orf", "tif", "tiff", "png", "jpg", "jpeg")

/** Thumbnails written by capture software next to the frames, like `Light_M42_0001_thn.jpg`. */
private fun isThumbnail(file: File) = file.imageNameWithoutExtension.endsWith("_thn", ignoreCase = true)

/** Only the files of the most frequent image format, so thumbnails and stray images are not mistaken for light frames. */
private fun File.imageFiles(): List<File> {
    val candidates = listFiles().orEmpty()
        .filter { it.isFile && it.imageExtension in KNOWN_IMAGE_EXTENSIONS && !isThumbnail(it) }
    val groups = candidates.groupBy { it.imageExtension }
    val best = groups.entries.sortedWith(
        compareByDescending<Map.Entry<String, List<File>>> { it.value.size }
            .thenBy { EXTENSION_PRIORITY.indexOf(it.key) }
    ).firstOrNull() ?: return emptyList()
    return best.value
}

internal fun detectLightFiles(workingDir: File): Pair<List<File>, String> {
    val rootFiles = workingDir.imageFiles()
    if (rootFiles.isNotEmpty()) return rootFiles to "."

    val lightSubdir = workingDir.listFiles().orEmpty()
        .firstOrNull { it.isDirectory && it.name.lowercase() in LIGHT_SUBDIRECTORY_LOWER_NAMES }
    if (lightSubdir != null) {
        val files = lightSubdir.imageFiles()
        if (files.isNotEmpty()) return files to lightSubdir.name
    }

    return emptyList<File>() to "."
}

/** How many directories above the working directory are searched for calibration directories. */
private const val CALIBRATION_PARENT_LEVELS = 2

/**
 * Name of the calibration directory with one of the [aliases] in the working directory or, if there is none,
 * in the nearest of its parent directories (`process` searches the parent directories as well, by name).
 */
internal fun findCalibrationDir(workingDir: File, aliases: List<String>): String? {
    val lowerAliases = aliases.map { it.lowercase() }.toSet()
    val directories = generateSequence(workingDir.absoluteFile.normalize()) { it.parentFile }.take(1 + CALIBRATION_PARENT_LEVELS)
    for (directory in directories) {
        val subdirectories = directory.listFiles()?.filter { it.isDirectory }.orEmpty()
        val match = subdirectories.firstOrNull { it.name in aliases }
            ?: subdirectories.firstOrNull { it.name.lowercase() in lowerAliases }
        if (match != null) return match.name
    }
    return null
}

data class FitsHeaderInfo(
    val bayerPattern: String?,
    val targetName: String?,
    val isPreDebayered: Boolean,
)

internal fun readFitsHeaderInfo(file: File): FitsHeaderInfo {
    return try {
        Fits(file).use { fits ->
            val hdu = fits.getHDU(0)
            if (hdu is ImageHDU) {
                val header = hdu.header
                val bayerPat = header.getStringValue("BAYERPAT")?.trim()?.uppercase()
                val target = (header.getStringValue("OBJECT") ?: header.getStringValue("TARGET"))
                    ?.trim()?.ifBlank { null }
                FitsHeaderInfo(bayerPat, target, isPreDebayered = hdu.axes.size == 3)
            } else {
                FitsHeaderInfo(null, null, false)
            }
        }
    } catch (_: Exception) {
        FitsHeaderInfo(null, null, false)
    }
}

fun detectSmartInitConfig(workingDir: File = File(".")): SmartInitDetection {
    val (lightFiles, inputDirectory) = detectLightFiles(workingDir)

    val inputExtension = lightFiles
        .groupBy { it.imageExtension }
        .maxByOrNull { it.value.size }?.key ?: "fit"

    val biasDirectory = findCalibrationDir(workingDir, BIAS_ALIASES) ?: "bias"
    val darkDirectory = findCalibrationDir(workingDir, DARK_ALIASES) ?: "dark"
    val flatDirectory = findCalibrationDir(workingDir, FLAT_ALIASES) ?: "flat"
    val darkflatDirectory = findCalibrationDir(workingDir, DARKFLAT_ALIASES) ?: "darkflat"

    var bayerPattern = "RGGB"
    var debayerEnabled = true
    var targetName: String? = null

    when (inputExtension.lowercase()) {
        in PRE_DEBAYERED_EXTENSIONS -> debayerEnabled = false
        in FITS_EXTENSIONS -> lightFiles.firstOrNull()?.let { sampleFile ->
            val info = readFitsHeaderInfo(sampleFile)
            if (info.bayerPattern != null) bayerPattern = info.bayerPattern
            if (info.isPreDebayered) debayerEnabled = false
            targetName = info.targetName
        }
    }

    return SmartInitDetection(
        inputExtension = inputExtension,
        inputDirectory = inputDirectory,
        debayerEnabled = debayerEnabled,
        bayerPattern = bayerPattern,
        biasDirectory = biasDirectory,
        darkDirectory = darkDirectory,
        flatDirectory = flatDirectory,
        darkflatDirectory = darkflatDirectory,
        targetName = targetName,
        lightFileCount = lightFiles.size,
        lightFileNames = lightFiles.map { it.imageNameWithoutExtension },
        dualBandLikely = lightFiles.minByOrNull { it.name }?.let { looksDualBand(it, debayerEnabled, bayerPattern) } ?: false,
    )
}

/**
 * Hint, never certain: `true` if the star colours of the light frame look like a dual-band (Ha/OIII) filter.
 * Any problem reading or analysing the frame gives `false`, so that `init` never fails because of it.
 */
internal fun looksDualBand(lightFile: File, debayerEnabled: Boolean, bayerPattern: String): Boolean {
    return try {
        var image = ImageReader.read(lightFile)
        if (debayerEnabled) image = image.debayer(BayerPattern.valueOf(bayerPattern))
        if (!image.channels.containsAll(listOf(Channel.Red, Channel.Green, Channel.Blue))) return false
        measureStarColorSpread(image).looksDualBand()
    } catch (_: Exception) {
        false
    }
}

fun generateSmartConfigText(detection: SmartInitDetection, templateText: String): String {
    var text = templateText

    // R3: debayer enabled/disabled
    if (!detection.debayerEnabled) {
        text = text.replace(
            "    enabled: true               # Convert Bayer pattern to RGB (disable if already RGB)",
            "    enabled: false              # Convert Bayer pattern to RGB (disable if already RGB)"
        )
    }

    // R3: Bayer pattern
    text = text.replace("bayerPattern: RGGB", "bayerPattern: ${detection.bayerPattern}")

    // R1: input extension
    text = text.replace("inputImageExtension: fit", "inputImageExtension: ${detection.inputExtension}")

    // R1: input directory (inject before inputImageExtension when lights are in a subdirectory)
    if (detection.inputDirectory != ".") {
        text = text.replace(
            "  inputImageExtension:",
            "  inputDirectory: ${detection.inputDirectory}\n  inputImageExtension:"
        )
    }

    // R2: inject calibrate section before the enhance section when any directory name differs from default
    val hasNonDefaultCalib = detection.biasDirectory != "bias" ||
        detection.darkDirectory != "dark" ||
        detection.flatDirectory != "flat" ||
        detection.darkflatDirectory != "darkflat"

    if (hasNonDefaultCalib) {
        val calibSection = buildString {
            appendLine("# Calibration Configuration - Directories detected during init")
            appendLine("calibrate:")
            appendLine("  biasDirectory: ${detection.biasDirectory}")
            appendLine("  darkDirectory: ${detection.darkDirectory}")
            appendLine("  flatDirectory: ${detection.flatDirectory}")
            appendLine("  darkflatDirectory: ${detection.darkflatDirectory}")
            appendLine()
        }
        text = text.replace("# Enhancement Pipeline", "${calibSection}# Enhancement Pipeline")
    }

    // R6: target name in annotation title
    if (detection.targetName != null) {
        text = text.replace("    title: \"{targetName}\"", "    title: \"${detection.targetName}\"")
    }

    return applyFilenameTokens(detection.lightFileNames, text)
}

/** ASIAIR names like `Light_M 42_180.0s_Bin1_533MC_gain100_20261217-002810_144deg_-10.0C_0001`. */
private val ASIAIR_FILE_NAME = Regex(
    """[^_]+_[^_]+_[\d.]+m?s_Bin\d+_[^_]+_gain\d+_\d{8}-\d{6}(_\d+deg)?_-?[\d.]+C_\d+"""
)

private val TOKENS_DISABLED = Regex("""(filenameTokens:[^\n]*\n\s*enabled:[ \t]*)false""")

private fun applyFilenameTokens(fileNames: List<String>, templateText: String): String {
    // templates that already enable tokens are left as they are
    if (!TOKENS_DISABLED.containsMatchIn(templateText)) return templateText

    val matches = fileNames.map { ASIAIR_FILE_NAME.matchEntire(it) }
    val rotations = matches.map { it?.groups?.get(1) != null }.distinct()
    if (fileNames.isNotEmpty() && matches.all { it != null } && rotations.size == 1) {
        var text = TOKENS_DISABLED.replace(templateText) { "${it.groupValues[1]}true" }
        if (rotations.single()) {
            text = text.replace(Regex("""\n([ \t]*)- dateTime[^\r\n]*""")) {
                "${it.value}${if ('\r' in text) "\r" else ""}\n${it.groupValues[1]}- rotation"
            }
        }
        return text
    }

    // without tokens the output name must only use values that are always known
    return templateText.replace(Regex("""outputName: "(\{targetName}[^"]*)"""")) {
        val branch = if ("{branchName}" in it.groupValues[1]) "_{branchName}" else ""
        "outputName: \"{firstInput}_{date}_{stackedCount}x_{calibration}$branch\""
    }
}

fun printDetectionSummary(detection: SmartInitDetection) {
    println("Smart init detected:")
    println("  Light frames : ${detection.lightFileCount} *.${detection.inputExtension} in '${detection.inputDirectory}'")
    println("  Debayer      : ${if (detection.debayerEnabled) "enabled (pattern: ${detection.bayerPattern})" else "disabled (already RGB/debayered)"}")
    println("  Calibration  : bias='${detection.biasDirectory}', dark='${detection.darkDirectory}', flat='${detection.flatDirectory}', darkflat='${detection.darkflatDirectory}'")
    if (detection.targetName != null) println("  Target       : ${detection.targetName}")
    if (detection.lightFileCount == 0) println("  WARNING: No light frames found. Please set inputImageExtension in the generated config.")
}
