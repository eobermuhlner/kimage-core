package ch.obermuhlner.kimage.core.image.values

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.Matrix
import ch.obermuhlner.kimage.core.matrix.values.values
import java.util.NoSuchElementException

fun Image.applyEach(func: (value: Double) -> Double) {
    for (channel in channels) {
        val m = this[channel]
        m.applyEach(func)
    }
}

fun Image.onEach(func: (value: Double) -> Double): Image {
    return MatrixImage(
        this.width,
        this.height,
        this.channels) { channel, _, _ ->
            val m = this[channel].copy()
            m.applyEach(func)
            m
        }
}

/**
 * Evenly spaced sample of at most [maxCount] values of the [channels], for statistics of images that are too large to be copied.
 *
 * All values are returned if there are no more than [maxCount]. The sample is deterministic.
 *
 * With a [mask] (same size as the image, covered if above 0.5) only covered pixels are sampled,
 * the sample is then evenly spaced over the covered pixels and the cap applies to them.
 */
fun Image.sampleValues(maxCount: Int, channels: List<Channel> = this.channels, mask: Matrix? = null): DoubleArray {
    if (mask != null) return sampleCoveredValues(maxCount, channels, mask)
    val total = channels.sumOf { this[it].size.toLong() }
    val stride = ((total + maxCount - 1) / maxCount).coerceAtLeast(1L).toInt()
    val result = DoubleArray(channels.sumOf { (this[it].size + stride - 1) / stride })
    var count = 0
    for (channel in channels) {
        val matrix = this[channel]
        var index = 0
        while (index < matrix.size) {
            result[count++] = matrix[index]
            index += stride
        }
    }
    return if (count == result.size) result else result.copyOf(count)
}

private fun Image.sampleCoveredValues(maxCount: Int, channels: List<Channel>, mask: Matrix): DoubleArray {
    var coveredCount = 0L
    for (index in 0 until mask.size) {
        if (mask[index] > COVERED_MASK_THRESHOLD) coveredCount++
    }
    val total = coveredCount * channels.size
    val stride = ((total + maxCount - 1) / maxCount).coerceAtLeast(1L)
    val result = DoubleArray(channels.size * ((coveredCount + stride - 1) / stride).toInt())
    var count = 0
    for (channel in channels) {
        val matrix = this[channel]
        var coveredIndex = 0L
        for (index in 0 until matrix.size) {
            if (mask[index] > COVERED_MASK_THRESHOLD) {
                if (coveredIndex % stride == 0L) result[count++] = matrix[index]
                coveredIndex++
            }
        }
    }
    return if (count == result.size) result else result.copyOf(count)
}

private const val COVERED_MASK_THRESHOLD = 0.5

fun Image.values(channels: List<Channel> = this.channels): Iterable<Double> =
    ImageValueIterable(this, channels)

private class CompositeIterator<T>(iterators: List<Iterator<T>>): Iterator<T> {
    val iterators = iterators.filter { it.hasNext() } .toMutableList()

    override fun hasNext(): Boolean = iterators.isNotEmpty()

    override fun next(): T {
        if (!hasNext()) {
            throw NoSuchElementException()
        }

        val element = iterators.first().next()

        if (!iterators.first().hasNext()) {
            iterators.removeFirst()
        }

        return element
    }
}

private class ImageValueIterable(private val image: Image, private val channels: List<Channel>) : Iterable<Double> {
    override fun iterator(): Iterator<Double> = CompositeIterator(channels.map { image[it].values().iterator() })
}
