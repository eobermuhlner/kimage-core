package ch.obermuhlner.kimage.astro.background

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/** The interpolated background of a few fix points must be smooth, without a seam between the fix points. */
class InterpolateSmoothnessTest {

    private val size = 1500
    private val distance = 100
    private val values = listOf(0.10, 0.20, 0.30, 0.40) // top left, top right, bottom left, bottom right

    private fun fourCornerBackground(power: Double): FloatMatrix {
        val points = listOf(
            PointXY(distance, distance),
            PointXY(size - distance, distance),
            PointXY(distance, size - distance),
            PointXY(size - distance, size - distance),
        )
        val fixPointValues = points.mapIndexed { index, point -> PointXYValue(point, values[index]) }
        return FloatMatrix(size, size).interpolate(fixPointValues, power) as FloatMatrix
    }

    @Test
    fun `four corner background has no step across the middle`() {
        val background = fourCornerBackground(1.5)

        for (line in listOf(size / 4, size / 2, size * 3 / 4)) {
            val row = (0 until size).map { background[line, it] }
            val column = (0 until size).map { background[it, line] }
            for (profile in listOf(row, column)) {
                val averageSlope = abs(profile.last() - profile.first()) / size
                val maxStep = profile.zipWithNext { a, b -> abs(b - a) }.max()
                assertTrue(maxStep < 3 * averageSlope, "step $maxStep is more than 3x the average slope $averageSlope")
            }
        }
    }

    @Test
    fun `background reproduces the value of each fix point`() {
        val background = fourCornerBackground(1.5)

        assertEquals(values[0], background[distance, distance], 1e-4)
        assertEquals(values[1], background[distance, size - distance], 1e-4)
        assertEquals(values[2], background[size - distance, distance], 1e-4)
        assertEquals(values[3], background[size - distance, size - distance], 1e-4)
    }
}
