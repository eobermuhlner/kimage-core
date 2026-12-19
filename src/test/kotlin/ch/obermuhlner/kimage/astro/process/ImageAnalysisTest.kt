package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The `stars` command reports the star quality of every frame and the best reference frame.
 */
class ImageAnalysisTest : AbstractAstroProcessIntegrationTest() {

    private fun initRealisticTestRun() {
        width = 150
        height = 150
        satelliteTrailProbability = 0.0
        initTestRun()
    }

    @Test
    fun `reports quality of every frame and selects the sharpest as best`() {
        initRealisticTestRun()
        createRandomAstroImages(testDir, "light", 4, starWidthForFrame = { index -> if (index == 2) 0.4 else 0.9 })
        val process = AstroProcess(ProcessConfig(format = FormatConfig(inputImageExtension = "png", debayer = DebayerConfig(enabled = false))))
        process.workingDirectory = testDir

        val analysis = process.imageAnalysis()

        assertEquals(listOf("light1", "light2", "light3", "light4"), analysis.frames.map { it.first.nameWithoutExtension })
        for ((file, quality) in analysis.frames) {
            assertTrue(quality.starCount > 0, "$file should have stars")
            assertTrue(quality.fwhm > 0.0, "$file should have a FWHM: $quality")
        }
        assertEquals("light2", analysis.best!!.nameWithoutExtension)
    }

    @Test
    fun `analyzes color filter array frames when debayer is enabled`() {
        initRealisticTestRun()
        createRandomAstroImages(testDir, "light", 3, bayerPattern = BayerPattern.RGGB, starWidthForFrame = { index -> if (index == 3) 0.4 else 0.9 })
        val process = AstroProcess(ProcessConfig(format = FormatConfig(inputImageExtension = "png", debayer = DebayerConfig(enabled = true, bayerPattern = BayerPattern.RGGB))))
        process.workingDirectory = testDir

        val analysis = process.imageAnalysis()

        assertEquals(3, analysis.frames.size)
        assertEquals("light3", analysis.best!!.nameWithoutExtension)
    }

    @Test
    fun `reports frames that would be rejected`() {
        initRealisticTestRun()
        createRandomAstroImages(testDir, "light", 5, starWidthForFrame = { index -> if (index == 4) 2.5 else 0.5 })
        val process = AstroProcess(ProcessConfig(format = FormatConfig(inputImageExtension = "png", debayer = DebayerConfig(enabled = false))))
        process.workingDirectory = testDir

        val analysis = process.imageAnalysis()

        assertEquals(listOf("light4"), analysis.rejected.keys.map { it.nameWithoutExtension })
        assertTrue(analysis.best!!.nameWithoutExtension != "light4")
    }

    @Test
    fun `reports no rejected frames when rejection is disabled`() {
        initRealisticTestRun()
        createRandomAstroImages(testDir, "light", 5, starWidthForFrame = { index -> if (index == 4) 2.5 else 0.5 })
        val process = AstroProcess(ProcessConfig(
            format = FormatConfig(inputImageExtension = "png", debayer = DebayerConfig(enabled = false)),
            align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        ))
        process.workingDirectory = testDir

        val analysis = process.imageAnalysis()

        assertTrue(analysis.rejected.isEmpty())
    }
}
