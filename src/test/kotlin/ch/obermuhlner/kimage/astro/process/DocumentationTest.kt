package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.remap.SignalSpec
import ch.obermuhlner.kimage.core.image.remap.remapChannels
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.io.File

/** The user documentation: `README.md` and the guides in `docs`. */
internal object Documentation {
    val files: List<File> = listOf(File("README.md")) +
            File("docs").listFiles { file -> file.extension == "md" }.orEmpty().sortedBy { it.name }

    fun text(file: File): String = file.readText().replace("\r\n", "\n")

    /** The text of all files. */
    val text: String by lazy { files.joinToString("\n") { text(it) } }

    /** The text without code blocks. */
    private fun prose(text: String): String =
        text.replace(Regex("""^ *```.*?^ *```""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)), "")

    /** The anchors that GitHub creates for the headings. */
    fun anchors(file: File): Set<String> =
        Regex("""^#{1,6} (.+)$""", RegexOption.MULTILINE).findAll(prose(text(file))).map { match ->
            match.groupValues[1].trim().lowercase().replace(Regex("""[^\p{L}\p{N}_\- ]"""), "").replace(' ', '-')
        }.toSet()

    fun links(file: File): List<String> =
        Regex("""\]\(([^)\s]+)\)|src="([^"]+)"""").findAll(prose(text(file)))
            .map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.toList()
}

/** Checks all examples and links of the documentation. */
class DocumentationTest {

    private class Example(val place: String, val text: String)

    private fun examples(): List<Example> = Documentation.files.flatMap { file ->
        val text = Documentation.text(file)
        Regex("""^( *)```yaml\n(.*?)\n\1```""", setOf(RegexOption.MULTILINE, RegexOption.DOT_MATCHES_ALL)).findAll(text).map {
            Example("${file.name}:${text.substring(0, it.range.first).count { c -> c == '\n' } + 1}", it.groupValues[2].trimIndent())
        }
    }

    private fun load(example: Example): ProcessConfig? {
        val first = example.text.lines().first { it.isNotBlank() && !it.trimStart().startsWith("#") }
        if (first.startsWith("gallery:")) { // the global configuration of the user
            Yaml().loadAs(example.text, GlobalConfig::class.java)
            return null
        }
        val text = if (first.startsWith("- ")) "enhance:\n  steps:\n" + example.text.prependIndent("    ") else example.text
        return Yaml().loadAs(text, ProcessConfig::class.java)
    }

    private fun allSteps(steps: List<EnhanceStepConfig>, branches: List<BranchConfig>?): List<EnhanceStepConfig> =
        steps + branches.orEmpty().flatMap { allSteps(it.steps, it.branches) }

    @Test
    fun `all examples are valid configurations`() {
        val problems = examples().mapNotNull { example ->
            runCatching { load(example) }.exceptionOrNull()?.let { "${example.place}: ${it.message?.lines()?.takeLast(4)}" }
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test
    fun `all remapChannels examples use known signals`() {
        val image = MatrixImage(2, 2)
        val problems = examples().flatMap { example ->
            val config = runCatching { load(example) }.getOrNull() ?: return@flatMap emptyList<String>()
            allSteps(config.enhance.steps, config.enhance.branches).mapNotNull { it.remapChannels }.mapNotNull { remap ->
                val signals = remap.signals.mapValues { SignalSpec(it.value.from, null, it.value.expression) }
                val weights = mapOf(Channel.Red to remap.red, Channel.Green to remap.green, Channel.Blue to remap.blue)
                runCatching { image.remapChannels(signals, weights) }.exceptionOrNull()?.let { "${example.place}: ${it.message}" }
            }
        }
        assertTrue(problems.isEmpty(), problems.joinToString("\n"))
    }

    @Test
    fun `all relative links and anchors exist`() {
        val problems = Documentation.files.flatMap { file ->
            Documentation.links(file).filter { !it.startsWith("http") }.mapNotNull { link ->
                val target = if (link.startsWith("#")) file else File(file.absoluteFile.parentFile, link.substringBefore('#'))
                val anchor = link.substringAfter('#', "")
                when {
                    !target.exists() -> "${file.name}: missing file $link"
                    anchor.isNotEmpty() && anchor !in Documentation.anchors(target) -> "${file.name}: missing anchor $link"
                    else -> null
                }
            }
        }
        assertEquals(emptyList<String>(), problems)
    }

    @Test
    fun `the mask algorithm example shows the default star threshold`() {
        val example = examples().first { "starMaskAlgorithm: FwhmEllipse" in it.text }
        val step = load(example)!!.enhance.steps.mapNotNull { it.extractStars }.single()
        assertEquals(ExtractStarsConfig().starThreshold, step.starThreshold)
    }

    @Test
    fun `all images are used`() {
        val unused = File("docs/images").listFiles()!!.map { it.name }.filter { it !in Documentation.text }
        assertEquals(emptyList<String>(), unused.sorted())
    }
}
