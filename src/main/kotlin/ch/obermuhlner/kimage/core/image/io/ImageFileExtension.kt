package ch.obermuhlner.kimage.core.image.io

import java.io.File

/**
 * The image format extension in lower case, ignoring a trailing `.gz` compression suffix.
 *
 * `frame.fit.gz` has the image extension `fit`, `frame.tif` has `tif`.
 */
val File.imageExtension: String
    get() {
        val name = name.lowercase()
        val withoutGz = if (name.endsWith(".gz")) name.removeSuffix(".gz") else name
        return withoutGz.substringAfterLast('.', "")
    }

/**
 * The file name without the image extension and without a trailing `.gz`.
 *
 * `Light_001.fit.gz` becomes `Light_001`, like `Light_001.fit`.
 */
val File.imageNameWithoutExtension: String
    get() {
        val base = if (name.endsWith(".gz", ignoreCase = true)) name.dropLast(3) else name
        return base.substringBeforeLast('.', base)
    }
