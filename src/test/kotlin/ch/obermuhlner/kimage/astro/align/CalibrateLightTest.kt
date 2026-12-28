package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CalibrateLightTest {

    private val eps = 1e-5

    @Test
    fun `vignette is divided after the black level is subtracted`() {
        val vignette = RadialVignette(0.5, 0.5, -0.2, 0.0)
        val light = MatrixImage(20, 20, Channel.Gray)
        light[Channel.Gray].applyEach { row, col, _ -> 0.1 + 0.4 * vignette.factor(col, row, 20, 20) }

        val result = calibrateLight(light, null, null, null, pedestal = 0.01, blackLevel = 0.1, vignette = vignette)

        assertUniform(0.41, result)
    }

    @Test
    fun `black level replaces a missing bias but not a real one`() {
        assertUniform(0.4, calibrateLight(uniform(0.5), bias = null, dark = null, flat = null, blackLevel = 0.1))
        assertUniform(0.45, calibrateLight(uniform(0.5), bias = uniform(0.05), dark = null, flat = null, blackLevel = 0.1))
        // the dark contains the black level, which must not be subtracted twice
        assertUniform(0.35, calibrateLight(uniform(0.5), bias = null, dark = uniform(0.15), flat = null, blackLevel = 0.1))
        assertUniform(0.3, calibrateLight(uniform(0.5), bias = null, dark = uniform(0.15), flat = null, darkScalingFactor = 2.0, blackLevel = 0.1))
    }

    @Test
    fun `master flat subtracts the black level if there is no darkflat and no bias`() {
        assertPixels(1.25, 0.75, prepareMasterFlat(twoPixels(0.6, 0.4), bias = null, darkflat = null, blackLevel = 0.1))
        assertPixels(1.25, 0.75, prepareMasterFlat(twoPixels(0.6, 0.4), bias = uniform(0.1, width = 2), darkflat = null, blackLevel = 0.3))
    }

    @Test
    fun `bias and dark do not subtract bias twice`() {
        // dark master contains bias (0.1) + dark current (0.05)
        val result = calibrateLight(uniform(0.5), bias = uniform(0.1), dark = uniform(0.15), flat = null)

        assertUniform(0.35, result)
    }

    @Test
    fun `dark scaling factor scales only the dark current when bias is present`() {
        val result = calibrateLight(uniform(0.5), bias = uniform(0.1), dark = uniform(0.15), flat = null, darkScalingFactor = 2.0)

        assertUniform(0.3, result)
    }

    @Test
    fun `dark without bias subtracts the full dark`() {
        val result = calibrateLight(uniform(0.5), bias = null, dark = uniform(0.15), flat = null)

        assertUniform(0.35, result)
    }

    @Test
    fun `bias only subtracts bias`() {
        val result = calibrateLight(uniform(0.5), bias = uniform(0.1), dark = null, flat = null)

        assertUniform(0.4, result)
    }

    @Test
    fun `calibrateLight does not modify input light`() {
        val light = uniform(0.5)
        calibrateLight(light, bias = uniform(0.1), dark = uniform(0.15), flat = prepareMasterFlat(twoPixels(0.6, 0.4), null, null))

        assertUniform(0.5, light)
    }

    @Test
    fun `master flat subtracts darkflat before normalizing`() {
        val result = prepareMasterFlat(twoPixels(0.6, 0.4), bias = null, darkflat = uniform(0.1, width = 2))

        // (0.5, 0.3) / mean 0.4
        assertPixels(1.25, 0.75, result)
    }

    @Test
    fun `master flat subtracts bias when no darkflat is available`() {
        val result = prepareMasterFlat(twoPixels(0.6, 0.4), bias = uniform(0.1, width = 2), darkflat = null)

        assertPixels(1.25, 0.75, result)
    }

    @Test
    fun `master flat prefers darkflat over bias because darkflat already contains bias`() {
        val result = prepareMasterFlat(twoPixels(0.6, 0.4), bias = uniform(0.05, width = 2), darkflat = uniform(0.1, width = 2))

        assertPixels(1.25, 0.75, result)
    }

    @Test
    fun `master flat without offsets is normalized to mean one`() {
        val result = prepareMasterFlat(twoPixels(0.6, 0.4), bias = null, darkflat = null)

        assertPixels(1.2, 0.8, result)
    }

    @Test
    fun `prepareMasterFlat does not modify input flat`() {
        val flat = twoPixels(0.6, 0.4)
        prepareMasterFlat(flat, bias = null, darkflat = uniform(0.1, width = 2))

        assertPixels(0.6, 0.4, flat)
    }

    @Test
    fun `full calibration recovers uniform signal from vignetted light`() {
        // true signal 0.4, vignetting (1.25, 0.75), bias 0.1, dark current 0.05
        val bias = uniform(0.1, width = 2)
        val dark = uniform(0.15, width = 2)
        val darkflat = uniform(0.1, width = 2)
        val rawFlat = twoPixels(0.6, 0.4)
        val light = twoPixels(0.4 * 1.25 + 0.15, 0.4 * 0.75 + 0.15)

        val masterFlat = prepareMasterFlat(rawFlat, bias, darkflat)
        val result = calibrateLight(light, bias, dark, masterFlat)

        assertPixels(0.4, 0.4, result)
    }

    @Test
    fun `flat pixels that are zero or negative leave the light pixel undivided`() {
        val flat = twoPixels(1.0, 0.0)
        val result = calibrateLight(twoPixels(0.5, 0.3), bias = null, dark = null, flat = flat)

        assertPixels(0.5, 0.3, result)
        assertTrue(result[Channel.Green][0, 1].isFinite())
    }

    private fun uniform(value: Double, width: Int = 1, height: Int = 1): Image {
        return MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols ->
            FloatMatrix(rows, cols) { _, _ -> value.toFloat() }
        }
    }

    private fun twoPixels(left: Double, right: Double): Image {
        return MatrixImage(2, 1, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols ->
            FloatMatrix(rows, cols) { _, col -> (if (col == 0) left else right).toFloat() }
        }
    }

    private fun assertUniform(expected: Double, image: Image) {
        for (channel in image.channels) {
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    assertEquals(expected, image.getPixel(x, y, channel), eps, "$channel at ($x, $y)")
                }
            }
        }
    }

    private fun assertPixels(expectedLeft: Double, expectedRight: Double, image: Image) {
        for (channel in image.channels) {
            assertEquals(expectedLeft, image.getPixel(0, 0, channel), eps, "$channel left")
            assertEquals(expectedRight, image.getPixel(1, 0, channel), eps, "$channel right")
        }
    }
}
