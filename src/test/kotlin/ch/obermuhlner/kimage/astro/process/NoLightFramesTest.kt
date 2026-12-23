package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

/** `process` must not report success when there is nothing to process. */
class NoLightFramesTest : AbstractAstroProcessIntegrationTest() {

    @Test
    fun `process fails with a clear message when no light frames are found`() {
        initTestRun()
        File(testDir, "notes.txt").writeText("not an image")

        val process = AstroProcess(ProcessConfig())
        process.workingDirectory = testDir

        val e = assertThrows<IllegalStateException> { process.processAstro() }

        assertTrue(e.message!!.contains("No input files found"), e.message)
        assertTrue(e.message!!.contains("inputImageExtension"), e.message)
        assertTrue(e.message!!.contains("inputDirectory"), e.message)
    }
}
