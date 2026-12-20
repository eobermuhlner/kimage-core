package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/** The workflow templates combine several stretches of the same image with highDynamicRange. */
class WorkflowStretchTest {

    @Test
    fun `workflows stretch with six exposures for highDynamicRange and no stretch after it`() {
        val stretchTypes = setOf(EnhanceStepType.LinearPercentile, EnhanceStepType.AutoStretch, EnhanceStepType.Sigmoid, EnhanceStepType.HighDynamicRange, EnhanceStepType.TargetStretch)
        for (name in listOf("osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-sii", "osc-small-object", "mono-rgb")) {
            val config = Yaml().loadAs(WorkflowRegistry.loadFromClasspath(name), ProcessConfig::class.java)
            val steps = config.enhance.steps.filter { it.enabled && it.type in stretchTypes }

            val expected = listOf(EnhanceStepType.LinearPercentile, EnhanceStepType.AutoStretch) +
                    List(4) { EnhanceStepType.Sigmoid } + EnhanceStepType.HighDynamicRange
            assertEquals(expected, steps.map { it.type }, name)
            assertEquals(List(6) { true } + false, steps.map { it.addToHighDynamicRange }, name)
            assertEquals(0.1, steps[1].autoStretch!!.targetBackground, name)
            assertEquals(0.1, steps.last().highDynamicRange!!.skyTarget, name)
            assertEquals(0.75, steps.last().highDynamicRange!!.objectTarget, name)
        }
    }
}
