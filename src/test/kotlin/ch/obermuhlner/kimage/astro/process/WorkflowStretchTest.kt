package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/** The workflow templates combine several stretches of the same image with highDynamicRange. */
class WorkflowStretchTest {

    @Test
    fun `workflows stretch with seven exposures for highDynamicRange and no stretch after it`() {
        val stretchTypes = setOf(EnhanceStepType.LinearPercentile, EnhanceStepType.AutoStretch, EnhanceStepType.Sigmoid, EnhanceStepType.HighDynamicRange, EnhanceStepType.TargetStretch)
        for (name in listOf("osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-sii", "osc-small-object", "mono-rgb")) {
            val config = Yaml().loadAs(WorkflowRegistry.loadFromClasspath(name), ProcessConfig::class.java)
            val steps = config.enhance.steps.filter { it.enabled && it.type in stretchTypes }

            val expected = listOf(EnhanceStepType.LinearPercentile, EnhanceStepType.AutoStretch) +
                    List(6) { EnhanceStepType.Sigmoid } + EnhanceStepType.HighDynamicRange
            assertEquals(expected, steps.map { it.type }, name)
            assertEquals(List(8) { true } + false, steps.map { it.addToHighDynamicRange }, name)
            assertEquals(0.005, steps[1].autoStretch!!.targetBackground, name)
            steps.filter { it.sigmoid != null }.forEach { assertEquals(1.0, it.sigmoid!!.strength, name) }
            assertEquals(0.12, steps.last().highDynamicRange!!.skyTarget, name)
            assertEquals(0.25, steps.last().highDynamicRange!!.darkObjectTarget, name)
            assertEquals(0.02, steps.last().highDynamicRange!!.finalSky, name)
            assertEquals(0.85, steps.last().highDynamicRange!!.finalObject, name)
            assertEquals(1.35, steps.last().highDynamicRange!!.finalGamma, name)
            assertEquals(0.0, steps.last().highDynamicRange!!.finalShoulder, name)

            val all = config.enhance.steps.filter { it.enabled }
            val background = all.single { it.type == EnhanceStepType.RemoveBackground }.removeBackground!!
            assertEquals(BackgroundMethod.Polynomial, background.method, name)
            assertEquals(2, background.degree, name)
            assertTrue(all.indexOfFirst { it.type == EnhanceStepType.RemoveBackground } < all.indexOfFirst { it.type == EnhanceStepType.LinearPercentile }, name)
            val afterHdr = all[all.indexOfFirst { it.type == EnhanceStepType.HighDynamicRange } + 1]
            assertEquals(1.3, afterHdr.saturation?.factor, name)
        }
    }
}
