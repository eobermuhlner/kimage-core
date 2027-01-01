package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.formatDecSeconds
import ch.obermuhlner.kimage.astro.annotate.formatRaSeconds
import ch.obermuhlner.kimage.core.image.io.imageNameWithoutExtension
import ch.obermuhlner.kimage.core.image.io.readFitsDouble
import ch.obermuhlner.kimage.core.image.io.readFitsString
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToLong

private val exposureRegex = Regex("""(?<![A-Za-z0-9.])(\d+(?:\.\d+)?)(ms|s)(?![A-Za-z0-9])""")

/** The time in a `DATE-OBS` value, after the date. */
private val headerTimeRegex = Regex("""^\d{4}-\d{2}-\d{2}T(\d{2}):(\d{2}):(\d{2})""")

/** Date and time in file names: `20261217-002810` (ASIAIR), `2026-12-17_00-28-10` (NINA and others). */
private val fileNameTimeRegexes = listOf(
    Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})(?!\d)"""),
    Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})[_T ](\d{2})[-:](\d{2})[-:](\d{2})(?!\d)"""),
)

/** Frames that are further apart belong to different nights. */
private val nightGap: Duration = Duration.ofHours(6)

/** Up to this number of different exposure times every one of them is listed in the `{integration}` token. */
private const val MAX_LISTED_EXPOSURES = 2

/** The exposure time in seconds from a file name part like `180.0s` or `500ms`, the last one if there are several. */
internal fun parseExposure(fileName: String): Double? = exposureRegex.findAll(fileName).lastOrNull()?.let {
    val value = it.groupValues[1].toDouble()
    if (it.groupValues[2] == "ms") value / 1000.0 else value
}?.takeIf { it > 0.0 }

/** The exposure time in seconds from the FITS `EXPTIME` or `EXPOSURE`, or else from the file name; `null` if it is not known. */
internal fun exposureOf(file: File): Double? =
    listOf("EXPTIME", "EXPOSURE").firstNotNullOfOrNull { key -> readFitsDouble(file, key)?.takeIf { it.isFinite() && it > 0.0 } }
        ?: parseExposure(file.imageNameWithoutExtension)

private fun withTime(date: String, hour: String, minute: String, second: String): String =
    "${date}T$hour:$minute:$second".takeIf { runCatching { LocalDateTime.parse(it) }.isSuccess } ?: date

private fun observationTimeInFileName(fileName: String, filenamePattern: String?): String? {
    val date = parseObservationDate(null, fileName, filenamePattern) ?: return null
    val (hour, minute, second) = fileNameTimeRegexes.asSequence().flatMap { it.findAll(fileName) }
        .map { it.groupValues }
        .firstOrNull { "${it[1]}-${it[2]}-${it[3]}" == date }
        ?.drop(4) ?: return date
    return withTime(date, hour, minute, second)
}

/**
 * The start of the observation as `yyyy-MM-ddTHH:mm:ss`, or only the date `yyyy-MM-dd` if the time is not known.
 *
 * Uses the same sources as the `{date}` token: FITS `DATE-OBS`, the file name, [configuredDate].
 */
internal fun observationTimeOf(file: File, filenamePattern: String? = null, configuredDate: String? = null): String? {
    val header = readFitsString(file, "DATE-OBS")
    val headerDate = parseObservationDate(header, "")
    if (headerDate != null) {
        val (hour, minute, second) = headerTimeRegex.find(header!!)?.destructured ?: return headerDate
        return withTime(headerDate, hour, minute, second)
    }
    return resolveObservationDate(observationTimeInFileName(file.imageNameWithoutExtension, filenamePattern), configuredDate)
}

private fun plainNumber(value: Double, decimals: Int): String =
    BigDecimal(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/** A duration like `50s`, `10m`, `10m05s` or `3h24m` (rounded to minutes from one hour). */
internal fun formatDuration(seconds: Double): String {
    val wholeSeconds = seconds.roundToLong()
    if (wholeSeconds < 60) return plainNumber(seconds, 3) + "s"
    val (major, minor, units) = if (wholeSeconds < 3600) {
        Triple(wholeSeconds / 60, wholeSeconds % 60, "m" to "s")
    } else {
        val minutes = (seconds / 60.0).roundToLong()
        Triple(minutes / 60, minutes % 60, "h" to "m")
    }
    return "$major${units.first}" + if (minor == 0L) "" else String.format(Locale.ROOT, "%02d%s", minor, units.second)
}

/** The sum of the [exposures] of [count] frames in seconds, `null` if the exposure time of any frame is not known. */
internal fun totalExposure(count: Int, exposures: List<Double?>): Double? {
    val known = exposures.filterNotNull()
    return if (count > 0 && known.size == count && exposures.size == count) known.sum() else null
}

/**
 * The exposures of a stack: `10x60s = 10m`, `104x60s + 2x120s = 1h48m`, `708x = 22h53m` for more than two different
 * exposure times, and only `31x` if the exposure time of any frame is not known.
 */
internal fun formatIntegration(count: Int, exposures: List<Double?>): String {
    val total = totalExposure(count, exposures) ?: return "${count}x"
    val groups = exposures.filterNotNull().groupingBy { plainNumber(it, 6) }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.toDouble() })
    val frames = if (groups.size <= MAX_LISTED_EXPOSURES) groups.joinToString(" + ") { "${it.value}x${it.key}s" } else "${count}x"
    return "$frames = ${formatDuration(total)}"
}

/**
 * The first and the last night of the [observationTimes] as `yyyy-MM-dd - yyyy-MM-dd`, or one date for a single night.
 *
 * A night has the date of its first frame, like the `{date}` token, so that a night does not end at midnight.
 */
internal fun formatDateRange(observationTimes: List<String?>): String? {
    val times = observationTimes.filterNotNull().sorted()
    if (times.isEmpty()) return null
    val first = times.first().take(10)
    var last = times.last().take(10)
    if (times.all { it.length > 10 }) {
        val parsed = times.map { LocalDateTime.parse(it) }
        var nightStart = parsed.first()
        for ((previous, next) in parsed.zipWithNext()) {
            if (Duration.between(previous, next) > nightGap) nightStart = next
        }
        last = nightStart.toLocalDate().toString()
    }
    return if (first == last) first else "$first - $last"
}

/** The tokens that are calculated from all stacked frames. Unknown values are missing. */
internal fun frameTokens(count: Int, exposures: List<Double?>, observationTimes: List<String?>): Map<String, String> = buildMap {
    put(InfoTokens.integration.name, formatIntegration(count, exposures))
    totalExposure(count, exposures)?.let { put(InfoTokens.totalExposure.name, formatDuration(it)) }
    formatDateRange(observationTimes)?.let { put(InfoTokens.dateRange.name, it) }
}

/** The exposure times of the stacked frames, from the names of the frames if the metadata was written by an older version. */
internal fun StackedMetadata.frameExposures(): List<Double?> = exposures ?: frames.map { parseExposure(it) }

/** The observation times of the stacked frames, from the names of the frames if the metadata was written by an older version. */
internal fun StackedMetadata.frameObservationTimes(): List<String?> {
    observationTimes?.let { return it }
    val times = frames.map { observationTimeInFileName(it, null) }
    // names have the local time, but the date token can come from the header in UTC: keep both consistent
    val range = formatDateRange(times)
    val date = tokens[InfoTokens.date.name]?.takeIf { runCatching { LocalDate.parse(it) }.isSuccess } ?: return times
    return if (range == null || range.length == 10) listOf(date) else listOf(date, range.takeLast(10))
}

internal fun StackedMetadata.frameTokens(): Map<String, String> = frameTokens(stackedCount, frameExposures(), frameObservationTimes())

private val exposureTokenRegex = Regex("""(\d+(?:\.\d+)?)(ms|s)""")
private val temperatureTokenRegex = Regex("""(-?\d+(?:\.\d+)?)C""")
private val raTokenRegex = Regex("""(\d+)h (\d+)m (\d+)[.,](\d+)s""")
private val decTokenRegex = Regex("""([+-])(\d+)° (\d+)' (\d+)[.,](\d+)"""")

/** The [value] of a token as it is shown in an annotation. File names use the unchanged value. */
internal fun annotationTokenValue(name: String, value: String): String = when (name) {
    "exposureTime" -> exposureTokenRegex.matchEntire(value)?.destructured
        ?.let { (number, unit) -> plainNumber(number.toDouble(), 6) + unit }
    "temperature" -> temperatureTokenRegex.matchEntire(value)?.destructured
        ?.let { (number) -> "${number.toDouble().roundToLong()}°C" }
    InfoTokens.calibration.name -> value.split(",").joinToString(", ") { it.trim() }
    "ra" -> raTokenRegex.matchEntire(value)?.destructured
        ?.let { (h, m, s, fraction) -> formatRaSeconds(h.toInt() * 3600 + m.toInt() * 60 + "$s.$fraction".toDouble(), 0) }
    "dec" -> decTokenRegex.matchEntire(value)?.destructured?.let { (sign, d, m, s, fraction) ->
        val arcSeconds = d.toInt() * 3600 + m.toInt() * 60 + "$s.$fraction".toDouble()
        formatDecSeconds(if (sign == "-") -arcSeconds else arcSeconds, 0)
    }
    else -> null
} ?: value

/** `true` if an active annotation text contains the token [name]. */
internal fun AnnotateConfig.usesToken(name: String): Boolean {
    if (!enabled) return false
    val texts = mutableListOf<String>()
    if (decorate.enabled) texts += listOf(decorate.title, decorate.subtitle, decorate.text)
    if (draw.enabled) texts += draw.steps.mapNotNull { it.text?.text }
    return texts.any { "{$name}" in it }
}
