package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.util.Log
import java.io.File
import java.util.Locale

/** One line of `stacked/mosaic-report.tsv`: where a panel was placed and how well its overlaps match. */
data class MosaicReportRow(
    val panel: String,
    /** `placed` or `skipped` (could not be placed). */
    val status: String,
    /** `PlateSolver` or `Header`. */
    val source: String = "",
    /** `Normal` or `Lower` (WCS from the header only). */
    val confidence: String = "",
    /** Canvas position of the panel pixel (0, 0). */
    val offsetX: Double? = null,
    val offsetY: Double? = null,
    /** Arcseconds per pixel of the panel. */
    val pixelScale: Double? = null,
    /** Root mean square difference to the neighbours in the overlaps after matching, in pixel values. */
    val residual: Double? = null,
    val reason: String = "",
)

private val mosaicReportColumns = listOf("panel", "status", "source", "confidence", "offsetX", "offsetY", "pixelScale", "residual", "reason")

private fun number(value: Double?, decimals: Int): String = value?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: ""

fun writeMosaicReport(file: File, rows: List<MosaicReportRow>) {
    file.parentFile?.mkdirs()
    val lines = rows.map { row ->
        listOf(
            row.panel, row.status, row.source, row.confidence,
            number(row.offsetX, 2), number(row.offsetY, 2), number(row.pixelScale, 4), number(row.residual, 6),
            row.reason.replace('\t', ' ').replace('\n', ' '),
        ).joinToString("\t")
    }
    file.writeText((listOf(mosaicReportColumns.joinToString("\t")) + lines).joinToString("\n", postfix = "\n"))
}

/** Reads a report written by [writeMosaicReport], an empty list if there is none or it has another format. */
fun readMosaicReport(file: File): List<MosaicReportRow> {
    if (!file.exists()) return emptyList()
    val lines = file.readLines().filter { it.isNotBlank() }
    if (lines.firstOrNull()?.split("\t") != mosaicReportColumns) return emptyList()
    return lines.drop(1).mapNotNull { line ->
        val c = line.split("\t")
        if (c.size < mosaicReportColumns.size) return@mapNotNull null
        MosaicReportRow(c[0], c[1], c[2], c[3], c[4].toDoubleOrNull(), c[5].toDoubleOrNull(), c[6].toDoubleOrNull(), c[7].toDoubleOrNull(), c[8])
    }
}

/** Logs a short summary of the report. */
fun logMosaicReport(rows: List<MosaicReportRow>) {
    val placed = rows.filter { it.status == "placed" }
    val lower = placed.filter { it.confidence == "Lower" }
    val skipped = rows.filter { it.status == "skipped" }
    Log.info("Mosaic report: ${placed.size} panels placed, ${lower.size} with lower confidence, ${skipped.size} skipped (see mosaic-report.tsv)")
    if (lower.isNotEmpty()) Log.warn("Mosaic panels placed with lower confidence (WCS from the header): ${lower.joinToString { it.panel }}")
    if (skipped.isNotEmpty()) Log.warn("Mosaic panels skipped: ${skipped.joinToString { "${it.panel} (${it.reason})" }}")
    val worst = placed.filter { it.residual != null }.maxByOrNull { it.residual!! }
    if (worst != null) Log.info("Largest overlap residual after matching: ${number(worst.residual, 6)} (panel ${worst.panel})")
}
