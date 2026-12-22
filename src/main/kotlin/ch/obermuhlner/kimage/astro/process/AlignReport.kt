package ch.obermuhlner.kimage.astro.process

import java.io.File
import java.util.Locale

/** Version of the alignment algorithm. Aligned frames of another version are aligned again. */
const val ALIGN_ALGORITHM_VERSION = 2

/** One line of `aligned/alignment-report.tsv`: what the alignment did with a frame. */
data class AlignReportRow(
    val frame: String,
    /** `reference`, `aligned`, `rejected` (poor match), `failed` (no transformation) or `skipped` (failed in an earlier run). */
    val status: String,
    val matched: Int? = null,
    val candidates: Int? = null,
    val fraction: Double? = null,
    val rotation: Double? = null,
    val scaleX: Double? = null,
    val scaleY: Double? = null,
    val translationX: Double? = null,
    val translationY: Double? = null,
    val reason: String = "",
)

private val alignReportColumns = listOf("frame", "status", "matched", "candidates", "fraction", "rotation", "scaleX", "scaleY", "translationX", "translationY", "reason")

private fun number(value: Double?, decimals: Int): String = value?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: ""

fun writeAlignReport(file: File, rows: List<AlignReportRow>) {
    file.parentFile?.mkdirs()
    val lines = rows.map { row ->
        listOf(
            row.frame, row.status, row.matched?.toString() ?: "", row.candidates?.toString() ?: "",
            number(row.fraction, 3), number(row.rotation, 4), number(row.scaleX, 5), number(row.scaleY, 5),
            number(row.translationX, 2), number(row.translationY, 2), row.reason.replace('\t', ' ').replace('\n', ' '),
        ).joinToString("\t")
    }
    file.writeText((listOf(alignReportColumns.joinToString("\t")) + lines).joinToString("\n", postfix = "\n"))
}

/** Reads a report written by [writeAlignReport], an empty map if there is none or it has another format. */
fun readAlignReport(file: File): Map<String, AlignReportRow> {
    if (!file.exists()) return emptyMap()
    val lines = file.readLines().filter { it.isNotBlank() }
    if (lines.firstOrNull()?.split("\t") != alignReportColumns) return emptyMap()
    return lines.drop(1).mapNotNull { line ->
        val c = line.split("\t")
        if (c.size < alignReportColumns.size) return@mapNotNull null
        AlignReportRow(
            frame = c[0], status = c[1], matched = c[2].toIntOrNull(), candidates = c[3].toIntOrNull(), fraction = c[4].toDoubleOrNull(),
            rotation = c[5].toDoubleOrNull(), scaleX = c[6].toDoubleOrNull(), scaleY = c[7].toDoubleOrNull(),
            translationX = c[8].toDoubleOrNull(), translationY = c[9].toDoubleOrNull(), reason = c[10],
        )
    }.associateBy { it.frame }
}
