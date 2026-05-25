package ch.obermuhlner.kimage.image

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.remap.SignalSpec
import ch.obermuhlner.kimage.core.image.remap.SignalTransform
import ch.obermuhlner.kimage.core.image.remap.remapChannels
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class ImageChannelRemapTest : AbstractImageProcessingTest() {

    @Test
    fun `identity mapping produces pixel-identical output`() {
        val image = readTestImage()
        val result = image.remapChannels()
        assertReferenceImage("identity", result)
    }

    @Test
    fun `swap red and green channels`() {
        val image = readTestImage()
        val result = image.remapChannels(
            redFromRed = 0.0, redFromGreen = 1.0, redFromBlue = 0.0,
            greenFromRed = 1.0, greenFromGreen = 0.0, greenFromBlue = 0.0,
            blueFromRed = 0.0, blueFromGreen = 0.0, blueFromBlue = 1.0,
        )
        assertReferenceImage("swap_red_green", result)
    }

    @Test
    fun `map blue to both green and blue (Ha+Oiii)`() {
        val image = readTestImage()
        val result = image.remapChannels(
            redFromRed = 1.0, redFromGreen = 0.0, redFromBlue = 0.0,
            greenFromRed = 0.0, greenFromGreen = 0.0, greenFromBlue = 1.0,
            blueFromRed = 0.0, blueFromGreen = 0.0, blueFromBlue = 1.0,
        )
        assertReferenceImage("ha_oiii", result)
    }

    @Test
    fun `weight of 2 on pixel value 0_8 is clamped to 1_0`() {
        val red = DoubleMatrix.matrixOf(1, 1, 0.8)
        val green = DoubleMatrix.matrixOf(1, 1, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 1, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(redFromRed = 2.0)
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-9)
        assertEquals(0.0, result.getPixel(0, 0, Channel.Green), 1e-9)
        assertEquals(0.0, result.getPixel(0, 0, Channel.Blue), 1e-9)
    }

    // --- Named signal extraction tests ---

    @Test
    fun `signal weighted mix produces expected value`() {
        // oiii = 0.7*green + 0.3*blue; green=0.5, blue=1.0 -> 0.7*0.5 + 0.3*1.0 = 0.65
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 1.0),
        )
        val result = image.remapChannels(
            signals = mapOf("oiii" to SignalSpec(from = mapOf("green" to 0.7, "blue" to 0.3))),
            outputWeights = mapOf(
                Channel.Red to mapOf("red" to 1.0),
                Channel.Green to mapOf("oiii" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.65, result.getPixel(0, 0, Channel.Green), 1e-6)
    }

    @Test
    fun `signal referenced in multiple output channels produces identical values`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 1.0),
        )
        val result = image.remapChannels(
            signals = mapOf("oiii" to SignalSpec(from = mapOf("green" to 0.7, "blue" to 0.3))),
            outputWeights = mapOf(
                Channel.Red to mapOf("red" to 1.0),
                Channel.Green to mapOf("oiii" to 1.0),
                Channel.Blue to mapOf("oiii" to 1.0),
            )
        )
        assertEquals(result.getPixel(0, 0, Channel.Green), result.getPixel(0, 0, Channel.Blue), 1e-6)
    }

    @Test
    fun `unknown signal name in output weight map throws IllegalArgumentException`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.5),
        )
        assertThrows(IllegalArgumentException::class.java) {
            image.remapChannels(
                signals = emptyMap(),
                outputWeights = mapOf(
                    Channel.Red to mapOf("nonexistent_signal" to 1.0),
                    Channel.Green to mapOf("green" to 1.0),
                    Channel.Blue to mapOf("blue" to 1.0),
                )
            )
        }
    }

    @Test
    fun `unknown raw channel name in signal from map throws IllegalArgumentException`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.5),
        )
        assertThrows(IllegalArgumentException::class.java) {
            image.remapChannels(
                signals = mapOf("sig" to SignalSpec(from = mapOf("badchannel" to 1.0))),
                outputWeights = mapOf(
                    Channel.Red to mapOf("red" to 1.0),
                    Channel.Green to mapOf("green" to 1.0),
                    Channel.Blue to mapOf("blue" to 1.0),
                )
            )
        }
    }

    @Test
    fun `power transform applies value to the power of gamma`() {
        // signal = red = 0.5, power gamma=2.0 -> 0.5^2.0 = 0.25
        // also verifies a power-transformed signal referenced in two output channels produces identical values
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("ha" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "power", gamma = 2.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("ha" to 1.0),
                Channel.Green to mapOf("ha" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.25, result.getPixel(0, 0, Channel.Red), 1e-6)
        assertEquals(result.getPixel(0, 0, Channel.Red), result.getPixel(0, 0, Channel.Green), 1e-6)
    }

    @Test
    fun `linear transform applies scale times value plus offset`() {
        // signal = red = 0.5, linear scale=2.0, offset=0.1 -> 2.0*0.5 + 0.1 = 1.1, clamped to 1.0
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("ha" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "linear", scale = 2.0, offset = 0.1),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("ha" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `signal value is clamped to 0_1 after transform`() {
        // over-range: linear scale=2.0, offset=0.0, value=1.0 -> 2.0, clamped to 1.0
        val imageOver = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 1.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val resultOver = imageOver.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "linear", scale = 2.0, offset = 0.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, resultOver.getPixel(0, 0, Channel.Red), 1e-6)

        // under-range: linear scale=1.0, offset=-0.5, value=0.0 -> -0.5, clamped to 0.0
        val imageUnder = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val resultUnder = imageUnder.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "linear", scale = 1.0, offset = -0.5),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.0, resultUnder.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `sigmoid transform applies logistic function with midpoint and strength`() {
        // sigmoid(midpoint=0.5, strength=5.0) on value 0.5: 1/(1+exp(0)) = 0.5
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "sigmoid", midpoint = 0.5, strength = 5.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.5, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `sigmoid transform shifts based on midpoint`() {
        // sigmoid(midpoint=0.3, strength=5.0) on value 0.6: 1/(1+exp(-5*(0.6-0.3))) = 1/(1+exp(-1.5)) ≈ 0.8176
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.6),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "sigmoid", midpoint = 0.3, strength = 5.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0 / (1.0 + Math.exp(-5.0 * (0.6 - 0.3))), result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `asinh transform applies normalized arc-hyperbolic-sine stretch`() {
        // asinh(scale=1.0) on value 0.0 -> 0.0; on value 1.0 -> 1.0
        val image0 = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result0 = image0.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "asinh", scale = 1.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.0, result0.getPixel(0, 0, Channel.Red), 1e-6)

        val image1 = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 1.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result1 = image1.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "asinh", scale = 1.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, result1.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `asinh transform brightens midtones relative to linear`() {
        // asinh(scale=2.0) on value 0.5: asinh(1.0)/asinh(2.0) > 0.5 (shadow lift)
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("sig" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(type = "asinh", scale = 2.0),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("sig" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        // asinh(2.0*0.5)/asinh(2.0) = asinh(1.0)/asinh(2.0)
        val expected = Math.log(1.0 + Math.sqrt(2.0)) / Math.log(2.0 + Math.sqrt(5.0))
        assertEquals(expected, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `default SignalTransform produces same result as no transform`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.6),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val withoutTransform = image.remapChannels(
            signals = mapOf("ha" to SignalSpec(from = mapOf("red" to 1.0))),
            outputWeights = mapOf(
                Channel.Red to mapOf("ha" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        val withDefaultTransform = image.remapChannels(
            signals = mapOf("ha" to SignalSpec(
                from = mapOf("red" to 1.0),
                transform = SignalTransform(),
            )),
            outputWeights = mapOf(
                Channel.Red to mapOf("ha" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(
            withoutTransform.getPixel(0, 0, Channel.Red),
            withDefaultTransform.getPixel(0, 0, Channel.Red),
            1e-6,
        )
    }

    @Test
    fun `empty signals map with identity output weights produces pixel-identical output`() {
        val image = readTestImage()
        val result = image.remapChannels(
            signals = emptyMap(),
            outputWeights = mapOf(
                Channel.Red to mapOf("red" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertReferenceImage("identity", result)
    }
}
