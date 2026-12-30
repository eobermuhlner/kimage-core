package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

class GhsConfigYamlTest {

    private fun load(key: String): GHSConfig = Yaml().loadAs(
        "enhance: { steps: [ { generalizedHyperbolicStretch: { $key: 7.0, b: 3.0, SP: 0.2, LP: 0.1, HP: 0.9 } } ] }",
        ProcessConfig::class.java,
    ).enhance.steps.single().generalizedHyperbolicStretch!!

    private val expected = GHSConfig(D = 7.0, b = 3.0, SP = 0.2, LP = 0.1, HP = 0.9)

    @Test
    fun `D is read in upper case as documented`() {
        assertEquals(expected, load("D"))
    }

    @Test
    fun `d of existing configurations is still read`() {
        assertEquals(expected, load("d"))
    }

    @Test
    fun `a dumped configuration can be loaded again`() {
        val config = ProcessConfig()
        config.enhance.steps.add(EnhanceStepConfig(generalizedHyperbolicStretch = expected.copy()))
        // `type` is read only and not part of the configuration
        val dumped = Yaml().dumpAsMap(config.enhance.steps.single().generalizedHyperbolicStretch)
        assertEquals(expected, Yaml().loadAs(dumped, GHSConfig::class.java))
    }
}
