package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** A run that needs StarNet++ must fail at the start, not hours later in the enhance stage. */
class StarNetAvailabilityTest {

    @TempDir
    lateinit var dir: File

    private fun starNetStep(executable: String?) = EnhanceStepConfig(
        extractStars = ExtractStarsConfig(starImageAlgorithm = StarImageAlgorithm.StarNet, starnetExecutable = executable)
    )

    private fun failureOf(config: ProcessConfig): String {
        val process = AstroProcess(config)
        process.workingDirectory = dir
        return assertThrows<IllegalStateException> { process.processAstro() }.message!!
    }

    private val missing get() = dir.resolve("does-not-exist/starnet++.exe").absolutePath

    @Test
    fun `processAstro fails at the start if a common step needs StarNet but it is not found`() {
        val config = ProcessConfig(enhance = EnhanceConfig(steps = mutableListOf(starNetStep(missing))))

        val message = failureOf(config)

        assertTrue("StarNet++" in message, message)
        assertTrue("starnetExecutable" in message, message)
    }

    @Test
    fun `processAstro finds a StarNet step inside a branch and inside the branches of extractStars`() {
        val nested = EnhanceStepConfig(
            extractStars = ExtractStarsConfig(
                backgroundBranch = BranchConfig(name = "background", steps = mutableListOf(starNetStep(missing)))
            )
        )
        val config = ProcessConfig(
            enhance = EnhanceConfig(
                branches = mutableListOf(
                    BranchConfig(name = "outer", branches = mutableListOf(BranchConfig(name = "inner", steps = mutableListOf(nested))))
                )
            )
        )

        assertTrue("StarNet++" in failureOf(config))
    }

    @Test
    fun `processAstro does not complain about StarNet if it is found`() {
        val exe = dir.resolve("starnet++.exe").also { it.writeText("fake") }
        val config = ProcessConfig(enhance = EnhanceConfig(steps = mutableListOf(starNetStep(exe.absolutePath))))

        val message = failureOf(config)

        assertFalse("StarNet++" in message, message)
    }

    @Test
    fun `processAstro does not check for StarNet if no step uses it`() {
        val config = ProcessConfig(enhance = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(extractStars = ExtractStarsConfig()))))

        val message = failureOf(config)

        assertFalse("StarNet++" in message, message)
    }
}
