package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.io.imageExtension
import ch.obermuhlner.kimage.core.image.io.imageNameWithoutExtension
import nom.tam.fits.Fits
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val dateObsRegex = Regex("""^(\d{4}-\d{2}-\d{2})""")

/** A regex with the year, month and day in its first three groups. */
private class DatePattern(val regex: Regex, val yearGroup: Int = 1, val monthGroup: Int = 2, val dayGroup: Int = 3)

/** The date patterns that are recognized in file names without configuration, the first valid match wins. */
private val builtInDatePatterns = listOf(
    // ASIAIR: 20261217-002810
    DatePattern(Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})-\d{6}(?!\d)""")),
    // NINA and others: 2026-12-17 (also 2026-12-17_00-28-10)
    DatePattern(Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")),
    // plain: 20261217
    DatePattern(Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})(?!\d)""")),
)

private fun validDate(year: Int, month: Int, day: Int): String? =
    if (year !in 1990..2100) null
    else try {
        LocalDate.of(year, month, day).format(DateTimeFormatter.ISO_LOCAL_DATE)
    } catch (e: Exception) {
        null
    }

/**
 * Converts a date pattern such as `yyyyMMdd-HHmmss` to a regex.
 *
 * `yyyy`, `MM` and `dd` are the date fields, every other letter (`H`, `m`, `s`, ...) matches a digit,
 * text in single quotes (`'T'`) and all other characters are literal. Throws [IllegalStateException]
 * if the pattern does not contain `yyyy`, `MM` and `dd` exactly once.
 */
private fun customDatePattern(pattern: String): DatePattern {
    val regex = StringBuilder("(?<!\\d)")
    val groups = mutableMapOf<Char, Int>()
    var groupCount = 0
    var i = 0
    while (i < pattern.length) {
        val c = pattern[i]
        when {
            c == '\'' -> {
                val end = pattern.indexOf('\'', i + 1)
                check(end >= 0) { "format.dateFilenamePattern '$pattern' has an unclosed quote" }
                regex.append(Regex.escape(if (end == i + 1) "'" else pattern.substring(i + 1, end)))
                i = end + 1
            }
            c.isLetter() -> {
                var n = 1
                while (i + n < pattern.length && pattern[i + n] == c) n++
                val expected = when (c) { 'y' -> 4; 'M', 'd' -> 2; else -> 0 }
                if (expected > 0) {
                    check(n == expected && c !in groups) {
                        "format.dateFilenamePattern '$pattern' must contain yyyy, MM and dd exactly once"
                    }
                    groups[c] = ++groupCount
                    regex.append("(\\d{$n})")
                } else {
                    regex.append("\\d{$n}")
                }
                i += n
            }
            else -> {
                regex.append(Regex.escape(c.toString()))
                i++
            }
        }
    }
    check(groups.size == 3) { "format.dateFilenamePattern '$pattern' must contain yyyy, MM and dd exactly once" }
    regex.append("(?!\\d)")
    return DatePattern(Regex(regex.toString()), groups.getValue('y'), groups.getValue('M'), groups.getValue('d'))
}

private fun findDate(pattern: DatePattern, text: String): String? =
    pattern.regex.findAll(text).firstNotNullOfOrNull {
        validDate(
            it.groupValues[pattern.yearGroup].toInt(),
            it.groupValues[pattern.monthGroup].toInt(),
            it.groupValues[pattern.dayGroup].toInt(),
        )
    }

/**
 * Returns the observation date as `yyyy-MM-dd`, from the FITS `DATE-OBS` value
 * or else from a date in the [fileName]: the user [filenamePattern] (`format.dateFilenamePattern`) first,
 * then the built-in patterns (ASIAIR `yyyyMMdd-HHmmss`, `yyyy-MM-dd`, `yyyyMMdd`).
 * Returns `null` if nothing is usable.
 */
internal fun parseObservationDate(dateObs: String?, fileName: String, filenamePattern: String? = null): String? {
    // validate the configured pattern even if the header has a date, so a typo is found at once
    val custom = filenamePattern?.trim()?.ifEmpty { null }?.let { customDatePattern(it) }

    dateObsRegex.find(dateObs?.trim() ?: "")?.groupValues?.get(1)?.let { text ->
        val (y, m, d) = text.split("-").map { it.toInt() }
        validDate(y, m, d)?.let { return it }
    }
    return (listOfNotNull(custom) + builtInDatePatterns).firstNotNullOfOrNull { findDate(it, fileName) }
}

/**
 * Returns the [detected] observation date, or else the explicitly [configured] date (`format.date`),
 * `null` if there is neither. Throws [IllegalStateException] if the configured date is not a valid `yyyy-MM-dd`.
 */
internal fun resolveObservationDate(detected: String?, configured: String?): String? {
    val text = configured?.trim()?.ifEmpty { null }
    if (text != null) {
        val valid = Regex("""(\d{4})-(\d{2})-(\d{2})""").matchEntire(text)?.destructured?.let { (y, m, d) ->
            validDate(y.toInt(), m.toInt(), d.toInt())
        }
        check(valid != null) { "format.date must be a date like 2026-12-17 (yyyy-MM-dd), but is '$configured'" }
    }
    return detected ?: text
}

internal fun formatProcessDate(date: LocalDate = LocalDate.now()): String =
    date.format(DateTimeFormatter.ISO_LOCAL_DATE)

/** Returns the observation date of an input frame as `yyyy-MM-dd`, `null` if it cannot be determined. */
internal fun observationDateOf(file: File, filenamePattern: String? = null): String? {
    val dateObs = try {
        if (file.imageExtension in setOf("fit", "fits")) {
            Fits(file).use { it.getHDU(0).header.getStringValue("DATE-OBS") }
        } else null
    } catch (e: Exception) {
        null
    }
    return parseObservationDate(dateObs, file.imageNameWithoutExtension, filenamePattern)
}
