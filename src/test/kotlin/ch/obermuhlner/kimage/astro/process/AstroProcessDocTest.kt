package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.stretchAsinh
import ch.obermuhlner.kimage.astro.color.stretchAutoSTF
import ch.obermuhlner.kimage.astro.color.stretchGHS
import ch.obermuhlner.kimage.astro.color.stretchLinearPercentile
import ch.obermuhlner.kimage.astro.color.stretchSigmoidLike
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.noise.reduceNoiseUsingMultiScaleMedianTransformOverAllChannels
import ch.obermuhlner.kimage.core.image.noise.tgvDenoise
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.io.File

class AstroProcessDocTest : AbstractAstroProcessIntegrationTest() {

    companion object {
        private val docsImagesDir = File("docs/images")

        @JvmStatic
        @BeforeAll
        fun setUpDocsDirectory() {
            docsImagesDir.mkdirs()
        }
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
}
