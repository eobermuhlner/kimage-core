package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.LocalDate

class DateTokensTest {

    private val asiairName = "Light_M 42_180.0s_Bin1_533MC_gain100_20261217-002810_144deg_-10.0C_0001"

    @Test
    fun dateObsWithTime() {
        assertEquals("2026-12-17", parseObservationDate("2026-12-17T00:28:10.123", "x"))
    }

    @Test
    fun dateObsWithoutTime() {
        assertEquals("2026-12-17", parseObservationDate("2026-12-17", "x"))
    }

    @Test
    fun fallsBackToFileNameTimestamp() {
        assertEquals("2026-12-17", parseObservationDate(null, asiairName))
        assertEquals("2026-12-17", parseObservationDate("garbage", asiairName))
    }

    @Test
    fun dateObsWinsOverFileName() {
        assertEquals("2026-12-18", parseObservationDate("2026-12-18T01:00:00", asiairName))
    }

    @Test
    fun builtInPatternNina() {
        assertEquals("2026-12-17", parseObservationDate(null, "M42_2026-12-17_00-28-10_0001_300.00s"))
    }

    @Test
    fun builtInPatternIsoDateOnly() {
        assertEquals("2026-12-17", parseObservationDate(null, "M42_2026-12-17_light"))
    }

    @Test
    fun builtInPatternCompactDateOnly() {
        assertEquals("2026-12-17", parseObservationDate(null, "M42_20261217_light"))
    }

    @Test
    fun builtInPatternsRejectNonDates() {
        assertNull(parseObservationDate(null, "gain12345678"))      // year 1234
        assertNull(parseObservationDate(null, "M42_20261317_light")) // month 13
        assertNull(parseObservationDate(null, "x_123456789012_y"))   // longer digit run
    }

    @Test
    fun builtInPatternsSkipInvalidAndTakeNextValid() {
        assertEquals("2026-12-17", parseObservationDate(null, "x_20261317_20261217_y"))
    }

    @Test
    fun customPatternHasPriority() {
        assertEquals("2026-12-17", parseObservationDate(null, "M42_17.12.2026_x_2020-01-01", "dd.MM.yyyy"))
    }

    @Test
    fun customPatternWithTime() {
        assertEquals("2026-12-17", parseObservationDate(null, "cap_26121700-2026-12-17T00h28m10s", "yyyy-MM-dd'T'HH'h'mm'm'ss's'"))
    }

    @Test
    fun customPatternNotMatchingFallsBackToBuiltIn() {
        assertEquals("2026-12-17", parseObservationDate(null, asiairName, "dd.MM.yyyy"))
    }

    @Test
    fun customPatternWithoutDateFieldsIsRejected() {
        assertThrows<IllegalStateException> { parseObservationDate(null, "x", "HHmmss") }
        assertThrows<IllegalStateException> { parseObservationDate(null, "x", "yyyyMM") }
    }

    @Test
    fun noDateAvailable() {
        assertNull(parseObservationDate(null, "light_001"))
        assertNull(parseObservationDate("2026-13-45", "light_001"))
    }

    @Test
    fun detectedDateWinsOverConfiguredDate() {
        assertEquals("2026-12-17", resolveObservationDate("2026-12-17", "2020-01-01"))
    }

    @Test
    fun configuredDateIsLastFallback() {
        assertEquals("2020-01-01", resolveObservationDate(null, "2020-01-01"))
    }

    @Test
    fun noDateAtAll() {
        assertNull(resolveObservationDate(null, null))
        assertNull(resolveObservationDate(null, ""))
        assertNull(resolveObservationDate(null, "  "))
    }

    @Test
    fun invalidConfiguredDateIsRejected() {
        assertThrows<IllegalStateException> { resolveObservationDate(null, "17.12.2026") }
        assertThrows<IllegalStateException> { resolveObservationDate("2026-12-17", "2026-13-45") }
    }

    @Test
    fun formatDateDefaultsToNull() {
        assertNull(FormatConfig().date)
        assertNull(FormatConfig().dateFilenamePattern)
    }

    @Test
    fun processDateFormat() {
        assertEquals("2026-01-05", formatProcessDate(LocalDate.of(2026, 1, 5)))
    }
}
