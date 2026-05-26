package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.background.createFixPointFourCorners
import ch.obermuhlner.kimage.astro.background.getFixPointValues
import ch.obermuhlner.kimage.astro.background.interpolate
import ch.obermuhlner.kimage.astro.color.stretchAsinh
import ch.obermuhlner.kimage.astro.color.stretchAutoSTF
import ch.obermuhlner.kimage.astro.color.stretchGHS
import ch.obermuhlner.kimage.astro.color.stretchLinearPercentile
import ch.obermuhlner.kimage.astro.color.stretchSigmoidLike
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.minus
import ch.obermuhlner.kimage.core.image.noise.reduceNoiseUsingMultiScaleMedianTransformOverAllChannels
import ch.obermuhlner.kimage.core.image.noise.tgvDenoise
import ch.obermuhlner.kimage.core.image.plus
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.image.hdr.highDynamicRange
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.io.File

class AstroProcessDocTest : AbstractAstroProcessIntegrationTest() {

    init {
        satelliteTrailProbability = 0.0
    }

    companion object {
        private val docsImagesDir = File("docs/images")

        @JvmStatic
        @BeforeAll
        fun setUpDocsDirectory() {
            docsImagesDir.mkdirs()
        }
    }

    @Test
    fun docTestHasNoSatelliteTrails() {
        assertEquals(0.0, satelliteTrailProbability, "Doc tests must not generate satellite trails")
    }

    private fun createLinearBaseline(): Image {
        width = 100
        height = 100
        initTestRun()
        val baseline = createRandomAstroImage(100, 100, starPositions)
        ImageWriter.write(baseline, docsImagesDir.resolve("enhance_linear_baseline.png"))
        return baseline
    }

    private fun createStretchedBaseline(): Image {
        val stretched = createLinearBaseline().stretchAutoSTF()
        ImageWriter.write(stretched, docsImagesDir.resolve("enhance_stretched_baseline.png"))
        return stretched
    }

    private fun writeDocAfterImage(stepName: String, before: Image, after: Image) {
        val afterFile = docsImagesDir.resolve("enhance_${stepName}_after.png")
        ImageWriter.write(after, afterFile)
        assertTrue(afterFile.exists(), "After file should exist: $afterFile")
        val afterRead = ImageReader.read(afterFile)
        assertEquals(100, afterRead.width, "After image width")
        assertEquals(100, afterRead.height, "After image height")
        val hasDifference = before.channels.any { channel ->
            (0 until before.height).any { y ->
                (0 until before.width).any { x ->
                    before.getPixel(x, y, channel) != after.getPixel(x, y, channel)
                }
            }
        }
        assertTrue(hasDifference, "Before and after images should differ for step: $stepName")
    }

    @Test
    fun docAutoStretch() {
        val before = createLinearBaseline()
        val after = before.stretchAutoSTF()
        writeDocAfterImage("autostretch", before, after)
    }

    @Test
    fun docLinearPercentile() {
        val before = createLinearBaseline()
        val after = before.stretchLinearPercentile()
        writeDocAfterImage("linearpercentile", before, after)
    }

    @Test
    fun docArcsinh() {
        val before = createLinearBaseline()
        val after = before.stretchAsinh()
        writeDocAfterImage("arcsinh", before, after)
    }

    @Test
    fun docGeneralizedHyperbolicStretch() {
        val before = createLinearBaseline()
        val after = before.stretchGHS()
        writeDocAfterImage("generalizedhyperbolicstretch", before, after)
    }

    @Test
    fun docSigmoid() {
        val before = createStretchedBaseline()
        val after = before.stretchSigmoidLike()
        writeDocAfterImage("sigmoid", before, after)
    }

    @Test
    fun docReduceNoise() {
        val before = createStretchedBaseline()
        val after = before.reduceNoiseUsingMultiScaleMedianTransformOverAllChannels(listOf(0.0001))
        writeDocAfterImage("reducenoise", before, after)
    }

    @Test
    fun docTgvDenoise() {
        val before = createStretchedBaseline()
        val after = before.tgvDenoise()
        writeDocAfterImage("tgvdenoise", before, after)
    }

    private fun createGradientBaseline(): Image {
        val linear = createLinearBaseline()
        // Create a gradient baseline with channel-varying spatial ramps
        // Red ramps left-to-right (0→0.25), Green ramps top-to-bottom (0→0.25), Blue diagonal (0→0.25)
        val gradientImage = MatrixImage(
            linear.width,
            linear.height,
            linear.channels
        ) { channel, _, _ ->
            val matrix = DoubleMatrix(linear.height, linear.width) { row, col ->
                val x = col.toDouble() / linear.width  // 0.0 to 1.0 (left to right)
                val y = row.toDouble() / linear.height  // 0.0 to 1.0 (top to bottom)
                val originalValue = linear[channel][row, col]
                val rampValue = when (channel) {
                    Channel.Red -> x * 0.25  // Left-to-right ramp
                    Channel.Green -> y * 0.25  // Top-to-bottom ramp
                    Channel.Blue -> (x + y) / 2.0 * 0.25  // Diagonal ramp
                    else -> 0.0  // Other channels don't get a gradient
                }
                (originalValue + rampValue).coerceIn(0.0, 1.0)
            }
            matrix
        }
        ImageWriter.write(gradientImage, docsImagesDir.resolve("enhance_gradient_baseline.png"))
        return gradientImage
    }

    private fun writeDocImagePair(stepName: String, before: Image, after: Image) {
        val beforeFile = docsImagesDir.resolve("enhance_${stepName}_before.png")
        val afterFile = docsImagesDir.resolve("enhance_${stepName}_after.png")
        ImageWriter.write(before, beforeFile)
        ImageWriter.write(after, afterFile)
        assertTrue(beforeFile.exists(), "Before file should exist: $beforeFile")
        assertTrue(afterFile.exists(), "After file should exist: $afterFile")
        val beforeRead = ImageReader.read(beforeFile)
        val afterRead = ImageReader.read(afterFile)
        assertEquals(100, beforeRead.width, "Before image width")
        assertEquals(100, beforeRead.height, "Before image height")
        assertEquals(100, afterRead.width, "After image width")
        assertEquals(100, afterRead.height, "After image height")
        val hasDifference = before.channels.any { channel ->
            (0 until before.height).any { y ->
                (0 until before.width).any { x ->
                    before.getPixel(x, y, channel) != after.getPixel(x, y, channel)
                }
            }
        }
        assertTrue(hasDifference, "Before and after images should differ for step: $stepName")
    }

    @Test
    fun docRemoveBackground() {
        val before = createGradientBaseline()
        // Use fix points at the corners to estimate the background gradient
        val fixPoints = before.createFixPointFourCorners(distance = 10)
        val fixPointValues = before.getFixPointValues(fixPoints, medianRadius = 5)
        val background = before.interpolate(fixPointValues)
        val after = before - background + 0.10  // Subtract background and add back a neutral sky value
        writeDocImagePair("removebackground", before, after)
    }

    @Test
    fun docExtractStars() {
        val before = createStretchedBaseline()
        
        // Set up test environment using inherited pattern
        initTestRun()
        createRandomAstroImages(testDir, "light", 1, addBiasNoise = false)
        
        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Average),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        extractStars = ExtractStarsConfig(
                            starMaskAlgorithm = StarMaskAlgorithm.FwhmEllipse,
                            inpaint = InpaintAlgorithm.Erosion,
                            starImageAlgorithm = StarImageAlgorithm.Subtract,
                            starsBranch = BranchConfig(
                                name = "stars",
                                steps = mutableListOf()
                            ),
                            backgroundBranch = BranchConfig(
                                name = "background",
                                steps = mutableListOf()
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
        
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()
        
        // Read the output image
        val outputDir = testDir.resolve("astro-process/output")
        val outputFiles = outputDir.listFiles() ?: emptyArray()
        require(outputFiles.isNotEmpty()) { "Output directory should contain files" }
        val after = ImageReader.read(outputFiles.first())
        
        writeDocAfterImage("extractstars", before, after)
    }

    @Test
    fun docRemoveStars() {
        val before = createStretchedBaseline()
        
        // Set up test environment using inherited pattern
        initTestRun()
        createRandomAstroImages(testDir, "light", 1, addBiasNoise = false)
        
        val config = ProcessConfig(
            format = FormatConfig(
                inputImageExtension = "png",
                outputImageExtension = "png",
                debayer = DebayerConfig(enabled = false)
            ),
            calibrate = CalibrateConfig(enabled = false),
            normalizeBackground = NormalizeBackgroundConfig(enabled = false),
            align = AlignConfig(),
            stack = StackConfig(algorithm = StackAlgorithm.Average),
            enhance = EnhanceConfig(
                steps = mutableListOf(
                    EnhanceStepConfig(
                        removeStars = RemoveStarsConfig(
                            factor = 1.0,
                            inpaint = InpaintAlgorithm.Erosion
                        )
                    )
                )
            ),
            output = OutputFormatConfig(
                outputName = "test_output",
                outputImageExtensions = mutableListOf("png"),
            )
        )
        
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAstro()
        
        // Read the output image
        val outputDir = testDir.resolve("astro-process/output")
        val outputFiles = outputDir.listFiles() ?: emptyArray()
        require(outputFiles.isNotEmpty()) { "Output directory should contain files" }
        val after = ImageReader.read(outputFiles.first())
        
        writeDocAfterImage("removestars", before, after)
    }

    @Test
    fun docHighDynamicRange() {
        val stretched = createStretchedBaseline()
        val sigmoid = stretched.stretchSigmoidLike()
        val linear = createLinearBaseline()
        val after = highDynamicRange(listOf({ linear }, { stretched }, { sigmoid }))
        writeDocAfterImage("highdynamicrange", stretched, after)
    }
}
