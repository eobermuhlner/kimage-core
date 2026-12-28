package ch.obermuhlner.kimage.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FrameThreadLimitTest {

    private val gb = 1024L * 1024 * 1024

    @Test
    fun `requested 1 gives 1`() {
        val limit = frameThreadLimit(1, 16, 64 * gb, 0, 100_000_000)
        assertEquals(1, limit.threads)
        assertEquals(ThreadLimitReason.Requested, limit.reason)
    }

    @Test
    fun `requested 0 uses the cores`() {
        val limit = frameThreadLimit(0, 16, 64 * gb, 0, 100_000_000)
        assertEquals(16, limit.threads)
        assertEquals(ThreadLimitReason.Cores, limit.reason)
    }

    @Test
    fun `request above cores is honoured`() {
        val limit = frameThreadLimit(32, 16, 64 * gb, 0, 100_000_000)
        assertEquals(32, limit.threads)
        assertEquals(ThreadLimitReason.Requested, limit.reason)
    }

    @Test
    fun `memory reduces the count`() {
        val limit = frameThreadLimit(0, 16, 1000, 200, 100)
        assertEquals(8, limit.threads)
        assertEquals(ThreadLimitReason.Memory, limit.reason)
        assertEquals(16, limit.wanted)
    }

    @Test
    fun `memory reduces an explicit request`() {
        val limit = frameThreadLimit(6, 16, 1000, 200, 200)
        assertEquals(4, limit.threads)
        assertEquals(ThreadLimitReason.Memory, limit.reason)
        assertEquals(6, limit.wanted)
    }

    @Test
    fun `memory smaller than one frame gives 1`() {
        val limit = frameThreadLimit(0, 16, 100, 0, 1000)
        assertEquals(1, limit.threads)
        assertEquals(ThreadLimitReason.Memory, limit.reason)
    }

    @Test
    fun `reserved larger than memory gives 1`() {
        assertEquals(1, frameThreadLimit(0, 16, 100, 500, 10).threads)
    }

    @Test
    fun `sequential request stays 1 even without memory`() {
        assertEquals(1, frameThreadLimit(1, 16, 10, 500, 1000).threads)
    }

    @Test
    fun `zero bytes per frame does not divide by zero`() {
        assertEquals(16, frameThreadLimit(0, 16, 1000, 0, 0).threads)
    }

    @Test
    fun `very large sizes do not overflow`() {
        val bytes = frameBytes(100_000, 100_000, 3, 16)
        assertEquals(100_000L * 100_000L * 3 * 4 * 16, bytes)
        assertEquals(1, frameThreadLimit(0, 16, Long.MAX_VALUE / 2, 0, bytes).threads.coerceAtMost(1))
        assertEquals(16, frameThreadLimit(0, 16, Long.MAX_VALUE, 0, 1).threads)
    }

    @Test
    fun `frameBytes of a colour frame`() {
        assertEquals(3008L * 3008 * 3 * 4 * 6, frameBytes(3008, 3008, 3, 6))
    }
}
