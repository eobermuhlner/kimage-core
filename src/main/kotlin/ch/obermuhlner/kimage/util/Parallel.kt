package ch.obermuhlner.kimage.util

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** What limited the number of frames processed at the same time. */
enum class ThreadLimitReason {
    /** The number requested in the configuration (1 or more). */
    Requested,
    /** The number of processor cores (automatic). */
    Cores,
    /** The memory available to the program. */
    Memory,
}

/** The [threads] to use, the [reason] and the number [wanted] before the memory limit was applied. */
data class ThreadLimit(val threads: Int, val reason: ThreadLimitReason, val wanted: Int = threads)

/**
 * Calculates how many frames can be processed at the same time.
 *
 * @param requested 1 for sequential, 0 (or negative) for automatic from [cores], more for an explicit request
 * @param reservedBytes memory used by shared data (master frames, reference ...) and safety margin
 * @param bytesPerFrame estimated memory of one frame in flight, see [frameBytes]
 * @return at least 1 thread, even if not even one frame fits (it still runs alone)
 */
fun frameThreadLimit(requested: Int, cores: Int, maxMemoryBytes: Long, reservedBytes: Long, bytesPerFrame: Long): ThreadLimit {
    if (requested == 1) return ThreadLimit(1, ThreadLimitReason.Requested)

    val wanted = (if (requested > 1) requested else cores).coerceAtLeast(1)
    val wantedReason = if (requested > 1) ThreadLimitReason.Requested else ThreadLimitReason.Cores
    if (bytesPerFrame <= 0) return ThreadLimit(wanted, wantedReason)

    val available = maxMemoryBytes - reservedBytes
    val fitting = if (available <= 0) 1L else available / bytesPerFrame
    val memoryThreads = fitting.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
    return if (memoryThreads < wanted) {
        ThreadLimit(memoryThreads, ThreadLimitReason.Memory, wanted)
    } else {
        ThreadLimit(wanted, wantedReason)
    }
}

/** Estimated bytes of [copies] float copies of an image with [channels] channels. Does not overflow [Int]. */
fun frameBytes(width: Int, height: Int, channels: Int, copies: Int): Long =
    width.toLong() * height.toLong() * channels.toLong() * 4L * copies.toLong()

internal const val PARALLEL_WORKER_PREFIX = "kimage-frame-worker"

/**
 * Maps all items with [transform] on up to [threads] worker threads and returns the results in input order.
 *
 * - At most [threads] items are in flight, items are started in input order.
 * - With `threads <= 1` everything runs on the calling thread.
 * - On the first failure no new items are started; the exception of the lowest failed index is rethrown,
 *   the exceptions of other failed items are added as suppressed.
 */
fun <T, R> List<T>.parallelMapOrdered(threads: Int, transform: (index: Int, item: T) -> R): List<R> {
    if (threads <= 1 || size <= 1) {
        return mapIndexed { index, item -> transform(index, item) }
    }

    val items = this
    val results = arrayOfNulls<Any?>(size)
    val errors = arrayOfNulls<Throwable>(size)
    val next = AtomicInteger(0)
    val failed = java.util.concurrent.atomic.AtomicBoolean(false)

    val workerCount = minOf(threads, size)
    val counter = AtomicInteger(0)
    val executor = Executors.newFixedThreadPool(workerCount) { runnable ->
        Thread(runnable, "$PARALLEL_WORKER_PREFIX-${counter.incrementAndGet()}").also { it.isDaemon = true }
    }
    try {
        val futures = (0 until workerCount).map {
            executor.submit {
                while (!failed.get()) {
                    val index = next.getAndIncrement()
                    if (index >= items.size) break
                    try {
                        results[index] = transform(index, items[index])
                    } catch (e: Throwable) {
                        errors[index] = e
                        failed.set(true)
                    }
                }
            }
        }
        futures.forEach { it.get() }
    } finally {
        executor.shutdown()
        executor.awaitTermination(1, java.util.concurrent.TimeUnit.MINUTES)
    }

    val failures = errors.filterNotNull()
    if (failures.isNotEmpty()) {
        val first = failures.first()
        failures.drop(1).filter { it !== first }.forEach { first.addSuppressed(it) }
        throw first
    }
    @Suppress("UNCHECKED_CAST")
    return results.asList() as List<R>
}
