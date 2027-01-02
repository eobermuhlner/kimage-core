package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.DebayerInterpolation
import ch.obermuhlner.kimage.astro.starremoval.CommandResult
import ch.obermuhlner.kimage.astro.starremoval.CommandRunner
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.values.onEach
import java.io.File
import ch.obermuhlner.kimage.core.image.stack.*
import ch.obermuhlner.kimage.core.matrix.scaling.Scaling
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class AstroProcessIntegrationTest : AbstractAstroProcessIntegrationTest() {

    @Test
    fun `processAstro runs with minimal config and light frames`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro debayers light frames using VNG interpolation`() {
        initTestRun()
        createRandomBayerImages(testDir, "light", 5, BayerPattern.RGGB)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(
                    enabled = true,
                    cleanupBadPixels = false,
                    bayerPattern = BayerPattern.RGGB,
                    interpolation = DebayerInterpolation.VNG,
                )
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro debayers light frames using PPG interpolation`() {
        initTestRun()
        createRandomBayerImages(testDir, "light", 5, BayerPattern.RGGB)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(
                    enabled = true,
                    cleanupBadPixels = false,
                    bayerPattern = BayerPattern.RGGB,
                    interpolation = DebayerInterpolation.PPG,
                )
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `createRandomAstroImage renders galaxy signal at center`() {
        initTestRun()
        val savedPhotonNoiseScale = photonNoiseScale
        photonNoiseScale = 0.0

        val cx = width / 2
        val cy = height / 2

        val withGalaxy = createRandomAstroImage(width, height, emptyList<MockStar>(), addBiasNoise = false, addReadNoise = false)
        val centerBrightness = withGalaxy.getPixel(cx, cy, Channel.Red)

        val savedGalaxies = galaxyPositions.toList()
        galaxyPositions.clear()
        val withoutGalaxy = createRandomAstroImage(width, height, emptyList<MockStar>(), addBiasNoise = false, addReadNoise = false)
        galaxyPositions.addAll(savedGalaxies)
        val backgroundBrightness = withoutGalaxy.getPixel(cx, cy, Channel.Red)

        assertTrue(centerBrightness > backgroundBrightness + 0.05,
            "Galaxy should add signal at center: with=$centerBrightness, without=$backgroundBrightness")

        photonNoiseScale = savedPhotonNoiseScale
    }

    @Test
    fun `createRandomAstroImage star color reflects colorIndex`() {
        initTestRun()
        val savedPhotonNoiseScale = photonNoiseScale
        photonNoiseScale = 0.0

        // neutral star (colorIndex=0.5): green must not dominate
        val neutralImage = createRandomAstroImage(width, height,
            listOf(MockStar(width / 2, height / 2, 1.0, 0.5)),
            addBiasNoise = false, addReadNoise = false)
        val nR = neutralImage.getPixel(width / 2, height / 2, Channel.Red)
        val nG = neutralImage.getPixel(width / 2, height / 2, Channel.Green)
        val nB = neutralImage.getPixel(width / 2, height / 2, Channel.Blue)
        assertTrue(nG <= maxOf(nR, nB) + 0.01,
            "Neutral star (colorIndex=0.5): green should not dominate, got R=$nR G=$nG B=$nB")

        // blue star (colorIndex=0.0): blue must be the brightest channel
        val blueImage = createRandomAstroImage(width, height,
            listOf(MockStar(width / 2, height / 2, 1.0, 0.0)),
            addBiasNoise = false, addReadNoise = false)
        val bR = blueImage.getPixel(width / 2, height / 2, Channel.Red)
        val bG = blueImage.getPixel(width / 2, height / 2, Channel.Green)
        val bB = blueImage.getPixel(width / 2, height / 2, Channel.Blue)
        assertTrue(bB > bG && bB > bR,
            "Blue star (colorIndex=0.0): blue should dominate, got R=$bR G=$bG B=$bB")

        // red star (colorIndex=1.0): red must be the brightest channel
        val redImage = createRandomAstroImage(width, height,
            listOf(MockStar(width / 2, height / 2, 1.0, 1.0)),
            addBiasNoise = false, addReadNoise = false)
        val rR = redImage.getPixel(width / 2, height / 2, Channel.Red)
        val rG = redImage.getPixel(width / 2, height / 2, Channel.Green)
        val rB = redImage.getPixel(width / 2, height / 2, Channel.Blue)
        assertTrue(rR > rG && rR > rB,
            "Red star (colorIndex=1.0): red should dominate, got R=$rR G=$rG B=$rB")

        photonNoiseScale = savedPhotonNoiseScale
    }

    @Test
    fun `createRandomAstroImage generates distinct RGB channels`() {
        initTestRun()
        val image = createRandomAstroImage(width, height, starPositions)

        var redGreenDiff = 0.0
        var redBlueDiff = 0.0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                redGreenDiff += abs(image.getPixel(x, y, Channel.Red) - image.getPixel(x, y, Channel.Green))
                redBlueDiff += abs(image.getPixel(x, y, Channel.Red) - image.getPixel(x, y, Channel.Blue))
            }
        }
        assertTrue(redGreenDiff > 0.0, "Red and Green channels should be different (not grayscale)")
        assertTrue(redBlueDiff > 0.0, "Red and Blue channels should be different (not grayscale)")
    }

    @Test
    fun `processAstro runs with light frames and calibration frames`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10)
        createRandomAstroImages(testDir.resolve("dark"), "dark", 10, addSignal = false)
        createRandomAstroImages(testDir.resolve("bias"), "bias", 10, addReadNoise = false, addSignal = false)
        createRandomFlatImages(testDir.resolve("flat"), "flat", 10)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = true,
                searchParentDirectories = false,
                debayer = DebayerConfig(enabled = false),
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with drizzle stacking`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Drizzle,
                drizzle = DrizzleConfig(
                    scale = 2.0,
                    pixfrac = 0.7,
                    kernel = DrizzleKernel.Square,
                )
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with bayered light frames`() {
        initTestRun()
        //starWidth = 0.8
        sensorHotPixelCount = 2
        sensorDeadPixelCount = 1
        sensorStuckPixelCount = 2
        sensorBadColumnCount = 1
        createRandomAstroImages(testDir, "light", 10, jitter = 3.0, bayerPattern = BayerPattern.RGGB)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = true, bayerPattern = BayerPattern.RGGB, cleanupBadPixels = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with bayered light frames debayering with Bilinear`() {
        initTestRun()
        //starWidth = 0.8
        sensorHotPixelCount = 2
        sensorDeadPixelCount = 1
        sensorStuckPixelCount = 2
        sensorBadColumnCount = 1
        createRandomAstroImages(testDir, "light", 10, jitter = 3.0, bayerPattern = BayerPattern.RGGB)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(
                    enabled = true,
                    bayerPattern = BayerPattern.RGGB,
                    cleanupBadPixels = false,
                    interpolation = DebayerInterpolation.Bilinear
                )
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with bayered light frames and calibration frames`() {
        initTestRun()
        //starWidth = 0.8
        sensorHotPixelCount = 2
        sensorDeadPixelCount = 1
        sensorStuckPixelCount = 2
        sensorBadColumnCount = 1
        createRandomAstroImages(testDir, "light", 10, jitter = 3.0, bayerPattern = BayerPattern.RGGB)
        createRandomAstroImages(testDir.resolve("dark"), "dark", 10, addSignal = false)
        createRandomAstroImages(testDir.resolve("bias"), "bias", 10, addReadNoise = false, addSignal = false)
        createRandomFlatImages(testDir.resolve("flat"), "flat", 10)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = true, bayerPattern = BayerPattern.RGGB, cleanupBadPixels = false)
            ),
            calibrate = CalibrateConfig(
                enabled = true,
                searchParentDirectories = false,
                debayer = DebayerConfig(enabled = false),
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with drizzle stacking and sigma clip rejection`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Drizzle,
                drizzle = DrizzleConfig(
                    scale = 2.0,
                    pixfrac = 0.7,
                    kernel = DrizzleKernel.Square,
                    rejection = DrizzleRejection.SigmaClip,
                    kappa = 2.0,
                    iterations = 3,
                )
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with drizzle stacking and sigma clip rejection no disk`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Drizzle,
                maxDiskSpaceBytes = "0",  // force row-by-row tiling
                drizzle = DrizzleConfig(
                    scale = 2.0,
                    pixfrac = 0.7,
                    kernel = DrizzleKernel.Square,
                    rejection = DrizzleRejection.SigmaClip,
                    kappa = 2.0,
                    iterations = 3,
                )
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with drizzle stacking and crop and sigma clip rejection`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Drizzle,
                drizzle = DrizzleConfig(
                    scale = 2.0,
                    pixfrac = 0.7,
                    kernel = DrizzleKernel.Square,
                    rejection = DrizzleRejection.SigmaClip,
                    kappa = 2.0,
                    iterations = 3,
                    crop = DrizzleCropConfig(
                        enabled = true,
                        x = 10,
                        y = 10,
                        width = 30,
                        height = 30,
                    )
                )
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf()
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using deconvolution`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        deconvolve = DeconvolutionConfig(
                            psfSigma = 1.5,
                            iterations = 50
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using wiener deconvolution`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median
            ),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        deconvolve = DeconvolutionConfig(
                            algorithm = DeconvolutionAlgorithm.Wiener,
                            psfSigma = 1.5,
                            iterations = 10,
                            noiseLevel = 0.005
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using ghs`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(generalizedHyperbolicStretch = GHSConfig(D = 5.0, b = 5.0, SP = 0.1, LP = 0.0, HP = 1.0))
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using arcsinh`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(arcsinh = AsinhConfig(beta = 5.0))
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using removeStars`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(removeStars = RemoveStarsConfig())
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using removeStars with annulus inpainting`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(removeStars = RemoveStarsConfig(inpaint = InpaintAlgorithm.Annulus)))),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png")),
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using removeStars with erosion inpainting`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(removeStars = RemoveStarsConfig(inpaint = InpaintAlgorithm.Erosion)))),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png")),
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using removeStars with polynomial inpainting`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(removeStars = RemoveStarsConfig(inpaint = InpaintAlgorithm.Polynomial)))),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png")),
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using removeStars with rbf inpainting`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(removeStars = RemoveStarsConfig(inpaint = InpaintAlgorithm.RBF)))),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png")),
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using removeStars with telea inpainting`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(removeStars = RemoveStarsConfig(inpaint = InpaintAlgorithm.Telea)))),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png")),
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using tgvDenoise`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(tgvDenoise = TGVDenoiseConfig(lambda = 50.0, iterations = 50))
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using sigmoid with highlightProtection`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        sigmoid = SigmoidConfig(midpoint = 0.3, strength = 1.1),
                        highlightProtection = HighlightProtectionConfig(threshold = 0.5)
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using ghs with highlightProtection`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        generalizedHyperbolicStretch = GHSConfig(D = 5.0, b = 5.0, SP = 0.1, LP = 0.0, HP = 1.0),
                        highlightProtection = HighlightProtectionConfig(threshold = 0.5)
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using arcsinh with highlightProtection`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        arcsinh = AsinhConfig(beta = 5.0),
                        highlightProtection = HighlightProtectionConfig(threshold = 0.5)
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with SoftMaskedMultiply`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            inpaint = InpaintAlgorithm.Erosion,
                            starImageAlgorithm = StarImageAlgorithm.SoftMaskedMultiply,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with FwhmEllipse starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false, addReadNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.FwhmEllipse,
                            factor = 2.0,
                            starThreshold = 0.2,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with WhiteTopHat starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.WhiteTopHat,
                            diskRadius = 5,
                            maskThreshold = 0.05,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with StarNet starImageAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        // fake StarNet++: everything brighter than 0.3 is a star
        val starNetCalls = mutableListOf<List<String>>()
        val fakeStarNet = CommandRunner { command, _ ->
            starNetCalls += command
            val input = ImageReader.read(File(command[1]))
            ImageWriter.write(input.onEach { minOf(it, 0.3) }, File(command[2]))
            CommandResult(0, "")
        }
        val starNetExecutable = testDir.resolve("starnet++.exe").also { it.writeText("fake") }

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starImageAlgorithm = StarImageAlgorithm.StarNet,
                            starnetExecutable = starNetExecutable.absolutePath,
                            starnetStride = 128,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf(
                                    EnhanceStepConfig(sigmoid = SigmoidConfig(midpoint = 0.3, strength = 1.2))
                                )
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(autoStretch = AutoStretchConfig())
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config) { it.starNetRunner = fakeStarNet }

        assertEquals(1, starNetCalls.size)
        assertEquals("128", starNetCalls[0][3])
        // the split images are written to the step cache
        val stepDir = testDir.resolve("astro-process/enhanced").walkTopDown().first { it.isDirectory && it.name.endsWith("_ExtractStars") }
        assertTrue(stepDir.resolve("stars").exists())
        assertTrue(stepDir.resolve("background").exists())
    }

    private fun sharedStarsConfig(method: MergeMethod): ProcessConfig = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false),
        normalizeBackground = NormalizeBackgroundConfig(enabled = false),
        align = AlignConfig(),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(
            steps = mutableListOf(
                EnhanceStepConfig(
                    extractStars = ExtractStarsConfig(
                        starImageAlgorithm = StarImageAlgorithm.StarNet,
                        starnetExecutable = testDir.resolve("starnet++.exe").also { it.writeText("fake") }.absolutePath,
                        starnetStretch = 0.25,
                        mergeAlgorithm = MergeAlgorithm.None,
                        starsOutputName = "stars",
                        backgroundBranch = BranchConfig(name = "background", steps = mutableListOf(EnhanceStepConfig(autoStretch = AutoStretchConfig()))),
                    )
                )
            ),
            branches = mutableListOf(
                BranchConfig(name = "starless"),
                BranchConfig(name = "withstars", steps = mutableListOf(EnhanceStepConfig(mergeWith = MergeWithConfig(image = "stars", method = method)))),
            ),
        ),
        output = OutputFormatConfig(outputName = "{branchName}", outputImageExtensions = mutableListOf("png"))
    )

    private fun fakeStarNetCounting(calls: MutableList<List<String>>) = CommandRunner { command, _ ->
        calls += command
        val input = ImageReader.read(File(command[1]))
        ImageWriter.write(input.onEach { minOf(it, 0.3) }, File(command[2]))
        CommandResult(0, "")
    }

    @Test
    fun `processAstro puts the same stars on top of branches with mergeAlgorithm None and starsOutputName`() {
        for (method in listOf(MergeMethod.Screen, MergeMethod.Add)) {
            initTestRun()
            vignetteStrength = 0.0
            satelliteTrailProbability = 0.0
            createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)
            val calls = mutableListOf<List<String>>()

            val process = AstroProcess(sharedStarsConfig(method))
            process.workingDirectory = testDir
            process.starNetRunner = fakeStarNetCounting(calls)
            process.processAstro()

            val outputDir = testDir.resolve("astro-process/output")
            val starless = ImageReader.read(outputDir.resolve("starless.png"))
            val withStars = ImageReader.read(outputDir.resolve("withstars.png"))
            var maxIncrease = 0.0
            for (y in 0 until starless.height) {
                for (x in 0 until starless.width) {
                    val a = starless.getPixel(x, y, Channel.Red)
                    val b = withStars.getPixel(x, y, Channel.Red)
                    assertTrue(b >= a - 0.001, "$method: stars must not darken the image at $x,$y: $a -> $b")
                    maxIncrease = maxOf(maxIncrease, b - a)
                }
            }
            assertTrue(maxIncrease > 0.02, "$method: the stars must be added, max increase $maxIncrease")
            assertEquals(1, calls.size, "StarNet++ runs once for all branches")
        }
    }

    @Test
    fun `processAstro finds the stars of a cached extractStars step when a run is resumed`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)
        val calls = mutableListOf<List<String>>()

        for (run in 1..2) {
            val process = AstroProcess(sharedStarsConfig(MergeMethod.Screen))
            process.workingDirectory = testDir
            process.starNetRunner = fakeStarNetCounting(calls)
            testDir.resolve("astro-process/output").deleteRecursively()
            process.processAstro()
            assertTrue(testDir.resolve("astro-process/output/withstars.png").exists(), "run $run")
        }

        assertEquals(1, calls.size, "the second run reuses the cached step")
    }

    @Test
    fun `processAstro runs with enhance using extractStars with GaussianBlurDiff starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.GaussianBlurDiff,
                            blurRadius = 15,
                            maskThreshold = 0.05,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with DifferenceOfGaussians starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.DifferenceOfGaussians,
                            dogRadius1 = 2,
                            dogRadius2 = 8,
                            maskThreshold = 0.05,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.4,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with RegionGrowing starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.RegionGrowing,
                            growthFactor = 0.5,
                            starThreshold = 0.2,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with GaussianPsfFit starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.GaussianPsfFit,
                            factor = 2.0,
                            starThreshold = 0.2,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with AdaptiveLocalThreshold starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.AdaptiveLocalThreshold,
                            windowRadius = 8,
                            kappa = 1.5,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars with LuminancePercentile starMaskAlgorithm`() {
        initTestRun()
        vignetteStrength = 0.0
        satelliteTrailProbability = 0.0
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.LuminancePercentile,
                            percentile = 0.98,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf(
                                    EnhanceStepConfig(
                                        autoStretch = AutoStretchConfig()
                                    ),
                                    EnhanceStepConfig(
                                        sigmoid =  SigmoidConfig(
                                            midpoint = 0.3,
                                            strength = 1.2,
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using extractStars without branch configs`() {
        // This test demonstrates extractStars behavior when starsBranch and backgroundBranch
        // are not explicitly configured (using defaults with empty steps).
        // The star and background images pass through unmodified and are merged.
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            // Using defaults: starsBranch and backgroundBranch have empty steps
                            // This means star/background images pass through without processing
                            inpaint = InpaintAlgorithm.Erosion,
                            starMaskAlgorithm = StarMaskAlgorithm.FwhmEllipse
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)
    }

    @Test
    fun `extractStars writes initial star and background images to cache directory`() {
        // Verify that the initial separated star and background images are written
        // to the step cache directory before any branch processing occurs.
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            inpaint = InpaintAlgorithm.Erosion,
                            starImageAlgorithm = StarImageAlgorithm.Subtract,
                            starsBranch = BranchConfig(name = "stars", steps = mutableListOf()),
                            backgroundBranch = BranchConfig(name = "background", steps = mutableListOf())
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("png"))
        )
        assertAstroProcess(config)

        // Verify the initial separated images are written to the cache directory
        val enhancedDir = testDir.resolve("astro-process/enhanced")
        assertTrue(enhancedDir.exists(), "Enhanced directory should exist")
        
        // The step_1_ExtractStars directory should contain stars and background subdirectories
        val extractStarsDir = enhancedDir.resolve("step_1_ExtractStars")
        assertTrue(extractStarsDir.exists(), "ExtractStars step directory should exist: $extractStarsDir")
        
        val starsDir = extractStarsDir.resolve("stars")
        val backgroundDir = extractStarsDir.resolve("background")
        
        assertTrue(starsDir.exists(), "Stars cache directory should exist: $starsDir")
        assertTrue(backgroundDir.exists(), "Background cache directory should exist: $backgroundDir")
        
        // Verify the initial images are written (step_0.png should exist in each branch directory)
        val starsInputFile = starsDir.resolve("step_0.png")
        val backgroundInputFile = backgroundDir.resolve("step_0.png")
        
        assertTrue(starsInputFile.exists(), "Initial stars image should be written to cache: $starsInputFile")
        assertTrue(backgroundInputFile.exists(), "Initial background image should be written to cache: $backgroundInputFile")
    }

    @Test
    fun `processAstro writes preview JPEG alongside stacked output when autoStretchPreview enabled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median,
                autoStretchPreview = AutoStretchPreviewConfig(enabled = true)
            ),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val stackedDir = testDir.resolve(config.stack.stackedOutputDirectory)
        assertTrue(stackedDir.exists(), "Stacked directory should exist")
        val previewFiles = stackedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isNotEmpty(), "At least one _preview.jpg should exist in stacked directory")
        val previewImage = ImageReader.read(previewFiles.first())
        assertReferenceImage("stacked_preview", previewImage)
    }

    @Test
    fun `processAstro writes preview JPEG alongside max-stacked output when autoStretchPreview enabled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median,
                autoStretchPreview = AutoStretchPreviewConfig(enabled = true)
            ),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val stackedDir = testDir.resolve(config.stack.stackedOutputDirectory)
        assertTrue(stackedDir.exists(), "Stacked directory should exist")
        val maxPreviewFiles = stackedDir.listFiles { f -> f.name.contains("stacked-max") && f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(maxPreviewFiles.isNotEmpty(), "At least one stacked-max _preview.jpg should exist in stacked directory")
        val previewImage = ImageReader.read(maxPreviewFiles.first())
        assertReferenceImage("stacked_max_preview", previewImage)
    }

    @Test
    fun `processAstro does not write preview JPEG when autoStretchPreview disabled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(
                algorithm = StackAlgorithm.Median,
                autoStretchPreview = AutoStretchPreviewConfig(enabled = false)
            ),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val stackedDir = testDir.resolve(config.stack.stackedOutputDirectory)
        assertTrue(stackedDir.exists(), "Stacked directory should exist")
        val previewFiles = stackedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isEmpty(), "No _preview.jpg files should exist when autoStretchPreview is disabled")
    }

    @Test
    fun `processAstro runs with enhance using remapChannels`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        remapChannels = RemapChannelsConfig(
                            green = mapOf("blue" to 1.0),
                            blue = mapOf("blue" to 1.0),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using remapChannels with zero-weight signal outputs`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        remapChannels = RemapChannelsConfig(
                            signals = mapOf(
                                "ha" to SignalConfig(from = mapOf("red" to 1.0)),
                                "oiii" to SignalConfig(from = mapOf("green" to 0.7, "blue" to 0.3)),
                            ),
                            red = mapOf("ha" to 0.0),
                            green = mapOf("oiii" to 1.0),
                            blue = mapOf("oiii" to 0.0),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using remapChannels with named signals`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        remapChannels = RemapChannelsConfig(
                            signals = mapOf(
                                "oiii" to SignalConfig(
                                    from = mapOf("green" to 0.7, "blue" to 0.3),
                                    transform = SignalTransformConfig(type = "power", gamma = 1.5),
                                ),
                            ),
                            red = mapOf("red" to 1.0),
                            green = mapOf("oiii" to 1.0),
                            blue = mapOf("oiii" to 1.0),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using remapChannels with expression signal`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        remapChannels = RemapChannelsConfig(
                            signals = mapOf(
                                "ha" to SignalConfig(from = mapOf("red" to 1.0)),
                                "oiii" to SignalConfig(from = mapOf("green" to 0.7, "blue" to 0.3)),
                                "s-synthetic" to SignalConfig(expression = "ha * ha / (oiii + 0.05)"),
                            ),
                            red = mapOf("ha" to 1.0),
                            green = mapOf("s-synthetic" to 1.0),
                            blue = mapOf("oiii" to 1.0),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro runs with enhance using remapChannels with chained expression signals`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        remapChannels = RemapChannelsConfig(
                            signals = mapOf(
                                "ha" to SignalConfig(from = mapOf("red" to 1.0)),
                                "oiii" to SignalConfig(from = mapOf("green" to 0.7, "blue" to 0.3)),
                                "ratio" to SignalConfig(expression = "ha / (oiii + 0.05)"),
                                "enhanced" to SignalConfig(expression = "ratio * ratio"),
                            ),
                            red = mapOf("ha" to 1.0),
                            green = mapOf("enhanced" to 1.0),
                            blue = mapOf("oiii" to 1.0),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)
    }

    @Test
    fun `processAstro writes preview JPEG alongside each aligned frame when autoStretchPreview enabled mono`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(
                autoStretchPreview = AutoStretchPreviewConfig(enabled = true)
            ),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val alignedDir = testDir.resolve(config.align.alignedOutputDirectory)
        assertTrue(alignedDir.exists(), "Aligned directory should exist")
        val previewFiles = alignedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isNotEmpty(), "At least one _preview.jpg should exist in aligned directory")
        val previewImage = ImageReader.read(previewFiles.minByOrNull { it.name }!!)
        assertReferenceImage("aligned_preview_mono", previewImage)
    }

    @Test
    fun `processAstro writes colour preview JPEG alongside each aligned frame when autoStretchPreview enabled OSC`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false, bayerPattern = BayerPattern.RGGB)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(
                    enabled = true,
                    cleanupBadPixels = false,
                    bayerPattern = BayerPattern.RGGB,
                    interpolation = DebayerInterpolation.SuperPixelHalf,
                )
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(
                autoStretchPreview = AutoStretchPreviewConfig(enabled = true)
            ),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val alignedDir = testDir.resolve(config.align.alignedOutputDirectory)
        assertTrue(alignedDir.exists(), "Aligned directory should exist")
        val previewFiles = alignedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isNotEmpty(), "At least one _preview.jpg should exist in aligned directory")
        val previewImage = ImageReader.read(previewFiles.minByOrNull { it.name }!!)
        assertTrue(
            previewImage.channels.containsAll(listOf(Channel.Red, Channel.Green, Channel.Blue)),
            "OSC preview should have three RGB channels, got: ${previewImage.channels}"
        )
        assertReferenceImage("aligned_preview_osc", previewImage)
    }

    @Test
    fun `processAstro writes preview JPEG alongside each calibrated frame when calibrate autoStretchPreview enabled mono`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
                autoStretchPreview = AutoStretchPreviewConfig(enabled = true)
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Median, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val calibratedDir = testDir.resolve(config.calibrate.calibratedOutputDirectory)
        assertTrue(calibratedDir.exists(), "Calibrated directory should exist")
        val previewFiles = calibratedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isNotEmpty(), "At least one _preview.jpg should exist in calibrated directory")
        val previewImage = ImageReader.read(previewFiles.minByOrNull { it.name }!!)
        assertReferenceImage("calibrated_preview_mono", previewImage)
    }

    @Test
    fun `processAstro writes colour preview JPEG alongside each calibrated frame when calibrate autoStretchPreview enabled OSC`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false, bayerPattern = BayerPattern.RGGB)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(
                    enabled = true,
                    cleanupBadPixels = false,
                    bayerPattern = BayerPattern.RGGB,
                    interpolation = DebayerInterpolation.SuperPixelHalf,
                )
            ),
            calibrate = CalibrateConfig(
                enabled = false,
                autoStretchPreview = AutoStretchPreviewConfig(enabled = true)
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Median, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val calibratedDir = testDir.resolve(config.calibrate.calibratedOutputDirectory)
        assertTrue(calibratedDir.exists(), "Calibrated directory should exist")
        val previewFiles = calibratedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isNotEmpty(), "At least one _preview.jpg should exist in calibrated directory")
        val previewImage = ImageReader.read(previewFiles.minByOrNull { it.name }!!)
        assertTrue(
            previewImage.channels.containsAll(listOf(Channel.Red, Channel.Green, Channel.Blue)),
            "OSC calibrated preview should have three RGB channels, got: ${previewImage.channels}"
        )
        assertReferenceImage("calibrated_preview_osc", previewImage)
    }

    @Test
    fun `processAstro does not write preview JPEG in calibrated directory when calibrate autoStretchPreview disabled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(
                enabled = false,
                autoStretchPreview = AutoStretchPreviewConfig(enabled = false)
            ),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            stack = StackConfig(algorithm = StackAlgorithm.Median, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val calibratedDir = testDir.resolve(config.calibrate.calibratedOutputDirectory)
        assertTrue(calibratedDir.exists(), "Calibrated directory should exist")
        val previewFiles = calibratedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isEmpty(), "No _preview.jpg files should exist in calibrated directory when autoStretchPreview is disabled")
    }

    @Test
    fun `processAstro runs nested branches writing output only at leaves`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(),
                branches = mutableListOf(
                    BranchConfig(
                        name = "HOO",
                        steps = mutableListOf(),
                        branches = mutableListOf(
                            BranchConfig(name = "Soft", steps = mutableListOf()),
                            BranchConfig(name = "Hard", steps = mutableListOf()),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_{branchName}",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val outputDir = testDir.resolve("astro-process/output")
        assertTrue(outputDir.exists(), "Output directory should exist")
        val outputFiles = outputDir.listFiles()?.sortedBy { it.name } ?: emptyList()
        val outputNames = outputFiles.map { it.nameWithoutExtension }.toSet()

        assertTrue("test_HOO_Soft" in outputNames, "Leaf HOO/Soft should produce output: $outputNames")
        assertTrue("test_HOO_Hard" in outputNames, "Leaf HOO/Hard should produce output: $outputNames")
        assertTrue("test_HOO" !in outputNames, "Parent HOO should not produce output: $outputNames")
        assertEquals(2, outputFiles.size, "Exactly 2 leaf output files expected, got: $outputNames")

        val enhancedDir = testDir.resolve("astro-process/enhanced")
        assertTrue(enhancedDir.resolve("HOO/Soft").exists(), "Cache dir for HOO/Soft should exist")
        assertTrue(enhancedDir.resolve("HOO/Hard").exists(), "Cache dir for HOO/Hard should exist")

        val softImage = ImageReader.read(outputFiles.first { it.nameWithoutExtension == "test_HOO_Soft" })
        val hardImage = ImageReader.read(outputFiles.first { it.nameWithoutExtension == "test_HOO_Hard" })
        assertReferenceImage("nested_branch_HOO_Soft", softImage)
        assertReferenceImage("nested_branch_HOO_Hard", hardImage)
    }

    @Test
    fun `processAstro leaf outputName is used as branchName token`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(),
                branches = mutableListOf(
                    BranchConfig(name = "HOO", steps = mutableListOf(), outputName = "MyOutput")
                )
            ),
            output = OutputFormatConfig(outputName = "test_{branchName}", outputImageExtensions = mutableListOf("png"))
        )

        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val outputDir = testDir.resolve("astro-process/output")
        val outputNames = outputDir.listFiles()?.map { it.nameWithoutExtension }?.toSet() ?: emptySet()

        assertTrue("test_MyOutput" in outputNames, "Leaf with outputName='MyOutput' should produce 'test_MyOutput': $outputNames")
        assertTrue("test_HOO" !in outputNames, "Leaf name should not appear when outputName is set: $outputNames")
        assertEquals(1, outputNames.size, "Exactly 1 output file expected: $outputNames")
    }

    @Test
    fun `processAstro parent outputName prefixes leaf branchName`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(),
                branches = mutableListOf(
                    BranchConfig(
                        name = "HOO",
                        outputName = "Palette",
                        steps = mutableListOf(),
                        branches = mutableListOf(
                            BranchConfig(name = "Soft", steps = mutableListOf()),
                            BranchConfig(name = "Hard", steps = mutableListOf()),
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_{branchName}", outputImageExtensions = mutableListOf("png"))
        )

        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val outputDir = testDir.resolve("astro-process/output")
        val outputFiles = outputDir.listFiles()?.sortedBy { it.name } ?: emptyList()
        val outputNames = outputFiles.map { it.nameWithoutExtension }.toSet()

        assertTrue("test_Palette_Soft" in outputNames, "Leaf Soft under parent outputName='Palette' should produce 'test_Palette_Soft': $outputNames")
        assertTrue("test_Palette_Hard" in outputNames, "Leaf Hard under parent outputName='Palette' should produce 'test_Palette_Hard': $outputNames")
        assertEquals(2, outputFiles.size, "Exactly 2 leaf output files expected: $outputNames")
    }

    @Test
    fun `processAstro grandparent outputName prefixes parent and leaf branchName`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(),
                branches = mutableListOf(
                    BranchConfig(
                        name = "GP",
                        outputName = "GrandParentOut",
                        steps = mutableListOf(),
                        branches = mutableListOf(
                            BranchConfig(
                                name = "Parent",
                                steps = mutableListOf(),
                                branches = mutableListOf(
                                    BranchConfig(name = "Child", steps = mutableListOf())
                                )
                            )
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_{branchName}", outputImageExtensions = mutableListOf("png"))
        )

        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val outputDir = testDir.resolve("astro-process/output")
        val outputFiles = outputDir.listFiles()?.sortedBy { it.name } ?: emptyList()
        val outputNames = outputFiles.map { it.nameWithoutExtension }.toSet()

        assertTrue("test_GrandParentOut_Parent_Child" in outputNames, "Deeply nested leaf should produce 'test_GrandParentOut_Parent_Child': $outputNames")
        assertEquals(1, outputFiles.size, "Exactly 1 leaf output file expected: $outputNames")
    }

    @Test
    fun `processAstro leaf outputName overrides ancestor outputName`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 10, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", outputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(),
                branches = mutableListOf(
                    BranchConfig(
                        name = "HOO",
                        outputName = "Palette",
                        steps = mutableListOf(),
                        branches = mutableListOf(
                            BranchConfig(name = "Leaf", steps = mutableListOf(), outputName = "LeafOverride")
                        )
                    )
                )
            ),
            output = OutputFormatConfig(outputName = "test_{branchName}", outputImageExtensions = mutableListOf("png"))
        )

        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()

        val outputDir = testDir.resolve("astro-process/output")
        val outputFiles = outputDir.listFiles()?.sortedBy { it.name } ?: emptyList()
        val outputNames = outputFiles.map { it.nameWithoutExtension }.toSet()

        assertTrue("test_LeafOverride" in outputNames, "Leaf's own outputName should take precedence over ancestor's: $outputNames")
        assertTrue("test_Palette_Leaf" !in outputNames, "Ancestor outputName should not appear when leaf has its own: $outputNames")
        assertEquals(1, outputFiles.size, "Exactly 1 leaf output file expected: $outputNames")
    }

    @Test
    fun `processAstro does not write preview JPEG in aligned directory when autoStretchPreview disabled`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(
                autoStretchPreview = AutoStretchPreviewConfig(enabled = false)
            ),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(steps = mutableListOf()),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val alignedDir = testDir.resolve(config.align.alignedOutputDirectory)
        assertTrue(alignedDir.exists(), "Aligned directory should exist")
        val previewFiles = alignedDir.listFiles { f -> f.name.endsWith("_preview.jpg") } ?: emptyArray()
        assertTrue(previewFiles.isEmpty(), "No _preview.jpg files should exist in aligned directory when autoStretchPreview is disabled")
    }

    @Test
    fun `processAstro applies scale factor 2_0 with Bicubic interpolation`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        scale = ScaleConfig(factor = 2.0, scaling = Scaling.Bicubic)
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val outputDir = testDir.resolve("astro-process/output")
        val outputImage = ImageReader.read(outputDir.listFiles()!!.first())
        assertEquals(width * 2, outputImage.width, "Width should be doubled by scale factor 2.0")
        assertEquals(height * 2, outputImage.height, "Height should be doubled by scale factor 2.0")
    }

    @Test
    fun `processAstro applies scale factor 0_5 with Nearest interpolation`() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 5, addBiasNoise = false)

        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Median),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        scale = ScaleConfig(factor = 0.5, scaling = Scaling.Nearest)
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )

        assertAstroProcess(config)

        val outputDir = testDir.resolve("astro-process/output")
        val outputImage = ImageReader.read(outputDir.listFiles()!!.first())
        assertEquals(width / 2, outputImage.width, "Width should be halved by scale factor 0.5")
        assertEquals(height / 2, outputImage.height, "Height should be halved by scale factor 0.5")
    }

}