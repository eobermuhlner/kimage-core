package ch.obermuhlner.kimage.astro.quality

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.Locale

class FrameConditionsTest {

    @TempDir
    lateinit var tempDir: File

    private val quality = FrameQuality(starCount = 120, measuredStarCount = 80, fwhm = 3.256, roundness = 0.9123, background = 0.02, noise = 0.00123456, snr = 45.67)

    private fun used(session: String?, frame: String, transparency: Double?, weight: Double?, estimated: Boolean = false) =
        FrameConditions(session, frame, null, quality, 0.1, transparency, estimated, weight, "aligned")

    private fun lines(vararg conditions: FrameConditions): List<String> {
        val file = tempDir.resolve("frame-conditions.tsv")
        writeFrameConditions(file, conditions.toList())
        return file.readLines()
    }

    @Test
    fun `one line per frame, unknown values are empty`() {
        val locale = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val lines = lines(
                FrameConditions("night1", "night1_a", "2026-12-01T21:14:05", quality, 0.0812345, 0.6944, false, 0.48218, "aligned"),
                FrameConditions("night1", "night1_b", null, quality.copy(measuredStarCount = 0, fwhm = Double.NaN, roundness = Double.NaN, snr = Double.NaN), 0.08, 0.5, true, 0.2, "aligned"),
                FrameConditions(null, "c", null, null, null, null, false, null, "failed", "no\ttransformation\nfound"),
            )

            assertEquals(
                listOf(
                    "session\tframe\tobservationTime\tbackground\tnoise\tfwhm\troundness\tstarCount\tsnr\ttransparency\tweight\tstatus\treason",
                    "night1\tnight1_a\t2026-12-01T21:14:05\t0.081235\t0.001235\t3.26\t0.912\t120\t45.7\t0.694\t0.4822\taligned\t",
                    "night1\tnight1_b\t\t0.080000\t0.001235\t\t\t120\t\t0.500 (estimated)\t0.2000\taligned\t",
                    "\tc\t\t\t\t\t\t\t\t\t\tfailed\tno transformation found",
                ),
                lines,
            )
        } finally {
            Locale.setDefault(locale)
        }
    }

    @Test
    fun `summary of every session`() {
        val rejected = FrameConditions("n1", "n1_4", null, quality, 0.1, null, false, null, "rejected", "clouds")
        val failed = FrameConditions("n2", "n2_3", null, quality, 0.1, null, false, null, "failed", "no transformation found")

        assertEquals(
            listOf(
                "Session n1: 3 of 4 frames used, 1 rejected, 0 not aligned, median transparency 0.900, 75.0% of the total weight",
                "Session n2: 2 of 3 frames used, 0 rejected, 1 not aligned, median transparency 0.500, 25.0% of the total weight",
            ),
            formatSessionConditions(listOf(
                used("n1", "n1_1", 1.0, 1.5), used("n1", "n1_2", 0.9, 1.5), used("n1", "n1_3", 0.8, 0.75), rejected,
                used("n2", "n2_1", 0.4, 0.5), used("n2", "n2_2", 0.6, 0.75), failed,
            )),
        )
    }

    @Test
    fun `estimated transparencies are not part of the median`() {
        assertEquals(
            listOf(
                "Session n1: 2 of 2 frames used, 0 rejected, 0 not aligned, median transparency 0.800, 100.0% of the total weight",
                "Session n2: 1 of 1 frames used, 0 rejected, 0 not aligned, median transparency not measurable, 0.0% of the total weight",
            ),
            formatSessionConditions(listOf(used("n1", "a", 0.8, 1.0), used("n1", "b", 0.2, 1.0, estimated = true), used("n2", "c", 1.0, 0.0, estimated = true))),
        )
    }

    @Test
    fun `without sessions, transparency and stack`() {
        assertEquals(
            listOf("All frames: 2 of 2 frames used, 0 rejected, 0 not aligned"),
            formatSessionConditions(listOf(used(null, "a", null, null), used(null, "b", null, null))),
        )
    }
}
