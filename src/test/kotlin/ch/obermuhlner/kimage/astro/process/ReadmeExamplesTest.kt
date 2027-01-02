package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.io.File

/** Checks that the YAML examples of the README about several nights, matching and named sources are valid configurations. */
class ReadmeExamplesTest {

    private val readme = File("README.md").readText().replace("\r\n", "\n")

    /** The text below [heading] up to the next heading of the same or a higher level. */
    private fun section(heading: String): String {
        val lines = readme.lines()
        val start = lines.indexOf(heading)
        assertTrue(start >= 0, "README has no heading '$heading'")
        val level = heading.takeWhile { it == '#' }.length
        var code = false
        return lines.drop(start + 1).takeWhile { line ->
            if (line.trimStart().startsWith("```")) code = !code
            code || !Regex("#{1,$level} .*").matches(line)
        }.joinToString("\n")
    }

    /** The YAML examples of a section, loaded like `kimage-astro-process.yaml`. */
    private fun examples(heading: String): List<ProcessConfig> =
        Regex("""^( *)```yaml\n(.*?)\n\1```""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL))
            .findAll(section(heading))
            .map { Yaml().loadAs(it.groupValues[2].trimIndent(), ProcessConfig::class.java) }
            .toList()

    @Test
    fun `the annotation color example is valid and lists all colors and themes`() {
        val (themesExample, colorsExample) = examples("### Annotation Colors").also { assertEquals(2, it.size) }
        assertEquals(listOf("Aurora", "Paper"), themesExample.annotate.decorate.resolveColorThemes().map { it.name })
        val decorate = colorsExample.annotate.decorate
        assertEquals(decorate.colorTheme.colors, decorate.resolveColors(), "the example shows the colors of its theme")
        val colors = decorate.colors
        assertTrue(listOf(colors.background, colors.title, colors.text, colors.accent, colors.secondary, colors.frame, colors.grid, colors.shadow, colors.overlay).none { it == null })
        for (theme in ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.ColorTheme.entries) {
            assertTrue("`${theme.name}`" in section("### Annotation Colors"), theme.name)
        }
    }

    @Test
    fun `examples of several nights are valid`() {
        val examples = examples("### Several Nights of One Target") + examples("### Sessions Configuration")
        assertEquals(4, examples.size)
        for (example in examples) assertEquals(2, example.sessions?.size)
        assertTrue(examples[1].stack.matchFrames.scale, "different exposure times need matchFrames.scale")
        assertTrue(examples[2].stack.matchFrames.scale, "outlier rejection of long runs needs matchFrames.scale")
    }

    @Test
    fun `the stacking reference with matchFrames is valid`() {
        val example = examples("### Stacking Configuration").single()
        assertEquals(StackConfig().matchFrames, example.stack.matchFrames)
    }

    @Test
    fun `examples of named sources are valid`() {
        val examples = examples(NAMED_SOURCES)
        val withSources = examples.filter { it.sources != null }
        assertEquals(3, withSources.size, "narrowband, exposure brackets and finished stacks of several nights")
        for (example in withSources) {
            val available = example.sources!!.map { it.name } + "main"
            for (steps in listOf(example.enhance.steps) + example.enhance.branches.orEmpty().map { it.steps }) {
                for (step in steps) {
                    val used = listOfNotNull(step.compositeChannels?.red, step.compositeChannels?.green, step.compositeChannels?.blue, step.mergeWith?.image) +
                            step.stackSources?.images.orEmpty()
                    assertTrue(available.containsAll(used), "$used must be in $available")
                }
            }
            for (source in example.sources!!) {
                assertEquals(SourceConfig(name = source.name), source, "all settings except the name have no effect")
            }
        }
        assertTrue(examples.any { it.sessions != null }, "several nights are stacked with sessions")
    }

    @Test
    fun `the example of combineLuminance is valid`() {
        val example = examples("### Luminance from Another Stack — `combineLuminance`").single()
        val step = example.enhance.steps.mapNotNull { it.combineLuminance }.single()
        assertEquals(example.sources!!.single().name, step.image)
        assertEquals(CombineLuminanceConfig(image = "ha", strength = 0.5, matchBrightness = true, saturation = 1.15), step)
    }

    @Test
    fun `named sources are described as they work`() {
        assertFalse(readme.contains("runs its own calibrate/align/stack pipeline"))
        assertFalse(readme.contains("Exposure time is read from the FITS `EXPTIME` header"))
        assertFalse(readme.contains("Include only FITS files with EXPTIME"))
        val section = section(NAMED_SOURCES)
        for (text in listOf("must already exist", "not aligned to each other", "astro-process/<name>/stacked", "#several-nights-of-one-target", "#different-exposure-times")) {
            assertTrue(section.contains(text), "README does not mention '$text' in $NAMED_SOURCES")
        }
        for (key in listOf("minExposureSeconds", "maxExposureSeconds")) {
            assertNotNull(Regex("""^  $key: null .*has no effect""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)).find(readme), key)
            assertTrue(Regex("`$key`[^.]*no effect").containsMatchIn(section), key)
        }
    }

    private companion object {
        const val NAMED_SOURCES = "### Named Sources — Combine Existing Stacks"
    }
}
