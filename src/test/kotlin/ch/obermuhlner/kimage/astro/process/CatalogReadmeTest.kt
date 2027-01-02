package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Checks that the documentation describes the white balance type `Catalog` with the defaults of [WhitebalanceConfig]. */
class CatalogReadmeTest {

    private val readme = Documentation.text
    private val defaults = WhitebalanceConfig()

    /** The block of `stack.matchFrames`, which has its own key `minStars`. */
    private val matchFramesBlock = Regex("""^  matchFrames:.*\R(?: {4}.*\R)+""", RegexOption.MULTILINE)

    private val documented = mapOf(
        "minStars" to defaults.minStars.toString(),
        "catalogMinMagnitude" to defaults.catalogMinMagnitude.toString(),
        "catalogMaxMagnitude" to defaults.catalogMaxMagnitude.toString(),
        "catalogMatchRadius" to defaults.catalogMatchRadius.toString(),
        "catalogClippingSigma" to defaults.catalogClippingSigma.toString(),
        "starSigma" to defaults.starSigma.toString(),
        "starApertureRadius" to defaults.starApertureRadius.toString(),
        "valueRangeMax" to defaults.valueRangeMax.toString(),
    )

    @Test
    fun everyCatalogParameterIsDocumentedWithItsDefault() {
        for ((key, default) in documented) {
            val values = Regex("""^\s*#?\s*${key}:\s*([^\s#]+)""", RegexOption.MULTILINE)
                .findAll(readme.replace(matchFramesBlock, "")).map { it.groupValues[1] }.toList()
            assertTrue(values.isNotEmpty(), "The documentation has no example line for $key")
            for (value in values) {
                assertEquals(default.toDouble(), value.toDouble(), 0.0, "The documentation default of $key")
            }
        }
    }

    @Test
    fun matchFramesIsDocumentedWithItsDefaults() {
        val block = matchFramesBlock.findAll(readme).single().value
        val matchFrames = MatchFramesConfig()
        assertTrue(Regex("""\n    scale: ${matchFrames.scale}\b""").containsMatchIn(block), block)
        assertTrue(Regex("""\n    gradient: ${matchFrames.gradient}\b""").containsMatchIn(block), block)
        assertTrue(Regex("""\n    minStars: ${matchFrames.minStars}\b""").containsMatchIn(block), block)
    }

    @Test
    fun catalogTypeDescribesRequirementsAndFailureBehaviour() {
        val start = readme.indexOf("type: Catalog")
        assertTrue(start >= 0, "The documentation has no example with type: Catalog")
        val section = readme.substring(start, minOf(readme.length, start + 6000))
        for (word in listOf("plate solution", "network", "cache", "warning", "not changed")) {
            assertTrue(section.contains(word, ignoreCase = true), "The documentation Catalog section does not mention '$word'")
        }
    }
}
