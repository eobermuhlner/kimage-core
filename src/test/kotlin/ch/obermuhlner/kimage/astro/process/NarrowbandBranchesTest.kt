package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/** The synthetic SII of a dual-band camera is only useful as a colour in the SHO palette, not as an image of its own. */
class NarrowbandBranchesTest {

    private fun branchNames(workflow: String): List<String> =
        Yaml().loadAs(WorkflowRegistry.loadFromClasspath(workflow), ProcessConfig::class.java).enhance.branches!!.map { it.name }

    @Test
    fun `ha oiii workflow keeps the real channels and the SHO dominance palette`() {
        assertEquals(listOf("HOO", "Ha", "Oiii", "SHO Dominance"), branchNames("osc-narrowband-ha-oiii"))
    }

    @Test
    fun `ha oiii starnet workflow keeps the HOO and the SHO dominance palette`() {
        assertEquals(listOf("HOO", "SHO Dominance"), branchNames("osc-narrowband-ha-oiii-starnet"))
    }
}
