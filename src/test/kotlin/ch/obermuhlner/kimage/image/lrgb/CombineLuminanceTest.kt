package ch.obermuhlner.kimage.image.lrgb

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.lrgb.combineLuminance
import ch.obermuhlner.kimage.core.image.lrgb.matchDistribution
import ch.obermuhlner.kimage.core.image.lrgb.perceivedGray
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CombineLuminanceTest {

    private fun pixel(r: Double, g: Double, b: Double): Image = MatrixImage(matrix(r), matrix(g), matrix(b))
    private fun matrix(vararg values: Double): Matrix = DoubleMatrix(1, values.size) { _, col -> values[col] }
    private fun Image.rgb() = listOf(Channel.Red, Channel.Green, Channel.Blue).map { this[it][0, 0] }

    private fun hue(rgb: List<Double>): Double =
        java.awt.Color.RGBtoHSB((rgb[0] * 255).toInt(), (rgb[1] * 255).toInt(), (rgb[2] * 255).toInt(), null)[0].toDouble()

    @Test
    fun `the perceived gray of a neutral pixel is its value and red is darker than green`() {
        for (v in listOf(0.0, 0.01, 0.2, 0.7, 1.0)) assertEquals(v, pixel(v, v, v).perceivedGray()[0, 0], 1e-6)
        assertTrue(pixel(0.8, 0.0, 0.0).perceivedGray()[0, 0] < pixel(0.0, 0.8, 0.0).perceivedGray()[0, 0])
    }

    @Test
    fun `combining an image with its own luminance does not change it`() {
        for (rgb in listOf(listOf(0.5, 0.2, 0.3), listOf(1.0, 0.0, 0.0), listOf(0.0, 0.0, 1.0), listOf(0.0, 0.0, 0.0), listOf(1.0, 1.0, 1.0), listOf(0.001, 0.0005, 0.002))) {
            val image = pixel(rgb[0], rgb[1], rgb[2])
            val result = image.combineLuminance(image.perceivedGray()).rgb()
            for (i in 0..2) assertEquals(rgb[i], result[i], 1e-5, "$rgb")
        }
    }

    @Test
    fun `the result has the new luminance and keeps the hue`() {
        val image = pixel(0.5, 0.25, 0.3)
        for (target in listOf(0.15, 0.3, 0.6)) {
            val result = image.combineLuminance(matrix(target))
            assertEquals(target, result.perceivedGray()[0, 0], 1e-5)
            assertEquals(hue(image.rgb()), hue(result.rgb()), 0.03, "target $target")
        }
    }

    @Test
    fun `strong colors keep their luminance instead of being clipped`() {
        val result = pixel(0.9, 0.1, 0.1).combineLuminance(matrix(0.85), saturation = 1.5)
        assertEquals(0.85, result.perceivedGray()[0, 0], 1e-5)
        assertTrue(result.rgb().all { it in 0.0..1.0 })
        assertTrue(result.rgb()[0] > result.rgb()[1])
    }

    @Test
    fun `strength blends the lightness`() {
        val image = pixel(0.4, 0.4, 0.4)
        assertEquals(0.4, image.combineLuminance(matrix(0.8), strength = 0.0).rgb()[0], 1e-6)
        assertTrue(image.combineLuminance(matrix(0.8), strength = 0.5).rgb()[0] in 0.55..0.65)
        assertEquals(0.8, image.combineLuminance(matrix(0.8), strength = 1.0).rgb()[0], 1e-6)
    }

    @Test
    fun `saturation changes the color only`() {
        val image = pixel(0.5, 0.35, 0.4)
        val gray = image.perceivedGray()
        val muted = image.combineLuminance(gray, saturation = 0.0).rgb()
        assertEquals(muted[0], muted[2], 1e-4)
        val strong = image.combineLuminance(gray, saturation = 1.5)
        assertEquals(gray[0, 0], strong.perceivedGray()[0, 0], 1e-5)
        assertTrue(strong.rgb()[0] - strong.rgb()[1] > 0.18)
    }

    @Test
    fun `another size is refused`() {
        assertThrows(IllegalArgumentException::class.java) { pixel(0.5, 0.5, 0.5).combineLuminance(matrix(0.1, 0.2)) }
    }

    @Test
    fun `matchDistribution gives the values of the reference in the order of the source`() {
        val source = DoubleMatrix(100, 100) { row, col -> 0.01 + 0.0001 * ((row * 100 + col) * 37 % 10000) / 100.0 }
        val reference = DoubleMatrix(100, 100) { row, col -> Math.pow((row * 100 + col) / 10000.0, 2.0) }
        val matched = matchDistribution(source, reference)
        for (row in 0 until 100) for (col in 0 until 100) {
            val rank = (row * 100 + col) * 37 % 10000 / 10000.0
            assertEquals(rank * rank, matched[row, col], 2e-3)
        }
    }

    @Test
    fun `matchDistribution handles constant images and large areas with the same value`() {
        val reference = DoubleMatrix(10, 10) { row, col -> (row * 10 + col) / 99.0 }
        assertEquals(0.5, matchDistribution(DoubleMatrix(10, 10) { _, _ -> 0.3 }, reference)[3, 3], 0.02)
        val half = matchDistribution(DoubleMatrix(10, 10) { row, _ -> if (row < 5) 0.0 else 0.1 * row }, reference)
        assertEquals(half[0, 0], half[4, 9], 0.0)
        assertTrue(half[4, 9] < half[5, 0] && half[5, 0] < half[9, 9])
        assertEquals(1.0, half[9, 9], 0.06)
    }
}
