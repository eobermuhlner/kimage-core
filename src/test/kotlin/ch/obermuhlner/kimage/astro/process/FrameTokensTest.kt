package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class FrameTokensTest {

    @TempDir
    lateinit var directory: File

    private fun repeated(vararg groups: Pair<Int, Double?>): List<Double?> = groups.flatMap { (count, seconds) -> List(count) { seconds } }

    private fun writeFits(name: String, vararg cards: String): File {
        val header = listOf("SIMPLE  =                    T", "BITPIX  =                   16", "NAXIS   =                    0", *cards, "END")
        return directory.resolve(name).also { file ->
            file.writeBytes(header.joinToString("") { it.padEnd(80) }.padEnd(2880).toByteArray(Charsets.US_ASCII))
        }
    }

    @Test
    fun `durations are short and readable`() {
        assertEquals("0.5s", formatDuration(0.5))
        assertEquals("50s", formatDuration(50.0))
        assertEquals("1m", formatDuration(60.0))
        assertEquals("10m", formatDuration(600.0))
        assertEquals("10m05s", formatDuration(605.0))
        assertEquals("1h", formatDuration(3600.0))
        assertEquals("1h", formatDuration(3599.9))
        assertEquals("2h05m", formatDuration(7500.0))
        assertEquals("3h24m", formatDuration(12240.0))
        assertEquals("27h23m", formatDuration(98580.0))
    }

    @Test
    fun `integration of one exposure time`() {
        assertEquals("10x60s = 10m", formatIntegration(10, repeated(10 to 60.0)))
        assertEquals("68x180s = 3h24m", formatIntegration(68, repeated(68 to 180.0)))
        assertEquals("4x2.5s = 10s", formatIntegration(4, repeated(4 to 2.5)))
    }

    @Test
    fun `integration of two exposure times starts with the most frequent`() {
        assertEquals("104x60s + 2x120s = 1h48m", formatIntegration(106, repeated(2 to 120.0, 104 to 60.0)))
    }

    @Test
    fun `integration of many exposure times has only the count and the total`() {
        assertEquals("708x = 22h53m", formatIntegration(708, repeated(109 to 300.0, 99 to 120.0, 435 to 60.0, 65 to 180.0)))
    }

    @Test
    fun `integration without all exposure times has only the count`() {
        assertEquals("31x", formatIntegration(31, emptyList()))
        assertEquals("3x", formatIntegration(3, repeated(2 to 60.0, 1 to null)))
        assertNull(totalExposure(3, repeated(2 to 60.0, 1 to null)))
        assertNull(totalExposure(5, repeated(2 to 60.0)))
        assertEquals(120.0, totalExposure(2, repeated(2 to 60.0)))
    }

    @Test
    fun `exposure is parsed from the file name`() {
        assertEquals(180.0, parseExposure("Light_M 42_180.0s_Bin1_533MC_gain100_20261217-002810_144deg_-10.0C_0001"))
        assertEquals(0.5, parseExposure("Light_Moon_500.0ms_Bin1"))
        assertEquals(60.0, parseExposure("2024-08-05 M16 30s_Light_M16_60.0s_Bin1"), "the last one, a session name comes first")
        assertNull(parseExposure("IMG_1234"))
        assertNull(parseExposure("M16_stars_0001"))
    }

    @Test
    fun `exposure is read from the fits header before the file name`() {
        assertEquals(180.0, exposureOf(writeFits("a_60.0s_1.fit", "EXPTIME =                 180. / Exposure")))
        assertEquals(90.0, exposureOf(writeFits("b_60.0s_1.fit", "EXPOSURE=                   90")))
        assertEquals(60.0, exposureOf(writeFits("c_60.0s_1.fit")))
        assertEquals(60.0, exposureOf(writeFits("d_60.0s_1.fit", "EXPTIME =                  0.0")))
        assertNull(exposureOf(writeFits("e.fit")))
    }

    @Test
    fun `observation time is read from the header or else from the file name`() {
        assertEquals("2026-12-16T23:25:09", observationTimeOf(writeFits("Light_20200101-000000_1.fit", "DATE-OBS= '2026-12-16T23:25:09.857115'")))
        assertEquals("2026-12-16", observationTimeOf(writeFits("Light_20200101-000000_2.fit", "DATE-OBS= '2026-12-16'")))
        assertEquals("2026-12-17T00:28:10", observationTimeOf(writeFits("Light_20261217-002810_3.fit")))
        assertEquals("2026-12-17T00:28:10", observationTimeOf(writeFits("Light_2026-12-17_00-28-10_4.fit")))
        assertEquals("2026-12-17", observationTimeOf(writeFits("Light_20261217_5.fit")))
        assertEquals("2020-02-03", observationTimeOf(writeFits("plain.fit"), null, "2020-02-03"))
        assertNull(observationTimeOf(writeFits("none.fit")))
    }

    @Test
    fun `date range of one night is one date even after midnight`() {
        assertEquals("2026-12-16", formatDateRange(listOf("2026-12-16T23:25:09", "2026-12-17T02:00:00", "2026-12-17T05:10:00")))
        assertEquals("2026-12-16", formatDateRange(listOf("2026-12-16")))
        assertNull(formatDateRange(listOf(null)))
        assertNull(formatDateRange(emptyList()))
    }

    @Test
    fun `date range goes from the first to the last night`() {
        assertEquals(
            "2023-10-11 - 2025-09-18",
            formatDateRange(listOf("2025-09-18T22:00:00", "2025-09-19T02:30:00", "2023-10-11T20:00:00", "2023-10-12T01:00:00")),
        )
        assertEquals("2023-10-11 - 2023-10-13", formatDateRange(listOf("2023-10-11T20:00:00", "2023-10-13")))
    }

    @Test
    fun `annotations show tidy token values`() {
        assertEquals("300s", annotationTokenValue("exposureTime", "300.0s"))
        assertEquals("300s", annotationTokenValue("exposureTime", "300s"))
        assertEquals("2.5s", annotationTokenValue("exposureTime", "2.50s"))
        assertEquals("500ms", annotationTokenValue("exposureTime", "500.0ms"))
        assertEquals("unknown", annotationTokenValue("exposureTime", "unknown"))
        assertEquals("-10°C", annotationTokenValue("temperature", "-10.1C"))
        assertEquals("0°C", annotationTokenValue("temperature", "-0.1C"))
        assertEquals("bias, flat", annotationTokenValue("calibration", "bias,flat"))
        assertEquals("05h35m17s", annotationTokenValue("ra", "05h 35m 17.30s"))
        assertEquals("06h00m00s", annotationTokenValue("ra", "05h 59m 59,80s"))
        assertEquals("-05°23'28\"", annotationTokenValue("dec", "-05° 23' 28.10\""))
        assertEquals("gain100", annotationTokenValue("iso", "gain100"))
        assertEquals("M 42", annotationTokenValue("targetName", "M 42"))
    }

    @Test
    fun `metadata of an older version uses the names of the frames`() {
        val metadata = StackedMetadata(
            stackedFile = "s.tif", algorithm = "Average", stackedCount = 2, inputCount = 2, tokens = mapOf("date" to "2026-12-16"),
            referenceWidth = 1, referenceHeight = 1, autoCrop = null, minCoverage = null, wcs = null,
            frames = listOf("Light_M42_180.0s_20261217-002810_1", "Light_M42_180.0s_20261217-003112_2"), rejected = emptyMap(),
        )
        assertEquals(mapOf("integration" to "2x180s = 6m", "totalExposure" to "6m", "dateRange" to "2026-12-16"), metadata.frameTokens())
    }

    @Test
    fun `the annotation texts that need one exposure time are found`() {
        val config = AnnotateConfig(enabled = true)
        config.decorate.enabled = true
        config.decorate.subtitle = "{stackedCount}x{exposureTime}"
        assertEquals(true, config.usesToken("exposureTime"))
        config.decorate.subtitle = "{integration}"
        assertEquals(false, config.usesToken("exposureTime"))
    }
}
