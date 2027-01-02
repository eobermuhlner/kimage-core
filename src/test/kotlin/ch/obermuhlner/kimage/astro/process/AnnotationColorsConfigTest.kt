package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.ColorTheme
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml
import java.io.File
import kotlin.math.roundToInt

class AnnotationColorsConfigTest : AbstractAstroProcessIntegrationTest() {

    private fun load(text: String): DecorationConfig =
        Yaml().loadAs(text, ProcessConfig::class.java).annotate.decorate

    @Test
    fun `without overrides the colors of the theme are used`() {
        for (theme in ColorTheme.entries) {
            assertEquals(theme.colors, DecorationConfig(colorTheme = theme).resolveColors())
        }
    }

    @Test
    fun `overrides replace only the given colors`() {
        val decorate = load("""
            annotate:
              decorate:
                colorTheme: Gold
                colors:
                  accent: "FFb454"
                  background: 000066
        """.trimIndent())

        assertEquals(ColorTheme.Gold.colors.copy(accent = "FFb454", background = "000066"), decorate.resolveColors())
    }

    @Test
    fun `every color can be overridden`() {
        val colors = AnnotationColorsConfig("000001", "000002", "000003", "000004", "000005", "000006", "000007", "000008", "000009")
        val resolved = DecorationConfig(colors = colors).resolveColors()
        assertEquals(
            listOf("000001", "000002", "000003", "000004", "000005", "000006", "000007", "000008", "000009"),
            listOf(resolved.background, resolved.title, resolved.text, resolved.accent, resolved.secondary, resolved.frame, resolved.grid, resolved.shadow, resolved.overlay)
        )
    }

    @Test
    fun `the overlay color follows the text color unless the theme or the configuration sets it`() {
        fun overlay(theme: ColorTheme, colors: AnnotationColorsConfig) =
            DecorationConfig(colorTheme = theme, colors = colors).resolveColors().overlay

        assertEquals("123456", overlay(ColorTheme.Aurora, AnnotationColorsConfig(text = "123456")))
        assertEquals("abcdef", overlay(ColorTheme.Aurora, AnnotationColorsConfig(text = "123456", overlay = "abcdef")))
        assertEquals(ColorTheme.Paper.colors.overlay, overlay(ColorTheme.Paper, AnnotationColorsConfig(text = "123456")))
    }

    @Test
    fun `an invalid color is reported with its key`() {
        for (invalid in listOf("red", "#ffb454", "fff", "", "ffb45g")) {
            val exception = assertThrows(IllegalArgumentException::class.java) {
                DecorationConfig(colors = AnnotationColorsConfig(accent = invalid)).resolveColors()
            }
            assertTrue("annotate.decorate.colors.accent" in exception.message!!, exception.message)
            assertTrue("'$invalid'" in exception.message!!, exception.message)
        }
    }

    @Test
    fun `an invalid color stops both ways of processing before any work`() {
        initTestRun()
        val config = ProcessConfig(
            annotate = AnnotateConfig(enabled = true, decorate = DecorationConfig(enabled = true, colors = AnnotationColorsConfig(grid = "gray")))
        )
        for (run in listOf<(AstroProcess) -> Unit>({ it.processAstro() }, { it.processAstroFromStacked() })) {
            val process = AstroProcess(config)
            process.workingDirectory = testDir
            val exception = assertThrows(IllegalArgumentException::class.java) { run(process) }
            assertTrue("annotate.decorate.colors.grid" in exception.message!!, exception.message)
        }
    }

    @Test
    fun `colorThemes wins over colorTheme`() {
        assertEquals(listOf(ColorTheme.Gold), load("annotate: {decorate: {colorTheme: Gold}}").resolveColorThemes())
        assertEquals(listOf(ColorTheme.Gold), load("annotate: {decorate: {colorTheme: Gold, colorThemes: []}}").resolveColorThemes())
        val decorate = load("annotate: {decorate: {colorTheme: Gold, colorThemes: [Aurora, Paper]}}")
        assertEquals(listOf(ColorTheme.Aurora, ColorTheme.Paper), decorate.resolveColorThemes())
        assertEquals(ColorTheme.Aurora.colors, decorate.resolveColors())
    }

    @Test
    fun `a duplicate in colorThemes stops both ways of processing before any work`() {
        initTestRun()
        val config = ProcessConfig(annotate = AnnotateConfig(enabled = true, decorate = DecorationConfig(
            enabled = true, colorThemes = mutableListOf(ColorTheme.Paper, ColorTheme.Aurora, ColorTheme.Paper))))
        for (run in listOf<(AstroProcess) -> Unit>({ it.processAstro() }, { it.processAstroFromStacked() })) {
            val process = AstroProcess(config)
            process.workingDirectory = testDir
            val exception = assertThrows(IllegalArgumentException::class.java) { run(process) }
            assertTrue("annotate.decorate.colorThemes" in exception.message!! && "Paper" in exception.message!!, exception.message)
        }
    }

    private fun annotateThemes(decorate: DecorationConfig, draw: DrawConfig = DrawConfig()): Pair<AstroProcess, File> {
        initTestRun()
        val config = ProcessConfig(
            annotate = AnnotateConfig(enabled = true, decorate = decorate, draw = draw),
            output = OutputFormatConfig(outputName = "themes_test", outputImageExtensions = mutableListOf("png", "jpg")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        process.processAnnotate(MatrixImage(600, 400), emptyMap(), null, config.annotate, config.output)
        return process to testDir.resolve(config.annotate.annotatedOutputDirectory)
    }

    private fun cornerColor(file: File): String {
        val image = ImageReader.read(file)
        return listOf(Channel.Red, Channel.Green, Channel.Blue).joinToString("") { String.format("%02x", (image.getPixel(1, 1, it) * 255).roundToInt()) }
    }

    @Test
    fun `every theme is written and only the first one uses the colors and the plain name`() {
        val (process, directory) = annotateThemes(DecorationConfig(enabled = true, title = "Title",
            colorThemes = mutableListOf(ColorTheme.Aurora, ColorTheme.Paper, ColorTheme.Gold), colors = AnnotationColorsConfig(background = "204060")))

        assertEquals(setOf("themes_test", "themes_test_Paper", "themes_test_Gold").flatMap { listOf("$it.jpg", "$it.png") }.toSet(),
            directory.list()!!.toSet())
        assertEquals("204060", cornerColor(directory.resolve("themes_test.png")))
        assertEquals("ffffff", cornerColor(directory.resolve("themes_test_Paper.png")))
        assertEquals(ColorTheme.Gold.colors.background, cornerColor(directory.resolve("themes_test_Gold.png")))
        val gallery = testDir.resolve("gallery")
        copyToGallery(testDir, "astro-process/annotated", "astro-process/output", gallery, listOf("png"), emptyList(), process.writtenOutputs.branchByPath)
        assertEquals(listOf("themes_test.png"), gallery.list()!!.filter { !it.startsWith(".") })
    }

    @Test
    fun `the draw steps are applied to every theme`() {
        val draw = DrawConfig(enabled = true, margin = MarginConfig(top = 50))
        val (_, directory) = annotateThemes(DecorationConfig(enabled = true, colorThemes = mutableListOf(ColorTheme.Aurora, ColorTheme.Paper)), draw)

        val sizes = listOf("themes_test.png", "themes_test_Paper.png").map { ImageReader.read(directory.resolve(it)) }.map { it.width to it.height }
        assertEquals(sizes[0], sizes[1])
    }

    @Test
    fun `without decoration only one image is written`() {
        val (_, directory) = annotateThemes(DecorationConfig(enabled = false, colorThemes = mutableListOf(ColorTheme.Aurora, ColorTheme.Paper)))

        assertEquals(setOf("themes_test.png", "themes_test.jpg"), directory.list()!!.toSet())
    }

    @Test
    fun `the annotated image uses the overrides`() {
        initTestRun()
        val config = ProcessConfig(
            annotate = AnnotateConfig(enabled = true, decorate = DecorationConfig(
                enabled = true, colorTheme = ColorTheme.Aurora, colors = AnnotationColorsConfig(background = "204060"))),
            output = OutputFormatConfig(outputName = "colors_test", outputImageExtensions = mutableListOf("png")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir

        val image = process.processAnnotate(MatrixImage(600, 400), emptyMap(), null, config.annotate, config.output)

        val rgb = listOf(Channel.Red, Channel.Green, Channel.Blue).map { (image.getPixel(1, 1, it) * 255).roundToInt() }
        assertEquals(listOf(0x20, 0x40, 0x60), rgb)
    }
}
