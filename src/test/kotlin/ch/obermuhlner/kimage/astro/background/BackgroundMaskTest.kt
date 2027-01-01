package ch.obermuhlner.kimage.astro.background

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/** Background removal with a coverage mask: the empty area must not influence the fit. */
class BackgroundMaskTest {

    private val height = 100
    private val coveredWidth = 100
    private val fullWidth = 200
    private val channels = listOf(Channel.Red, Channel.Green, Channel.Blue)

    private fun sky(channel: Channel, x: Int, y: Int): Double {
        val strength = when (channel) { Channel.Red -> 1.0; Channel.Green -> 0.7; else -> 0.4 }
        val u = x / 100.0
        val v = y / 100.0
        return 0.05 + strength * (0.2 * u + 0.1 * v * v - 0.08 * u * v)
    }

    /** Sky in the columns left of [coveredWidth], exactly 0 further right. */
    private fun image(width: Int): Image = MatrixImage(width, height, channels) { channel, rows, cols ->
        FloatMatrix(rows, cols) { y, x -> if (x < coveredWidth) sky(channel, x, y).toFloat() else 0f }
    }

    private fun mask(width: Int): Matrix = FloatMatrix(height, width) { _, x -> if (x < coveredWidth) 1f else 0f }

    private val coveredPoints = listOf(
        PointXY(10, 10), PointXY(50, 20), PointXY(90, 10), PointXY(20, 80), PointXY(60, 60), PointXY(90, 90), PointXY(94, 50),
    )
    private val holePoints = listOf(PointXY(110, 20), PointXY(150, 50), PointXY(190, 80), PointXY(120, 90))

    @Test
    fun `interpolate fix points in the uncovered area are dropped`() {
        val values = image(fullWidth).getFixPointValues(coveredPoints + holePoints, 5, mask(fullWidth))
        for (channel in channels) {
            assertEquals(coveredPoints, values[channel]!!.map { it.point }, "points of $channel")
        }
    }

    @Test
    fun `interpolate fix point values are measured on covered pixels only`() {
        val masked = image(fullWidth).getFixPointValues(coveredPoints + holePoints, 5, mask(fullWidth))
        val alone = image(coveredWidth).getFixPointValues(coveredPoints, 5)
        for (channel in channels) {
            assertEquals(alone[channel]!!.map { it.value }, masked[channel]!!.map { it.value }, "values of $channel")
        }
    }

    @Test
    fun `interpolate fix point at the edge of the covered area ignores the uncovered pixels`() {
        val values = image(fullWidth).getFixPointValues(listOf(PointXY(98, 50)), 5, mask(fullWidth))
        val covered = (45..55).flatMap { y -> (93..99).flatMap { x -> channels.map { sky(it, x, y).toFloat().toDouble() } } }.sorted()
        val expected = (covered[(covered.size - 1) / 2] + covered[covered.size / 2]) / 2
        assertEquals(expected, values[Channel.Red]!!.single().value, 1e-6)
    }

    @Test
    fun `interpolate without mask keeps all fix points`() {
        val values = image(fullWidth).getFixPointValues(coveredPoints + holePoints, 5)
        assertEquals(coveredPoints.size + holePoints.size, values[Channel.Red]!!.size)
    }

    @Test
    fun `interpolate background of a masked image equals the background of the sky alone`() {
        val masked = image(fullWidth).getFixPointValues(coveredPoints + holePoints, 5, mask(fullWidth))
        val alone = image(coveredWidth).getFixPointValues(coveredPoints, 5)
        val maskedBackground = image(fullWidth).interpolate(masked, power = 2.0)
        val aloneBackground = image(coveredWidth).interpolate(alone, power = 2.0)
        for (channel in channels) {
            for (y in 0 until height) for (x in 0 until coveredWidth) {
                assertEquals(aloneBackground[x, y, channel], maskedBackground[x, y, channel], 1e-6, "$channel at $x, $y")
            }
        }
    }

    @Test
    fun `polynomial background of a masked image is the sky`() {
        val input = image(fullWidth)
        val result = input.removePolynomialBackground(degree = 2, sampleGrid = 10, sampleRadius = 5, offset = 0.1, mask = mask(fullWidth))
        for (channel in channels) {
            for (y in 0 until height) for (x in 0 until coveredWidth) {
                val fitted = input[x, y, channel] - result[x, y, channel] + 0.1
                assertEquals(sky(channel, x, y), fitted, 0.001, "$channel at $x, $y")
            }
        }
    }

    @Test
    fun `polynomial background ignores sample points in the uncovered area`() {
        val points = coveredPoints + PointXY(30, 40) + PointXY(70, 30) + holePoints
        val masked = image(fullWidth).removePolynomialBackground(degree = 1, sampleRadius = 5, samplePoints = points, mask = mask(fullWidth))
        val alone = image(coveredWidth).removePolynomialBackground(degree = 1, sampleRadius = 5, samplePoints = points.filter { it.x < coveredWidth })
        // the coordinates are normalized by the image size, so compare the fitted background of a plane within tolerance
        for (channel in channels) {
            var maxDifference = 0.0
            for (y in 0 until height) for (x in 0 until coveredWidth) {
                val fittedMasked = image(fullWidth)[x, y, channel] - masked[x, y, channel]
                val fittedAlone = image(coveredWidth)[x, y, channel] - alone[x, y, channel]
                maxDifference = maxOf(maxDifference, abs(fittedMasked - fittedAlone))
            }
            assertTrue(maxDifference < 0.02, "$channel differs by $maxDifference")
        }
    }
}
