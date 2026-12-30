package ch.obermuhlner.kimage.core.image.io

import nom.tam.fits.Header
import nom.tam.util.BufferedDataInputStream
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * Reads a text value from the primary header of a FITS file (also `.gz`), without reading the image.
 *
 * @return `null` if the file is not a readable FITS file, or the [keyword] is missing or blank
 */
fun readFitsString(file: File, keyword: String): String? {
    if (file.imageExtension != "fit" && file.imageExtension != "fits") return null
    return try {
        file.inputStream().use { input ->
            val stream = if (file.name.endsWith(".gz", ignoreCase = true)) GZIPInputStream(input) else input
            Header.readHeader(BufferedDataInputStream(stream))?.getStringValue(keyword)?.trim()?.ifEmpty { null }
        }
    } catch (_: Exception) {
        null
    }
}
