package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

class PreviewDefaultsTest {

    private val templates = listOf(
        "mono-rgb",
        "osc-broadband",
        "osc-narrowband-ha-oiii",
        "osc-narrowband-ha-oiii-sii",
        "osc-narrowband-ha-oiii-sii-starnet",
        "osc-narrowband-ha-oiii-starnet",
        "osc-small-object",
        "starless",
    )

    private fun load(template: String): ProcessConfig =
        Yaml().loadAs(WorkflowRegistry.loadFromClasspath(template), ProcessConfig::class.java)

    @Test
    fun `previews are disabled by default`() {
        assertFalse(AutoStretchPreviewConfig().enabled)
        assertFalse(ProcessConfig().calibrate.autoStretchPreview.enabled)
        assertFalse(ProcessConfig().align.autoStretchPreview.enabled)
        assertFalse(ProcessConfig().stack.autoStretchPreview.enabled)
    }

    @Test
    fun `init templates enable only the stack preview`() {
        for (template in templates) {
            val config = load(template)
            assertTrue(config.stack.autoStretchPreview.enabled, "$template: stack preview")
            assertFalse(config.calibrate.autoStretchPreview.enabled, "$template: calibrate preview")
            assertFalse(config.align.autoStretchPreview.enabled, "$template: align preview")
        }
    }
}
