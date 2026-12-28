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
        for (name in listOf("osc-broadband", "osc-narrowband-ha-oiii-sii", "osc-small-object", "mono-rgb")) {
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
            assertEquals(0.6, steps.last().highDynamicRange!!.finalShoulder, name)

            val all = config.enhance.steps.filter { it.enabled }
            val background = all.single { it.type == EnhanceStepType.RemoveBackground }.removeBackground!!
            assertEquals(BackgroundMethod.Polynomial, background.method, name)
            assertEquals(2, background.degree, name)
            assertTrue(all.indexOfFirst { it.type == EnhanceStepType.RemoveBackground } < all.indexOfFirst { it.type == EnhanceStepType.LinearPercentile }, name)
            val afterHdr = all[all.indexOfFirst { it.type == EnhanceStepType.HighDynamicRange } + 1]
            assertEquals(1.3, afterHdr.saturation?.factor, name)
        }
    }

    @Test
    fun `hoo workflow balances oiii to ha on linear data and stretches once without clipping`() {
        val config = Yaml().loadAs(WorkflowRegistry.loadFromClasspath("osc-narrowband-ha-oiii"), ProcessConfig::class.java)
        val steps = config.enhance.steps.filter { it.enabled }
        val types = steps.map { it.type }

        assertEquals(1, types.count { it == EnhanceStepType.TargetStretch })
        assertTrue(EnhanceStepType.HighDynamicRange !in types)
        assertTrue(EnhanceStepType.Whitebalance !in types)

        val balance = steps.indexOfFirst { it.type == EnhanceStepType.RemapChannels }
        assertTrue(balance in 0 until types.indexOf(EnhanceStepType.TargetStretch), "remap before the stretch")
        assertTrue(types.indexOf(EnhanceStepType.RemoveBackground) < balance)

        val oiii = steps[balance].remapChannels!!.signals["oiii"]!!.expression!!
        assertTrue("p999(ha)" in oiii && "p999(oiiiRaw)" in oiii, oiii)
        assertEquals(1.0, steps[balance].remapChannels!!.red["ha"])
        assertEquals(1.0, steps[balance].remapChannels!!.green["oiii"])
        assertEquals(1.0, steps[balance].remapChannels!!.blue["oiii"])
        assertTrue(steps.single { it.type == EnhanceStepType.TargetStretch }.targetStretch!!.targetHighlight!! <= 0.9)
    }

    @Test
    fun `osc broadband workflows calibrate the star colors between background removal and the first stretch`() {
        for (name in listOf("osc-broadband", "osc-small-object")) {
            val config = Yaml().loadAs(WorkflowRegistry.loadFromClasspath(name), ProcessConfig::class.java)
            val steps = config.enhance.steps.filter { it.enabled }
            val types = steps.map { it.type }

            val whitebalance = steps.single { it.type == EnhanceStepType.Whitebalance }.whitebalance!!
            assertTrue(whitebalance.enabled, name)
            assertEquals(WhitebalanceType.Stars, whitebalance.type, name)
            val index = types.indexOf(EnhanceStepType.Whitebalance)
            assertEquals(listOf(EnhanceStepType.RemoveBackground, EnhanceStepType.Whitebalance, EnhanceStepType.LinearPercentile),
                types.subList(index - 1, index + 2), name)
            assertEquals("3.0.0", config.version, name)
        }
    }

    @Test
    fun `workflows that are not for osc broadband data keep the local white balance`() {
        for (name in listOf("mono-rgb", "starless")) {
            val config = Yaml().loadAs(WorkflowRegistry.loadFromClasspath(name), ProcessConfig::class.java)
            val whitebalance = config.enhance.steps.single { it.enabled && it.type == EnhanceStepType.Whitebalance }.whitebalance!!
            assertEquals(WhitebalanceType.Local, whitebalance.type, name)
        }
    }
}
