package ch.obermuhlner.kimage.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class LogBufferedTest {

    @TempDir
    lateinit var tempDir: File

    private fun logLines(directory: File = tempDir): List<String> =
        directory.listFiles { f -> f.extension == "log" }!!.single().readLines().filter { it.isNotBlank() }

    /** Removes the timestamp prefix `yyyy-MM-dd HH:mm:ss.SSS `. */
    private fun messages(lines: List<String>) = lines.map { it.drop(24) }

    @Test
    fun `blocks of concurrent frames are not interleaved and start with the marker`() {
        val frames = listOf("frameA", "frameB", "frameC", "frameD")
        Log.withFile(tempDir) {
            val executor = Executors.newFixedThreadPool(frames.size)
            val barrier = CountDownLatch(frames.size)
            val futures = frames.map { name ->
                executor.submit {
                    Log.buffered(name) {
                        barrier.countDown()
                        barrier.await(5, TimeUnit.SECONDS)
                        repeat(20) { i ->
                            Log.info("$name line $i")
                            Thread.yield()
                        }
                    }
                }
            }
            futures.forEach { it.get() }
            executor.shutdown()
        }

        val lines = messages(logLines())
        // find blocks: marker followed by lines of that frame only
        for (name in frames) {
            val start = lines.indexOf("--- $name ---")
            assertTrue(start >= 0, "marker for $name missing in $lines")
            val block = lines.subList(start + 1, start + 21)
            assertEquals((0 until 20).map { "$name line $it" }, block)
        }
        assertEquals(frames.size * 21, lines.size)
    }

    @Test
    fun `lines from worker threads reach the log file opened by withFile`() {
        Log.withFile(tempDir) {
            val thread = Thread { Log.buffered("worker") { Log.info("from worker") } }
            thread.start()
            thread.join()
        }

        assertTrue(messages(logLines()).contains("from worker"))
    }

    @Test
    fun `a block ending by exception is still flushed`() {
        assertThrows<IllegalStateException> {
            Log.withFile(tempDir) {
                Log.buffered("broken") {
                    Log.info("before failure")
                    throw IllegalStateException("boom")
                }
            }
        }

        val lines = messages(logLines())
        val marker = lines.indexOf("--- broken ---")
        assertTrue(marker >= 0, lines.toString())
        assertEquals("before failure", lines[marker + 1])
    }

    @Test
    fun `without buffering lines are written immediately and without marker`() {
        Log.withFile(tempDir) {
            Log.buffered("sequential", enabled = false) {
                Log.info("first")
                // visible in the file before the block ends
                assertTrue(messages(logLines()).contains("first"))
                Log.info("second")
            }
        }

        val lines = messages(logLines())
        assertFalse(lines.any { it.startsWith("---") }, lines.toString())
        assertEquals(listOf("first", "second"), lines)
    }

    @Test
    fun `timestamps are captured when the line is logged`() {
        val ticks = AtomicLong(0)
        val base = LocalDateTime.of(2026, 1, 1, 12, 0, 0)
        val clock = { base.plusSeconds(ticks.getAndIncrement()) }
        Log.withFile(tempDir, clock = clock) {
            Log.buffered("timed") {
                Log.info("one")
                Log.info("two")
                Log.info("three")
            }
        }

        val timestamps = logLines().filter { !it.contains("--- timed ---") }.map { it.take(23) }
        assertEquals(3, timestamps.size)
        assertEquals(3, timestamps.toSet().size, "each line must have its own timestamp: $timestamps")
        assertEquals(timestamps.sorted(), timestamps)
    }

    @Test
    fun `nested buffered blocks reuse the outer block`() {
        Log.withFile(tempDir) {
            Log.buffered("outer") {
                Log.info("a")
                Log.buffered("inner") { Log.info("b") }
                Log.info("c")
            }
        }

        assertEquals(listOf("--- outer ---", "a", "b", "c"), messages(logLines()))
    }
}
