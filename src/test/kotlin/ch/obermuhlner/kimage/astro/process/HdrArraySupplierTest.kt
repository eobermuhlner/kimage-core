package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.huge.HugeMultiDimensionalFloatArray
import ch.obermuhlner.kimage.core.huge.SimpleMultiDimensionalFloatArray
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The high dynamic range of a huge image (a mosaic) is combined in a file, not in the heap. */
class HdrArraySupplierTest {

    private val megabyte = 1024L * 1024

    @Test
    fun `a small array is kept in memory`() {
        val array = hdrArraySupplier(maxMemory = 1024 * megabyte)(4, 4, 100_000)

        assertTrue(array is SimpleMultiDimensionalFloatArray, array.javaClass.name)
    }

    @Test
    fun `an array that takes a large part of the heap is kept in a file`() {
        // 8 * 4 * 1,000,000 floats = 128 MB of 256 MB
        val array = hdrArraySupplier(maxMemory = 256 * megabyte)(8, 4, 1_000_000)

        assertTrue(array is HugeMultiDimensionalFloatArray, array.javaClass.name)
        array[7, 3, 999_999] = 0.5f
        assertEquals(0.5f, array[7, 3, 999_999])
    }
}
