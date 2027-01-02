package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.Resampling
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.io.File

/** Checks that `docs/mosaic.md` documents every key of [MosaicConfig] with its default and a valid example. */
class MosaicReadmeTest {

    private val readme = Documentation.text

    private val heading = "# Mosaic Configuration"

    private fun section(): String {
        val lines = readme.lines()
        val start = lines.indexOf(heading)
        assertTrue(start >= 0, "The documentation has no heading '$heading'")
        var code = false
        return lines.drop(start + 1).takeWhile { line ->
            if (line.trimStart().startsWith("```")) code = !code
            code || !Regex("# .*").matches(line)
        }.joinToString("\n")
    }

    private fun reference(): String =
        Regex("```yaml\n(mosaic:.*?)\n```", RegexOption.DOT_MATCHES_ALL).find(section())?.groupValues?.get(1)
            ?: error("The documentation has no yaml reference starting with 'mosaic:' in $heading")

    @Test
    fun `every mosaic key is documented with its default`() {
        val defaults = MosaicConfig()
        val expected = mapOf(
            "enabled" to defaults.enabled.toString(),
            "panels" to "null",
            "onUnsolvedPanel" to defaults.onUnsolvedPanel.name,
            "normalizeScale" to defaults.normalizeScale.toString(),
            "matchBackground" to defaults.matchBackground.name,
            "outputScale" to defaults.outputScale.toString(),
            "resampling" to defaults.resampling.name,
        )
        val keys = MosaicConfig::class.java.declaredFields.map { it.name }.filter { it != "Companion" }.toSet()
        assertEquals(keys, expected.keys, "a mosaic key was added: document it in docs/mosaic.md and add it here")
        val reference = reference()
        for ((key, default) in expected) {
            val line = reference.lines().firstOrNull { it.trimStart().startsWith("$key:") }
            assertTrue(line != null, "The documentation does not describe mosaic.$key")
            assertEquals(default, line!!.substringAfter(":").trim().substringBefore(" ").trim(), "The documentation default of mosaic.$key")
        }
    }

    @Test
    fun `examples are valid and the recommendations are documented`() {
        val examples = Regex("```yaml\n(.*?)\n```", RegexOption.DOT_MATCHES_ALL).findAll(section())
            .map { Yaml().loadAs(it.groupValues[1], ProcessConfig::class.java) }.toList()
        assertTrue(examples.size >= 2, "reference and at least one example")
        assertFalse(examples[0].mosaic.enabled, "the reference shows the default")
        assertTrue(examples.drop(1).all { it.mosaic.enabled }, "all examples enable the mosaic")
        assertTrue(examples.any { it.mosaic.panels?.size == 2 }, "an example with explicit panels")
        assertTrue(examples.any { it.mosaic.outputScale == 0.5 }, "an example with outputScale")
        assertEquals(Resampling.Lanczos3, examples[0].mosaic.resampling)
        val text = section()
        for (word in listOf("3 frames", "Median", "mosaic-report.tsv", "outputScale", "platesolve", "astro-process/panels")) {
            assertTrue(text.contains(word), "The documentation mosaic section does not mention '$word'")
        }
    }

    @Test
    fun `mosaic building is no longer listed as missing`() {
        val todo = File("TODO.md").readText()
        assertFalse(todo.contains("No mosaic support"), "TODO.md 3.1")
        assertFalse(todo.contains("Cannot assemble multi-panel mosaics"), "TODO.md 3.1")
        val improvements = File("IMPROVEMENTS.md").readText()
        assertTrue(Regex("10\\.6 Mosaic[^\\n]*\\(done\\)").containsMatchIn(improvements), "IMPROVEMENTS.md 10.6 is marked done")
        assertTrue(Regex("Mosaic / Panel Stitching \\(done\\)").containsMatchIn(improvements), "priority matrix is marked done")
    }
}
