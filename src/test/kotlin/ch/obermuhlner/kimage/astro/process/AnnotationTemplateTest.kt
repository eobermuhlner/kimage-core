package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.ColorTheme
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.MarkerLabelStyle
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/** Plain annotation (title, subtitle, frame) is on in every template; plate solving is a commented block to enable per image set. */
class AnnotationTemplateTest {

    private val names = listOf(
        "mono-rgb", "osc-broadband", "osc-small-object", "starless",
        "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-starnet",
        "osc-narrowband-ha-oiii-sii", "osc-narrowband-ha-oiii-sii-starnet",
    )

    private fun load(text: String) = Yaml().loadAs(text, ProcessConfig::class.java)

    @Test
    fun `templates annotate with the target name and without placeholder text`() {
        for (name in names) {
            val config = load(WorkflowRegistry.loadFromClasspath(name))
            assertTrue(config.annotate.enabled, name)
            assertTrue(config.annotate.decorate.enabled, name)
            assertEquals("{targetName}", config.annotate.decorate.title, name)
            assertEquals("{integration}", config.annotate.decorate.subtitle, name)
            assertEquals("", config.annotate.decorate.text, name)
            assertEquals(ColorTheme.Aurora, config.annotate.decorate.colorTheme, name)
        }
    }

    @Test
    fun `templates do not plate solve by default`() {
        for (name in names) {
            val config = load(WorkflowRegistry.loadFromClasspath(name))
            assertFalse(config.platesolve.enabled, name)
        }
    }

    @Test
    fun `uncommenting the plate solving block enables the markers and the grid`() {
        val keys = "(platesolve|platesolveType|enabled|executable|coordinates|platesolveMarkers|grid|ticks|labels|scaleBar|magnitude):"
        val uncomment = Regex("(?m)^( {0,4})#(?=( {0,2})$keys)")
        for (name in names) {
            val text = WorkflowRegistry.loadFromClasspath(name)
            assertTrue("#platesolve:" in text, name)
            val config = load(uncomment.replace(text, "$1"))
            assertTrue(config.platesolve.enabled, name)
            assertEquals(PlatesolveType.Astap, config.platesolve.platesolveType, name)
            assertTrue(config.annotate.decorate.coordinates.grid, name)
            assertTrue(config.annotate.decorate.coordinates.scaleBar, name)
            assertTrue(config.annotate.decorate.platesolveMarkers.enabled, name)
        }
    }

    @Test
    fun `uncommenting colorThemes writes Aurora and Paper`() {
        for (name in names) {
            val text = WorkflowRegistry.loadFromClasspath(name)
            assertEquals(listOf(ColorTheme.Aurora), load(text).annotate.decorate.resolveColorThemes(), name)
            val config = load(text.replace("    #colorThemes:", "    colorThemes:"))
            assertEquals(listOf(ColorTheme.Aurora, ColorTheme.Paper), config.annotate.decorate.resolveColorThemes(), name)
        }
    }

    @Test
    fun `template comments list exactly the existing themes and label styles`() {
        fun values(text: String, key: String) =
            Regex("(?m)^ *$key:.*#[^:]*: (.*)$").find(text)!!.groupValues[1].trim().split(", ")
        for (name in names) {
            val text = WorkflowRegistry.loadFromClasspath(name)
            assertEquals(ColorTheme.entries.map { it.name }.toSet(), values(text, "colorTheme").toSet(), name)
            assertEquals(MarkerLabelStyle.entries.map { it.name }.toSet(), values(text, "markerLabelStyle").toSet(), name)
        }
    }
}
