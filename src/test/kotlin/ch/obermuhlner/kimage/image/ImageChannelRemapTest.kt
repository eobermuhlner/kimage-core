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

    // --- Expression signal tests ---

    @Test
    fun `expression ha times 2 on value 0_5 produces 1_0`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "doubled" to SignalSpec(expression = "ha * 2.0"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("doubled" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `expression red times red on value 0_6 produces 0_36`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.6),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("sq" to SignalSpec(expression = "red * red")),
            outputWeights = mapOf(
                Channel.Red to mapOf("sq" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.36, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `expression signal routed into Green channel produces correct value`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf("doubled" to SignalSpec(expression = "green * 2.0")),
            outputWeights = mapOf(
                Channel.Red to mapOf("red" to 1.0),
                Channel.Green to mapOf("doubled" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, result.getPixel(0, 0, Channel.Green), 1e-6)
    }

    @Test
    fun `expression references from-based signal and evaluates after it`() {
        // ha = from red = 0.5; doubled = ha * 2.0 = 1.0 (confirms from-based computed first)
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "doubled" to SignalSpec(expression = "ha * 2.0"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("doubled" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `expression and from both set throws IllegalArgumentException`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        assertThrows(IllegalArgumentException::class.java) {
            image.remapChannels(
                signals = mapOf("sig" to SignalSpec(from = mapOf("red" to 1.0), expression = "red * 2.0")),
                outputWeights = mapOf(
                    Channel.Red to mapOf("sig" to 1.0),
                    Channel.Green to mapOf("green" to 1.0),
                    Channel.Blue to mapOf("blue" to 1.0),
                )
            )
        }
    }

    @Test
    fun `expression syntax error throws IllegalArgumentException`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        assertThrows(IllegalArgumentException::class.java) {
            image.remapChannels(
                signals = mapOf("sig" to SignalSpec(expression = "red +")),
                outputWeights = mapOf(
                    Channel.Red to mapOf("sig" to 1.0),
                    Channel.Green to mapOf("green" to 1.0),
                    Channel.Blue to mapOf("blue" to 1.0),
                )
            )
        }
    }

    @Test
    fun `expression sqrt(ha) on value 0_25 produces 0_5`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.25),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "sqrtHa" to SignalSpec(expression = "sqrt(ha)"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("sqrtHa" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.5, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `expression referencing undeclared name throws IllegalArgumentException`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        assertThrows(IllegalArgumentException::class.java) {
            image.remapChannels(
                signals = mapOf("sig" to SignalSpec(expression = "typo * 2")),
                outputWeights = mapOf(
                    Channel.Red to mapOf("sig" to 1.0),
                    Channel.Green to mapOf("green" to 1.0),
                    Channel.Blue to mapOf("blue" to 1.0),
                )
            )
        }
    }

    // --- Expression signal chaining tests ---

    @Test
    fun `chained expression signals produce correct result`() {
        // ha = red = 0.4, oiii = green = 0.2
        // ratio = ha / (oiii + 0.05) = 0.4 / 0.25 = 1.6, clamped to 1.0
        // enhanced = ratio * ratio = 1.0 * 1.0 = 1.0
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.4),
            DoubleMatrix.matrixOf(1, 1, 0.2),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "oiii" to SignalSpec(from = mapOf("green" to 1.0)),
                "ratio" to SignalSpec(expression = "ha / (oiii + 0.05)"),
                "enhanced" to SignalSpec(expression = "ratio * ratio"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("enhanced" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        // ratio = 0.4/0.25 = 1.6, clamped to 1.0; enhanced = 1.0^2 = 1.0
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `expression signals declared in reverse dependency order still evaluate correctly`() {
        // enhanced declared before ratio in the map; topological sort must reorder them
        // ha = 0.5; ratio = ha * 2.0 = 1.0 (clamped); enhanced = ratio * ratio = 1.0
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        val result = image.remapChannels(
            signals = linkedMapOf(
                "enhanced" to SignalSpec(expression = "ratio * ratio"),
                "ratio" to SignalSpec(expression = "ha * 2.0"),
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("enhanced" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        // ratio = 0.5 * 2.0 = 1.0; enhanced = 1.0 * 1.0 = 1.0
        assertEquals(1.0, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `expression median of three channels produces per-pixel median`() {
        // red=0.1, green=0.5, blue=0.9 -> median = 0.5
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.1),
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.9),
        )
        val result = image.remapChannels(
            signals = mapOf("med" to SignalSpec(expression = "median(red, green, blue)")),
            outputWeights = mapOf(
                Channel.Red to mapOf("med" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.5, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    // --- Aggregate single-arg function integration tests ---

    @Test
    fun `aggregate max(red) normalizes channel so maximum pixel equals 1_0`() {
        // red values: 0.2, 0.5, 0.8 -> max = 0.8; red/max(red) -> 0.25, 0.625, 1.0
        val red = DoubleMatrix.matrixOf(1, 3, 0.2, 0.5, 0.8)
        val green = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(
            signals = mapOf("norm" to SignalSpec(expression = "red / max(red)")),
            outputWeights = mapOf(
                Channel.Red to mapOf("norm" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(1.0, result.getPixel(2, 0, Channel.Red), 1e-6)
        assertEquals(0.25, result.getPixel(0, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `aggregate p99 and p999 return the 99th and 99_9th percentile of the channel`() {
        // red values 0/1000 .. 999/1000
        val red = DoubleMatrix.matrixOf(1, 1000, *DoubleArray(1000) { it / 1000.0 })
        val zero = DoubleMatrix.matrixOf(1, 1000, *DoubleArray(1000))
        val image = MatrixImage(red, zero, zero)
        val result = image.remapChannels(
            signals = mapOf(
                "p99" to SignalSpec(expression = "p99(red)"),
                "p999" to SignalSpec(expression = "p999(red)"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("p99" to 1.0),
                Channel.Green to mapOf("p999" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.99, result.getPixel(0, 0, Channel.Red), 2e-3)
        assertEquals(0.999, result.getPixel(0, 0, Channel.Green), 2e-3)
    }

    @Test
    fun `matching a signal to another with percentiles equalizes background and signal level`() {
        // ha: background 0.1, bright pixels 0.5; oiii is a quarter of the signal above the same background
        val ha = DoubleArray(1000) { if (it >= 990) 0.5 else 0.1 }
        val oiii = DoubleArray(1000) { if (it >= 990) 0.2 else 0.1 }
        val image = MatrixImage(DoubleMatrix.matrixOf(1, 1000, *ha), DoubleMatrix.matrixOf(1, 1000, *oiii), DoubleMatrix.matrixOf(1, 1000, *oiii))
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "oiiiRaw" to SignalSpec(from = mapOf("green" to 1.0)),
                "oiii" to SignalSpec(expression = "median(ha) + (oiiiRaw - median(oiiiRaw)) * (p999(ha) - median(ha)) / (p999(oiiiRaw) - median(oiiiRaw))"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("ha" to 1.0),
                Channel.Green to mapOf("oiii" to 1.0),
                Channel.Blue to mapOf("oiii" to 1.0),
            )
        )
        assertEquals(0.1, result.getPixel(0, 0, Channel.Green), 1e-6)
        assertEquals(0.5, result.getPixel(999, 0, Channel.Green), 1e-6)
    }

    @Test
    fun `aggregate min(red) returns image-wide minimum`() {
        val red = DoubleMatrix.matrixOf(1, 3, 0.2, 0.5, 0.8)
        val green = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(
            signals = mapOf("minVal" to SignalSpec(expression = "min(red)")),
            outputWeights = mapOf(
                Channel.Red to mapOf("minVal" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        // All pixels should equal the image-wide min (0.2)
        assertEquals(0.2, result.getPixel(0, 0, Channel.Red), 1e-6)
        assertEquals(0.2, result.getPixel(1, 0, Channel.Red), 1e-6)
        assertEquals(0.2, result.getPixel(2, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `full linear stretch produces output min 0_0 and max 1_0`() {
        // ha = red, values: 0.2, 0.5, 0.8 -> stretch to [0, 1]
        val red = DoubleMatrix.matrixOf(1, 3, 0.2, 0.5, 0.8)
        val green = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "stretched" to SignalSpec(expression = "(ha - min(ha)) / (max(ha) - min(ha))"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("stretched" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        assertEquals(0.0, result.getPixel(0, 0, Channel.Red), 1e-6)
        assertEquals(1.0, result.getPixel(2, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `aggregate avg(red) equals arithmetic mean of red matrix`() {
        // red values: 0.2, 0.4, 0.6 -> avg = 0.4
        val red = DoubleMatrix.matrixOf(1, 3, 0.2, 0.4, 0.6)
        val green = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(
            signals = mapOf("avgVal" to SignalSpec(expression = "avg(red)")),
            outputWeights = mapOf(
                Channel.Red to mapOf("avgVal" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        // All pixels should equal the average (0.4)
        assertEquals(0.4, result.getPixel(0, 0, Channel.Red), 1e-6)
        assertEquals(0.4, result.getPixel(1, 0, Channel.Red), 1e-6)
        assertEquals(0.4, result.getPixel(2, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `aggregate median(ha) over computed signal correctly aggregates that signal`() {
        // ha = red, red values: 0.2, 0.4, 0.6 -> median(ha) = 0.4 for all pixels
        val red = DoubleMatrix.matrixOf(1, 3, 0.2, 0.4, 0.6)
        val green = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val blue = DoubleMatrix.matrixOf(1, 3, 0.0, 0.0, 0.0)
        val image = MatrixImage(red, green, blue)
        val result = image.remapChannels(
            signals = mapOf(
                "ha" to SignalSpec(from = mapOf("red" to 1.0)),
                "medVal" to SignalSpec(expression = "median(ha)"),
            ),
            outputWeights = mapOf(
                Channel.Red to mapOf("medVal" to 1.0),
                Channel.Green to mapOf("green" to 1.0),
                Channel.Blue to mapOf("blue" to 1.0),
            )
        )
        // All pixels equal the image-wide median of ha (0.4)
        assertEquals(0.4, result.getPixel(0, 0, Channel.Red), 1e-6)
        assertEquals(0.4, result.getPixel(1, 0, Channel.Red), 1e-6)
        assertEquals(0.4, result.getPixel(2, 0, Channel.Red), 1e-6)
    }

    @Test
    fun `cycle between two expression signals throws IllegalArgumentException`() {
        val image = MatrixImage(
            DoubleMatrix.matrixOf(1, 1, 0.5),
            DoubleMatrix.matrixOf(1, 1, 0.0),
            DoubleMatrix.matrixOf(1, 1, 0.0),
        )
        assertThrows(IllegalArgumentException::class.java) {
            image.remapChannels(
                signals = mapOf(
                    "a" to SignalSpec(expression = "b * 2"),
                    "b" to SignalSpec(expression = "a * 2"),
                ),
                outputWeights = mapOf(
                    Channel.Red to mapOf("a" to 1.0),
                    Channel.Green to mapOf("green" to 1.0),
                    Channel.Blue to mapOf("blue" to 1.0),
                )
            )
        }
    }
}
