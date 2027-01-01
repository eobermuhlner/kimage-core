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
