package ch.obermuhlner.kimage.astro.annotate

import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.pow
import kotlin.math.roundToLong

/** Hours or degrees, minutes and seconds of [totalSeconds], rounded before splitting so that the seconds never show as 60. */
private fun sexagesimal(totalSeconds: Double, decimals: Int, units: List<String>, separator: String, wrapHours: Boolean): String {
    val factor = 10.0.pow(decimals).toLong()
    var ticks = (totalSeconds * factor).roundToLong()
    if (wrapHours) ticks = Math.floorMod(ticks, 24 * 3600 * factor)
    val seconds = ticks / factor
    val fraction = if (decimals > 0) String.format(Locale.ROOT, ".%0${decimals}d", ticks % factor) else ""
    return String.format(Locale.ROOT, "%02d%s%s%02d%s%s%02d%s%s",
        seconds / 3600, units[0], separator, seconds / 60 % 60, units[1], separator, seconds % 60, fraction, units[2])
}

/** Right ascension from seconds of time, for example `05h35m17.3s`. */
internal fun formatRaSeconds(seconds: Double, decimals: Int, separator: String = ""): String =
    sexagesimal(seconds, decimals, listOf("h", "m", "s"), separator, true)

/** Declination from arc seconds, for example `-05°23'28.1"`. */
internal fun formatDecSeconds(arcSeconds: Double, decimals: Int, separator: String = ""): String =
    (if (arcSeconds < 0.0) "-" else "+") + sexagesimal(arcSeconds.absoluteValue, decimals, listOf("°", "'", "\""), separator, false)

internal fun formatRa(degrees: Double, decimals: Int, separator: String = ""): String = formatRaSeconds(degrees * 240.0, decimals, separator)

internal fun formatDec(degrees: Double, decimals: Int, separator: String = ""): String = formatDecSeconds(degrees * 3600.0, decimals, separator)
