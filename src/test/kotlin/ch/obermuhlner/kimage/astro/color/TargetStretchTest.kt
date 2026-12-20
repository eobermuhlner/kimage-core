package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class TargetStretchTest {

    /** Linear sky with noise and a bright object covering [brightFraction] of the image. */
    private fun sky(bright: Double, brightFraction: Double = 0.05): Image {
        val random = Random(1)
        val width = 200
        val height = 200
        return MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, _, _ ->
            DoubleMatrix(height, width) { row, _ ->
                val base = if (row < height * brightFraction) bright else 0.02
                base + (random.nextDouble() - 0.5) * 0.002
            }
        }
    }

    @Test
    fun `levels are the median and the highlight percentile`() {
        val levels = sky(0.5).levels()
        assertEquals(0.02, levels.background, 0.001)
        assertEquals(0.5, levels.highlight, 0.002)
    }

    @Test
    fun `background and highlights reach the targets`() {
        for (look in StretchLook.entries) {
            val result = sky(0.5).stretchToTarget(look.targetBackground, look.targetHighlight)
            val levels = result.image.levels()
            assertEquals(look.targetBackground, levels.background, 0.005, "$look background")
            assertEquals(look.targetHighlight, levels.highlight, 0.01, "$look highlight")
            assertTrue(result.asinhStrength > 0.0, "$look needs highlight compression")
        }
    }

    @Test
    fun `highlights are not compressed if they stay below the target`() {
        val result = sky(0.025).stretchToTarget(0.12, 0.85)

        assertEquals(0.0, result.asinhStrength)
        assertEquals(0.12, result.image.levels().background, 0.005)
        assertTrue(result.image.levels().highlight < 0.85)
    }

    @Test
    fun `faint detail is brighter than natural`() {
        assertTrue(StretchLook.FaintDetail.targetBackground > StretchLook.Natural.targetBackground)
        assertTrue(StretchLook.FaintDetail.targetHighlight > StretchLook.Natural.targetHighlight)
    }

    @Test
    fun `the order of pixel values is preserved and the input is not modified`() {
        val ramp = MatrixImage(1000, 1, listOf(Channel.Gray)) { _, _, _ -> DoubleMatrix(1, 1000) { _, col -> col / 999.0 } }
        val input = MatrixImage(ramp)

        val output = ramp.stretchToTarget(0.6, 0.9).image

        for (x in 0 until 1000) assertEquals(input[x, 0, Channel.Gray], ramp[x, 0, Channel.Gray], 1e-6)
        for (x in 1 until 1000) assertTrue(output[x, 0, Channel.Gray] >= output[x - 1, 0, Channel.Gray], "x=$x")
        assertEquals(1.0, output[999, 0, Channel.Gray], 1e-6)
    }

    @Test
    fun `a black image stays black`() {
        val black = MatrixImage(10, 10, listOf(Channel.Gray)) { _, _, _ -> DoubleMatrix(10, 10) { _, _ -> 0.0 } }

        assertEquals(0.0, black.stretchToTarget(0.12, 0.85).image[5, 5, Channel.Gray])
    }
}
