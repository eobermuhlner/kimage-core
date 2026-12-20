package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.color.StretchLook
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/** The workflow templates stretch in one step towards a target instead of a fixed chain of stretches. */
class WorkflowStretchTest {

    @Test
    fun `workflows use a natural targetStretch`() {
        for (name in listOf("osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-sii", "osc-small-object", "mono-rgb")) {
            val config = Yaml().loadAs(WorkflowRegistry.loadFromClasspath(name), ProcessConfig::class.java)
            val steps = config.enhance.steps.filter { it.enabled }

            val stretchSteps = steps.map { it.type }.filter {
                it in setOf(EnhanceStepType.LinearPercentile, EnhanceStepType.AutoStretch, EnhanceStepType.Sigmoid, EnhanceStepType.HighDynamicRange, EnhanceStepType.TargetStretch)
            }
            assertEquals(listOf(EnhanceStepType.TargetStretch), stretchSteps, name)
            assertEquals(StretchLook.Natural, steps.single { it.type == EnhanceStepType.TargetStretch }.targetStretch!!.look, name)
        }
    }
}
