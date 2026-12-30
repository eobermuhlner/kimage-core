package ch.obermuhlner.kimage.astro.quality

import java.io.File

/**
 * A frame with its measured [quality], the [rejectReason] (`null` if the frame is accepted)
 * and the name of its [session] (`null` without sessions).
 */
data class FrameReviewEntry(val name: String, val quality: FrameQuality, val rejectReason: String?, val session: String? = null)

/**
 * Formats one line per frame, sorted by descending [FrameQuality.score], with the rating (pass or REJECTED and why).
 *
 * The score only measures star sharpness and roundness, therefore a frame rejected for clouds (low SNR or star count)
 * can have a good score.
 */
fun formatFrameRanking(entries: List<FrameReviewEntry>): List<String> {
    val sorted = entries.sortedByDescending { it.quality.score }
    val rankWidth = sorted.size.toString().length
    val nameWidth = sorted.maxOfOrNull { it.name.length } ?: 0
    val sessionWidth = sorted.maxOfOrNull { it.session?.length ?: 0 } ?: 0
    return sorted.mapIndexed { index, entry ->
        val q = entry.quality
        val rating = if (entry.rejectReason == null) "pass" else "REJECTED: ${entry.rejectReason}"
        val session = if (sessionWidth == 0) "" else "  session " + entry.session.orEmpty().padEnd(sessionWidth)
        String.format(
            "%${rankWidth}d. %-${nameWidth}s%s : score %.4f, FWHM %.2f px, roundness %.2f, %d stars, SNR %.1f  %s",
            index + 1, entry.name, session, q.score, q.fwhm, q.roundness, q.starCount, q.snr, rating
        )
    }
}

private fun previewFile(directory: File, name: String) = directory.resolve("${name}_preview.jpg")
private fun rejectedPreviewFile(directory: File, name: String) = directory.resolve("${name}_preview_REJECTED.jpg")

/** True if a preview of the frame exists, with or without the `_REJECTED` suffix. */
fun previewExists(directory: File, name: String): Boolean =
    previewFile(directory, name).exists() || rejectedPreviewFile(directory, name).exists()

/** Writes the preview of the frame with [write], replacing an earlier one with or without the `_REJECTED` suffix. */
fun replacePreview(directory: File, name: String, write: (File) -> Unit) {
    write(previewFile(directory, name))
    rejectedPreviewFile(directory, name).delete()
}

/**
 * Renames the preview images of the [names] so that the previews of the [rejected] frames end with `_REJECTED`
 * (`name_preview_REJECTED.jpg`) and all others are `name_preview.jpg`.
 * Missing previews are ignored.
 */
fun markRejectedPreviews(directory: File, names: Collection<String>, rejected: Set<String>) {
    for (name in names) {
        val normal = previewFile(directory, name)
        val marked = rejectedPreviewFile(directory, name)
        val (from, to) = if (name in rejected) normal to marked else marked to normal
        if (from.exists()) {
            to.delete()
            from.renameTo(to)
        }
    }
}
