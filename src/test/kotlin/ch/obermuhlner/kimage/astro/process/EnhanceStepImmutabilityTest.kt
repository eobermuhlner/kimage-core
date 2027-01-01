package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.stretchMasked
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.exp

/**
 * Enhance steps must never modify their input image:
 * the input may be shared between branches, stored in the source registry,
 * captured for highDynamicRange, or compared against by highlightProtection.
 */
class EnhanceStepImmutabilityTest {

    @TempDir
    lateinit var tempDir: File

    private val width = 40
    private val height = 32

    private fun testImage(): Image {
        val random = java.util.Random(3)
        val stars = listOf(Triple(10.3, 8.6, 0.6), Triple(28.7, 20.2, 0.5), Triple(18.0, 25.0, 0.4), Triple(32.0, 6.0, 0.7))
        return MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue)) { channel, rows, cols ->
            val channelFactor = when (channel) { Channel.Red -> 1.0; Channel.Green -> 0.8; else -> 0.6 }
            FloatMatrix(rows, cols) { row, col ->
                var v = 0.1 + 0.02 * col / cols + 0.01 * random.nextGaussian()
                for ((sx, sy, a) in stars) {
                    v += a * exp(-((col - sx) * (col - sx) + (row - sy) * (row - sy)) / 2.0)
                }
                (v * channelFactor).coerceIn(0.0, 1.0).toFloat()
            }
        }
    }

    private fun copyOf(image: Image): Image =
        MatrixImage(image.width, image.height, image.channels) { channel, _, _ -> image[channel].copy() }

    private fun assertSameImage(expected: Image, actual: Image, message: String) {
        assertEquals(expected.channels, actual.channels, "$message: channels")
        for (channel in expected.channels) {
            for (y in 0 until expected.height) {
                for (x in 0 until expected.width) {
                    assertEquals(expected[x, y, channel], actual[x, y, channel], 0.0, "$message: $channel at ($x, $y)")
                }
            }
        }
    }

    private fun runEnhance(input: Image, steps: List<EnhanceStepConfig>, name: String, sourceRegistry: MutableMap<String, Image> = mutableMapOf()): Image {
        val workDir = tempDir.resolve(name.replace(Regex("[^A-Za-z0-9]"), "_"))
        workDir.mkdirs()
        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = workDir
        val enhanceConfig = EnhanceConfig(
            steps = steps.toMutableList(),
            histogram = HistogramConfig(enabled = false),
            enhancedOutputDirectory = "enhanced",
        )
        return process.processEnhance(input, true, FormatConfig(outputImageExtension = "tif"), enhanceConfig, sourceRegistry)
    }

    private val customWhitebalance = WhitebalanceConfig(type = WhitebalanceType.Custom, customRed = 1.5, customGreen = 1.0, customBlue = 0.8)
    /** The test image is small and has only a few stars. */
    private val starsWhitebalance = WhitebalanceConfig(type = WhitebalanceType.Stars, minStars = 2, starSigma = 5.0, starApertureRadius = 1)
    private val smallFixPoints = FixPointsConfig(type = FixPointType.FourCorners, borderDistance = 4)

    private fun stepCases(): List<Pair<String, EnhanceStepConfig>> = listOf(
        "debayer" to EnhanceStepConfig(debayer = DebayerConfig()),
        "removeGreenNoise" to EnhanceStepConfig(removeGreenNoise = RemoveGreenNoiseConfig()),
        "removeBackground polynomial" to EnhanceStepConfig(removeBackground = RemoveBackgroundConfig(method = BackgroundMethod.Polynomial, degree = 1, sampleGrid = 4, medianRadius = 3)),
        "saturation" to EnhanceStepConfig(saturation = SaturationConfig(factor = 1.5)),
        "targetStretch" to EnhanceStepConfig(targetStretch = TargetStretchConfig()),
        "crop" to EnhanceStepConfig(crop = RectangleConfig(x = 2, y = 2, width = -2, height = -2)),
        "rotate 90" to EnhanceStepConfig(rotate = RotateConfig(90.0)),
        "rotate 10" to EnhanceStepConfig(rotate = RotateConfig(10.0)),
        "scale" to EnhanceStepConfig(scale = ScaleConfig(factor = 0.5)),
        "reduceNoise" to EnhanceStepConfig(reduceNoise = ReduceNoiseConfig()),
        "tgvDenoise" to EnhanceStepConfig(tgvDenoise = TGVDenoiseConfig(iterations = 5)),
        "whitebalance global" to EnhanceStepConfig(whitebalance = WhitebalanceConfig(type = WhitebalanceType.Global)),
        "whitebalance local" to EnhanceStepConfig(whitebalance = WhitebalanceConfig(type = WhitebalanceType.Local, fixPoints = smallFixPoints, localMedianRadius = 2)),
        "whitebalance stars" to EnhanceStepConfig(whitebalance = starsWhitebalance),
        "whitebalance custom" to EnhanceStepConfig(whitebalance = customWhitebalance),
        "removeBackground" to EnhanceStepConfig(removeBackground = RemoveBackgroundConfig(fixPoints = smallFixPoints, medianRadius = 2)),
        "autoStretch" to EnhanceStepConfig(autoStretch = AutoStretchConfig()),
        "sigmoid" to EnhanceStepConfig(sigmoid = SigmoidConfig()),
        "arcsinh" to EnhanceStepConfig(arcsinh = AsinhConfig()),
        "ghs" to EnhanceStepConfig(generalizedHyperbolicStretch = GHSConfig()),
        "linearPercentile" to EnhanceStepConfig(linearPercentile = LinearPercentileConfig()),
        "blur" to EnhanceStepConfig(blur = BlurConfig()),
        "sharpen" to EnhanceStepConfig(sharpen = SharpenConfig()),
        "unsharpMask" to EnhanceStepConfig(unsharpMask = UnsharpMaskConfig()),
        "cosmeticCorrection" to EnhanceStepConfig(cosmeticCorrection = ch.obermuhlner.kimage.astro.cosmetic.CosmeticCorrectionConfig()),
        "deconvolve richardsonLucy" to EnhanceStepConfig(deconvolve = DeconvolutionConfig(iterations = 3)),
        "deconvolve wiener" to EnhanceStepConfig(deconvolve = DeconvolutionConfig(algorithm = DeconvolutionAlgorithm.Wiener, iterations = 3)),
        "extractStars" to EnhanceStepConfig(extractStars = ExtractStarsConfig(starsBranch = BranchConfig("stars", mutableListOf(EnhanceStepConfig(whitebalance = customWhitebalance))))),
        "removeStars" to EnhanceStepConfig(removeStars = RemoveStarsConfig()),
        "decompose LRGB" to EnhanceStepConfig(decompose = DecomposeConfig(mode = DecomposeMode.LRGB, color = BranchConfig("color", mutableListOf(EnhanceStepConfig(whitebalance = customWhitebalance))))),
        "decompose RGB" to EnhanceStepConfig(decompose = DecomposeConfig(mode = DecomposeMode.RGB, red = BranchConfig("red", mutableListOf(EnhanceStepConfig(sigmoid = SigmoidConfig()))))),
        "decompose HSB" to EnhanceStepConfig(decompose = DecomposeConfig(mode = DecomposeMode.HSB, brightness = BranchConfig("brightness", mutableListOf(EnhanceStepConfig(sigmoid = SigmoidConfig()))))),
        "maskedProcess" to EnhanceStepConfig(maskedProcess = MaskedProcessConfig(
            insideMask = BranchConfig("inside", mutableListOf(EnhanceStepConfig(whitebalance = customWhitebalance))),
            outsideMask = BranchConfig("outside", mutableListOf(EnhanceStepConfig(whitebalance = customWhitebalance))),
        )),
        "quantize" to EnhanceStepConfig(quantize = QuantizeConfig()),
        "edge" to EnhanceStepConfig(edge = EdgeConfig(strength = 0.5)),
        "remapChannels" to EnhanceStepConfig(remapChannels = RemapChannelsConfig(red = mapOf("red" to 0.5, "blue" to 0.5))),
        "mergeWith" to EnhanceStepConfig(mergeWith = MergeWithConfig(image = "other")),
        "combineLuminance" to EnhanceStepConfig(combineLuminance = CombineLuminanceConfig(image = "other")),
        "stackSources" to EnhanceStepConfig(stackSources = StackSourcesConfig(images = mutableListOf("main", "other"))),
    )

    @TestFactory
    fun `enhance steps do not modify their input image`(): List<DynamicTest> = stepCases().map { (name, step) ->
        DynamicTest.dynamicTest(name) {
            val input = testImage()
            val expected = copyOf(input)
            val other = testImage()
            val sourceRegistry = mutableMapOf("main" to input, "other" to other)

            runEnhance(input, listOf(step), name, sourceRegistry)

            assertSameImage(expected, input, name)
        }
    }

    @Test
    fun `the whitebalance stars case really calibrates the test image`() {
        val input = testImage()

        val result = runEnhance(input, listOf(EnhanceStepConfig(whitebalance = starsWhitebalance)), "whitebalance stars applied")

        assertTrue(result[Channel.Blue][8, 10] > 1.2 * input[Channel.Blue][8, 10], "the blue star light must be amplified")
    }

    @Test
    fun `image captured for highDynamicRange is not modified by later steps`() {
        val input = testImage()
        // the sigmoid result is captured for HDR, then whitebalance follows: the captured image must stay unchanged
        val result = runEnhance(
            copyOf(input),
            listOf(
                EnhanceStepConfig(sigmoid = SigmoidConfig(), addToHighDynamicRange = true),
                EnhanceStepConfig(whitebalance = customWhitebalance),
                EnhanceStepConfig(highDynamicRange = HighDynamicRangeConfig()),
            ),
            "hdr after whitebalance",
        )
        val expected = runEnhance(
            copyOf(input),
            listOf(
                EnhanceStepConfig(sigmoid = SigmoidConfig(), addToHighDynamicRange = true),
                EnhanceStepConfig(highDynamicRange = HighDynamicRangeConfig()),
            ),
            "hdr without whitebalance",
        )

        assertSameImage(expected, result, "HDR source must not include the later whitebalance")
    }

    @Test
    fun `highlightProtection blends against the unmodified step input`() {
        val input = testImage()
        val whitebalanced = runEnhance(copyOf(input), listOf(EnhanceStepConfig(whitebalance = customWhitebalance)), "whitebalance plain")

        val result = runEnhance(
            copyOf(input),
            listOf(EnhanceStepConfig(whitebalance = customWhitebalance, highlightProtection = HighlightProtectionConfig(threshold = 0.3))),
            "whitebalance with highlightProtection",
        )

        assertSameImage(input.stretchMasked(0.3, whitebalanced), result, "highlightProtection")
    }
}
