package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.ColorTheme
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.Marker
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.MarkerLabelStyle
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.MarkerStyle
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.awt.graphics
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.image.AbstractImageProcessingTest
import kotlin.math.roundToInt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnnotateZoomTest : AbstractImageProcessingTest() {
    override fun getEpsilon(): Double = 1e-3

    @Test
    fun `should annotate empty using defaults`() {
        val image = createAnnotationTestImage()
        val annotateZoom = AnnotateZoom()
        assertReferenceImage("annotate", annotateZoom.annotate(image))
    }

    @Test
    fun `should annotate marker using defaults`() {
        val image = createAnnotationTestImage()
        val annotateZoom = AnnotateZoom()
        annotateZoom.title = "Title"
        annotateZoom.subtitle = "Subtitle"
        annotateZoom.addMarker(Marker(
            "marker1",
            50,
            50,
            30,
            "info1",
            "info2"
        ))
        assertReferenceImage("annotate", annotateZoom.annotate(image))
    }

    @Test
    fun `should annotate multiple markers`() {
        val image = createAnnotationTestImage()
        val annotateZoom = AnnotateZoom()
        annotateZoom.title = "Title"
        annotateZoom.subtitle = "Subtitle"
        annotateZoom.addMarker(Marker(
            "marker1",
            50,
            50,
            30,
            "info1",
            "info2"
        ))
        annotateZoom.addMarker(Marker(
            "marker2",
            50,
            100,
            10,
            "info1",
            ""
        ))
        annotateZoom.addMarker(Marker(
            "marker3",
            200,
            100,
            50,
            "info1",
            ""
        ))
        assertReferenceImage("annotate", annotateZoom.annotate(image))
    }

    @Test
    fun `should annotate marker using all color themes`() {
        val image = createAnnotationTestImage()
        for (colorTheme in ColorTheme.entries) {
            val annotateZoom = AnnotateZoom()
            annotateZoom.title = "Title"
            annotateZoom.subtitle = "Subtitle"
            annotateZoom.text = """
                Text line 1
                Text line 2
            """.trimIndent()
            annotateZoom.setColorTheme(colorTheme)
            annotateZoom.addMarker(Marker(
                "marker1",
                50,
                50,
                30,
                "info1",
                "info2"
            ))
            assertReferenceImage("annotate_${colorTheme}", annotateZoom.annotate(image))
        }
    }

    @Test
    fun `should annotate marker in all styles`() {
        val image = createAnnotationTestImage()

        for (markerStyle in MarkerStyle.entries) {
            for (markerLabelStyle in MarkerLabelStyle.entries) {
                val annotateZoom = AnnotateZoom()
                annotateZoom.title = "Title"
                annotateZoom.subtitle = "Subtitle"
                annotateZoom.markerStyle = markerStyle
                annotateZoom.markerLabelStyle = markerLabelStyle
                annotateZoom.addMarker(Marker(
                    "marker1",
                    50,
                    50,
                    40,
                    "info1",
                    "info2",
                    majAx = 30,
                    minAx = 10,
                    posAngle = 45.0
                ))
                assertReferenceImage("annotate_${markerStyle}_${markerLabelStyle}", annotateZoom.annotate(image))
            }
        }
    }

    @Test
    fun `should fill the margin but not the image with the background color`() {
        val image = MatrixImage(600, 300, Channel.Red, Channel.Green, Channel.Blue)
        val annotateZoom = AnnotateZoom()
        annotateZoom.setColors(ColorTheme.Aurora.colors.copy(background = "102030"))

        val result = annotateZoom.annotate(image)

        assertEquals(0x102030, rgb(result, 1, 1))
        assertEquals(0x000000, rgb(result, result.width / 2, 150))
    }

    @Test
    fun `should draw antialiased shapes`() {
        val image = MatrixImage(600, 300, Channel.Red, Channel.Green, Channel.Blue)
        val annotateZoom = AnnotateZoom()
        annotateZoom.markerStyle = MarkerStyle.Circle
        annotateZoom.markerLabelStyle = MarkerLabelStyle.None
        annotateZoom.setColors(ColorTheme.Mono.colors.copy(accent = "ffffff"))
        annotateZoom.addMarker(Marker("", 300, 150, 100, "", ""))

        val result = annotateZoom.annotate(image)

        val tones = mutableSetOf<Int>()
        for (y in 110..210) for (x in 260..380) tones += rgb(result, x, y)
        assertTrue(tones.size > 10, "smooth edges have many tones: ${tones.size}")
    }

    @Test
    fun `should use the bundled Inter font with its license`() {
        val font = AnnotateZoom.loadBundledFont(20f)
        assertEquals("Inter Regular", font.getFontName(java.util.Locale.ENGLISH))
        assertEquals(-1, font.canDisplayUpTo("12h26m11.7s +13°25′45.7″ äöü éñç αβγΔ Жя × – −"))
        val license = AnnotateZoom::class.java.getResource("/Inter-LICENSE.txt")!!.readText()
        assertTrue("SIL Open Font License" in license || "SIL OPEN FONT LICENSE" in license)
    }

    @Test
    fun `should draw the shadow only on the image and the thumbnails`() {
        val image = MatrixImage(600, 300, Channel.Red, Channel.Green, Channel.Blue)
        val annotateZoom = AnnotateZoom()
        annotateZoom.title = "Title"
        annotateZoom.subtitle = "Subtitle"
        annotateZoom.text = "Text"
        annotateZoom.brightnessGraphSize = 0
        val gray = ColorTheme.Mono.colors
        annotateZoom.setColors(gray.copy(background = "ffffff", title = "000000", text = "333333", secondary = "333333",
            accent = "ffffff", frame = "888888", shadow = "ff0000"))
        annotateZoom.addMarker(Marker("marker1", 300, 150, 100, "info1", "info2"))

        val result = annotateZoom.annotate(image)

        val imageTop = annotateZoom.thumbnailMargin + annotateZoom.titleFontSize // the margin is at least this high
        fun reddish(ys: IntRange) = ys.sumOf { y -> (0 until result.width).count { x ->
            val rgb = rgb(result, x, y)
            (rgb shr 16) - (rgb and 0xff) > 2
        } }
        val imageRows = (0 until result.height).filter { y -> rgb(result, result.width / 2 + 150, y) == 0 }
        assertTrue(imageRows.first() > imageTop)
        assertEquals(0, reddish(0 until imageRows.first()), "no shadow behind the title and the texts")
        assertTrue(reddish(imageRows.first()..imageRows.last()) > 0, "the markers have a shadow")
        val thumbnailTop = result.height - annotateZoom.thumbnailMargin - annotateZoom.thumbnailSize
        assertEquals(0, reddish(imageRows.last() + 1 until thumbnailTop - 5), "no shadow behind the object texts")
    }

    @Test
    fun `should draw readable brightness graphs on dark and light backgrounds`() {
        val image = MatrixImage(600, 300, Channel.Red, Channel.Green, Channel.Blue)
        for (background in listOf("0a0e14", "ffffff")) {
            val annotateZoom = AnnotateZoom()
            annotateZoom.brightnessGraphStrokeSize = 4.0
            annotateZoom.setColors(ColorTheme.Mono.colors.copy(background = background))
            annotateZoom.addMarker(Marker("", 300, 150, 30, "", ""))

            val result = annotateZoom.annotate(image)

            val colored = (0 until result.height).flatMap { y -> (0 until result.width).map { x -> rgb(result, x, y) } }.toSet()
                .map { String.format("%06x", it) }
                .filter { color -> color.chunked(2).map { it.toInt(16) }.let { it.max() - it.min() > 100 } }
            val contrast = colored.maxOf { contrast(it, background) }
            assertTrue(contrast >= 4.5, "contrast of the graph on $background: $contrast")
        }
    }

    @Test
    fun `should draw the scale bar and the ticks with the overlay color`() {
        val image = MatrixImage(600, 300, Channel.Red, Channel.Green, Channel.Blue)
        val wcs = WCSConverter(mapOf(
            "CTYPE1" to "RA---TAN", "CTYPE2" to "DEC--TAN", "CRVAL1" to "180.0", "CRVAL2" to "10.0",
            "CRPIX1" to "300.0", "CRPIX2" to "150.0",
            "CD1_1" to "-0.001", "CD1_2" to "0.0", "CD2_1" to "0.0", "CD2_2" to "0.001",
            "CDELT1" to "-0.001", "CDELT2" to "0.001", "CROTA1" to "0.0", "CROTA2" to "0.0"))
        for ((ticks, scaleBar) in listOf(true to false, false to true)) {
            val annotateZoom = AnnotateZoom()
            annotateZoom.ticks = ticks
            annotateZoom.scaleBar = scaleBar
            annotateZoom.setColors(ColorTheme.Mono.colors.copy(text = "0000ff", overlay = "00ff00", frame = "000000"))

            val result = annotateZoom.annotate(image, wcs)

            val tones = (0 until result.height).flatMap { y -> (0 until result.width).map { x -> rgb(result, x, y) } }
            assertTrue(tones.any { (it shr 8 and 0xff) > 200 && (it and 0xff) < 50 }, "overlay ticks=$ticks scaleBar=$scaleBar")
            assertTrue(tones.none { (it and 0xff) > 200 }, "no text color ticks=$ticks scaleBar=$scaleBar")
        }
    }

    @Test
    fun `paper themes have readable colors on the white margin and on the dark sky`() {
        for (colors in listOf(ColorTheme.Paper.colors, ColorTheme.PaperMono.colors)) {
            assertEquals("ffffff", colors.background)
            for (color in listOf(colors.title, colors.text, colors.secondary)) {
                assertTrue(contrast(color, colors.background) >= 4.5, "$color on the margin")
            }
            for (color in listOf(colors.accent, colors.overlay)) {
                assertTrue(contrast(color, "101010") >= 7.0, "$color on the sky")
            }
        }
    }

    @Test
    fun `paper mono theme has no colors`() {
        val c = ColorTheme.PaperMono.colors
        for (color in listOf(c.background, c.title, c.text, c.accent, c.secondary, c.frame, c.grid, c.shadow, c.overlay)) {
            assertEquals(1, color.chunked(2).toSet().size, color)
        }
    }

    private fun contrast(color1: String, color2: String): Double {
        fun luminance(color: String): Double = color.chunked(2).map { it.toInt(16) / 255.0 }
            .map { if (it <= 0.04045) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            .let { (r, g, b) -> 0.2126 * r + 0.7152 * g + 0.0722 * b }
        val (dark, light) = listOf(luminance(color1), luminance(color2)).sorted()
        return (light + 0.05) / (dark + 0.05)
    }

    private fun rgb(image: Image, x: Int, y: Int): Int =
        listOf(Channel.Red, Channel.Green, Channel.Blue).fold(0) { rgb, channel ->
            rgb * 256 + (image.getPixel(x, y, channel) * 255).roundToInt()
        }

    private fun createAnnotationTestImage(): Image {
        val width = 600
        val height = 300
        val image = MatrixImage(width, height, Channel.Red, Channel.Green, Channel.Blue)

        return graphics(image, 0, 0, 0, 0) { graphics, width, height, offsetX, offsetY ->
            graphics.color = java.awt.Color.MAGENTA
            graphics.fillRect(offsetY + 30, offsetY + 30, 20, 20)
            graphics.color = java.awt.Color.YELLOW
            graphics.fillRect(offsetY + 30, offsetY + 80, 20, 20)
            graphics.color = java.awt.Color.ORANGE
            graphics.fillRect(offsetY + 180, offsetY + 80, 20, 20)
        }
    }
}
