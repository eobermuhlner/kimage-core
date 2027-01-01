package ch.obermuhlner.kimage.core.image.whitebalance

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** White balance with a coverage mask: the empty area must not influence the gains. */
class WhitebalanceMaskTest {

    private val height = 80
    private val coveredWidth = 60
    private val fullWidth = 120
    private val channels = listOf(Channel.Red, Channel.Green, Channel.Blue)

    private fun value(channel: Channel, x: Int, y: Int): Double {
        val cast = when (channel) { Channel.Red -> 0.2; Channel.Green -> 0.1; else -> 0.05 }
        return cast + 0.0005 * ((x * 7 + y * 13) % 11)
    }

    private fun image(width: Int): Image = MatrixImage(width, height, channels) { channel, rows, cols ->
        FloatMatrix(rows, cols) { y, x -> if (x < coveredWidth) value(channel, x, y).toFloat() else 0f }
    }

    private fun mask(width: Int): Matrix = FloatMatrix(height, width) { _, x -> if (x < coveredWidth) 1f else 0f }

    private fun assertSameOnCovered(alone: Image, masked: Image) {
        for (channel in channels) for (y in 0 until height) for (x in 0 until coveredWidth) {
            assertEquals(alone[x, y, channel], masked[x, y, channel], 1e-9, "$channel at $x, $y")
        }
    }

    @Test
    fun `global gains of a masked image equal the gains of the sky alone`() {
        val alone = image(coveredWidth).apply { applyWhitebalanceGlobal() }
        val masked = image(fullWidth).apply { applyWhitebalanceGlobal(mask = mask(fullWidth)) }
        assertSameOnCovered(alone, masked)
    }

    @Test
    fun `local gains of a masked image equal the gains of the sky alone`() {
        val points = listOf(PointXY(10, 10), PointXY(30, 40), PointXY(50, 60), PointXY(80, 20), PointXY(100, 70))
        val alone = image(coveredWidth).apply { applyWhitebalanceLocal(points.filter { it.x < coveredWidth }, 3) }
        val masked = image(fullWidth).apply { applyWhitebalanceLocal(points, 3, mask(fullWidth)) }
        assertSameOnCovered(alone, masked)
    }

    @Test
    fun `global without mask is influenced by the empty area`() {
        val alone = image(coveredWidth).apply { applyWhitebalanceGlobal() }
        val unmasked = image(fullWidth).apply { applyWhitebalanceGlobal() }
        // documents the old behaviour that the mask avoids: the zeros of the empty area are part of the median
        val differs = channels.any { channel -> alone[10, 10, channel] != unmasked[10, 10, channel] }
        assertEquals(true, differs)
    }
}
