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
fun readFitsString(file: File, keyword: String): String? =
    readFitsHeader(file) { it.getStringValue(keyword)?.trim()?.ifEmpty { null } }

/**
 * Reads a number from the primary header of a FITS file (also `.gz`), without reading the image.
 *
 * @return `null` if the file is not a readable FITS file, or the [keyword] is missing or not a number
 */
fun readFitsDouble(file: File, keyword: String): Double? =
    readFitsHeader(file) { header -> header.getDoubleValue(keyword, Double.NaN).takeIf { !it.isNaN() } }

private fun <T> readFitsHeader(file: File, read: (Header) -> T?): T? {
    if (file.imageExtension != "fit" && file.imageExtension != "fits") return null
    return try {
        file.inputStream().use { input ->
            val stream = if (file.name.endsWith(".gz", ignoreCase = true)) GZIPInputStream(input) else input
            Header.readHeader(BufferedDataInputStream(stream))?.let(read)
        }
    } catch (_: Exception) {
        null
    }
}
