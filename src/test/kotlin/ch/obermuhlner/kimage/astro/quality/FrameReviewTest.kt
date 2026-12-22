package ch.obermuhlner.kimage.astro.quality

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FrameReviewTest {

    private fun quality(fwhm: Double = 2.0, roundness: Double = 1.0, snr: Double = 10.0) =
        FrameQuality(
            starCount = 100,
            measuredStarCount = 50,
            fwhm = fwhm,
            roundness = roundness,
            background = 0.1,
            noise = 0.01,
            snr = snr,
        )

    @Test
    fun `ranking is sorted by descending score and shows rating`() {
        val lines = formatFrameRanking(
            listOf(
                FrameReviewEntry("a", quality(fwhm = 4.0), null),
                FrameReviewEntry("b", quality(fwhm = 2.0), null),
                FrameReviewEntry("c", quality(fwhm = 3.0, snr = 2.0), "SNR 2.0 < 50% of median SNR 10.0"),
            )
        )

        assertEquals(3, lines.size)
        assertTrue(lines[0].contains(" b "), lines[0])
        assertTrue(lines[1].contains(" c "), lines[1])
        assertTrue(lines[2].contains(" a "), lines[2])
        assertTrue(lines[0].contains("pass"), lines[0])
        assertFalse(lines[0].contains("REJECTED"), lines[0])
        assertTrue(lines[1].contains("REJECTED"), lines[1])
        assertTrue(lines[1].contains("SNR 2.0 < 50% of median SNR 10.0"), lines[1])
        assertTrue(lines[0].contains("score 0.5000"), lines[0])
    }

    @Test
    fun `ranking of no frames is empty`() {
        assertEquals(emptyList<String>(), formatFrameRanking(emptyList()))
    }

    @Test
    fun `rejected previews get the REJECTED suffix`(@TempDir dir: File) {
        dir.resolve("a_preview.jpg").writeText("a")
        dir.resolve("b_preview.jpg").writeText("b")

        markRejectedPreviews(dir, listOf("a", "b"), setOf("b"))

        assertTrue(dir.resolve("a_preview.jpg").exists())
        assertFalse(dir.resolve("b_preview.jpg").exists())
        assertEquals("b", dir.resolve("b_preview_REJECTED.jpg").readText())
    }

    @Test
    fun `previews that are no longer rejected lose the suffix`(@TempDir dir: File) {
        dir.resolve("a_preview_REJECTED.jpg").writeText("a")

        markRejectedPreviews(dir, listOf("a"), emptySet())

        assertEquals("a", dir.resolve("a_preview.jpg").readText())
        assertFalse(dir.resolve("a_preview_REJECTED.jpg").exists())
    }

    @Test
    fun `marking is idempotent and tolerates missing previews`(@TempDir dir: File) {
        dir.resolve("b_preview_REJECTED.jpg").writeText("b")

        markRejectedPreviews(dir, listOf("a", "b"), setOf("b"))
        markRejectedPreviews(dir, listOf("a", "b"), setOf("b"))

        assertEquals(listOf("b_preview_REJECTED.jpg"), dir.list()!!.toList())
    }

    @Test
    fun `existing preview is found with or without the suffix`(@TempDir dir: File) {
        assertFalse(previewExists(dir, "a"))
        dir.resolve("a_preview_REJECTED.jpg").writeText("a")
        assertTrue(previewExists(dir, "a"))
        dir.resolve("b_preview.jpg").writeText("b")
        assertTrue(previewExists(dir, "b"))
    }
}
