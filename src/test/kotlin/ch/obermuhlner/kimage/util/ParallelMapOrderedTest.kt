package ch.obermuhlner.kimage.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.concurrent.atomic.AtomicInteger

class ParallelMapOrderedTest {

    private fun workerThreads() = Thread.getAllStackTraces().keys.count { it.name.startsWith(PARALLEL_WORKER_PREFIX) && it.isAlive }

    @Test
    fun `results are in input order with inverted run times`() {
        val items = (0 until 8).toList()
        val result = items.parallelMapOrdered(4) { index, item ->
            Thread.sleep(((8 - index) * 20).toLong())
            item * 10
        }
        assertEquals(items.map { it * 10 }, result)
    }

    @Test
    fun `index is passed`() {
        val result = listOf("a", "b", "c").parallelMapOrdered(2) { index, item -> "$index$item" }
        assertEquals(listOf("0a", "1b", "2c"), result)
    }

    @Test
    fun `one thread runs on the calling thread`() {
        val caller = Thread.currentThread()
        val threads = listOf(1, 2, 3).parallelMapOrdered(1) { _, _ -> Thread.currentThread() }
        assertTrue(threads.all { it === caller })
    }

    @Test
    fun `empty list returns empty list`() {
        assertEquals(emptyList<Int>(), emptyList<Int>().parallelMapOrdered(4) { _, i -> i })
    }

    @Test
    fun `first exception is rethrown once and others are suppressed`() {
        val items = (0 until 4).toList()
        val barrier = java.util.concurrent.CyclicBarrier(4)
        val thrown = assertThrows<IllegalStateException> {
            items.parallelMapOrdered(4) { index, _ ->
                barrier.await()
                throw IllegalStateException("fail $index")
            }
        }
        assertEquals("fail 0", thrown.message)
        assertEquals(3, thrown.suppressed.size)
    }

    @Test
    fun `no new items are started after a failure`() {
        val started = AtomicInteger()
        assertThrows<IllegalStateException> {
            (0 until 100).toList().parallelMapOrdered(2) { index, _ ->
                started.incrementAndGet()
                if (index == 0) throw IllegalStateException("fail")
                Thread.sleep(50)
            }
        }
        assertTrue(started.get() < 10, "started ${started.get()}")
    }

    @Test
    fun `sequential failure stops immediately`() {
        val started = AtomicInteger()
        val e = assertThrows<IllegalArgumentException> {
            (0 until 10).toList().parallelMapOrdered(1) { index, _ ->
                started.incrementAndGet()
                if (index == 2) throw IllegalArgumentException("x")
            }
        }
        assertEquals(3, started.get())
        assertEquals(0, e.suppressed.size)
    }

    @Test
    fun `in flight never exceeds threads`() {
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        (0 until 20).toList().parallelMapOrdered(3) { _, _ ->
            val now = inFlight.incrementAndGet()
            maxInFlight.accumulateAndGet(now) { a, b -> maxOf(a, b) }
            Thread.sleep(20)
            inFlight.decrementAndGet()
        }
        assertTrue(maxInFlight.get() <= 3)
        assertTrue(maxInFlight.get() >= 2)
    }

    @Test
    fun `pool is shut down after success and failure`() {
        val before = workerThreads()
        (0 until 6).toList().parallelMapOrdered(3) { _, i -> i }
        assertThrows<RuntimeException> {
            (0 until 6).toList().parallelMapOrdered(3) { _, _ -> throw RuntimeException("x") }
        }
        assertEquals(before, workerThreads())
    }

    @Test
    fun `exception type is preserved and the same instance is not suppressed by itself`() {
        val original = java.io.IOException("io")
        val thrown = assertThrows<java.io.IOException> {
            listOf(1, 2).parallelMapOrdered(2) { _, _ -> throw original }
        }
        assertSame(original, thrown)
    }
}
