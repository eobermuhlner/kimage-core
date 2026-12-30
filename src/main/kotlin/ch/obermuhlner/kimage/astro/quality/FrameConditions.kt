package ch.obermuhlner.kimage.astro.quality

import ch.obermuhlner.kimage.core.image.io.writeAtomically
import ch.obermuhlner.kimage.core.math.median
import java.io.File
import java.util.Locale

/**
 * The conditions of one input frame and what happened to it. Unknown values are `null`.
 *
 * @property quality measured on the frame before it was aligned, its background may already be normalized
 * @property skyBackground background of the calibrated frame, before it was normalized
 * @property transparency brightness of the stars relative to the reference frame
 * @property transparencyEstimated the frame has too few stars, the transparency comes from other frames
 * @property weight weight in the stack, `null` if the frame is not stacked
 * @property status `reference`, `aligned`, `rejected` (frame quality) or `failed` (could not be aligned)
 */
data class FrameConditions(
    val session: String?,
    val frame: String,
    val observationTime: String?,
    val quality: FrameQuality?,
    val skyBackground: Double?,
    val transparency: Double?,
    val transparencyEstimated: Boolean,
    val weight: Double?,
    val status: String,
    val reason: String = "",
) {
    val isUsed: Boolean get() = status == "reference" || status == "aligned"
}

private val columns = listOf(
    "session", "frame", "observationTime", "background", "noise", "fwhm", "roundness", "starCount", "snr", "transparency", "weight", "status", "reason",
)

private fun number(value: Double?, decimals: Int): String =
    if (value == null || !value.isFinite()) "" else String.format(Locale.ROOT, "%.${decimals}f", value)

/** Writes a table (tab separated) with one row for every frame. */
fun writeFrameConditions(file: File, conditions: List<FrameConditions>) {
    val rows = conditions.map {
        listOf(
            it.session.orEmpty(),
            it.frame,
            it.observationTime.orEmpty(),
            number(it.skyBackground, 6),
            number(it.quality?.noise, 6),
            number(it.quality?.fwhm, 2),
            number(it.quality?.roundness, 3),
            it.quality?.starCount?.toString().orEmpty(),
            number(it.quality?.snr, 1),
            number(it.transparency, 3) + if (it.transparencyEstimated) " (estimated)" else "",
            number(it.weight, 4),
            it.status,
            it.reason,
        ).map { value -> value.replace(Regex("[\t\r\n]+"), " ") }
    }
    writeAtomically(file) { it.writeText((listOf(columns) + rows).joinToString("") { row -> row.joinToString("\t") + "\n" }) }
}

/** One line for every session (or for all frames without sessions), in the order of the frames. */
fun formatSessionConditions(conditions: List<FrameConditions>): List<String> {
    val totalWeight = conditions.sumOf { it.weight ?: 0.0 }
    return conditions.groupBy { it.session }.map { (session, frames) ->
        val used = frames.filter { it.isUsed }
        val parts = mutableListOf(
            "${used.size} of ${frames.size} frames used",
            "${frames.count { it.status == "rejected" }} rejected",
            "${frames.count { it.status == "failed" }} not aligned",
        )
        if (used.any { it.transparency != null }) {
            val measured = used.filter { !it.transparencyEstimated }.mapNotNull { it.transparency }
            parts += "median transparency " + if (measured.isEmpty()) "not measurable" else number(measured.toDoubleArray().median(), 3)
        }
        if (totalWeight > 0.0) {
            parts += "${number(100.0 * frames.sumOf { it.weight ?: 0.0 } / totalWeight, 1)}% of the total weight"
        }
        (if (session == null) "All frames: " else "Session $session: ") + parts.joinToString(", ")
    }
}
