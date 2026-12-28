package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom
import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnnotateGridIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private val wcs = mapOf(
        "CTYPE1" to "RA---TAN",
        "CTYPE2" to "DEC--TAN",
        "CRVAL1" to "83.82",
        "CRVAL2" to "-5.39",
        "CRPIX1" to "300.0",
        "CRPIX2" to "200.0",
        "CD1_1" to "-0.0015",
        "CD1_2" to "0.0",
        "CD2_1" to "0.0",
        "CD2_2" to "0.0015",
        "CDELT1" to "-0.0015",
        "CDELT2" to "0.0015",
        "CROTA1" to "0.0",
        "CROTA2" to "0.0",
    )

    private fun blackImage(): Image = MatrixImage(600, 400)

    private fun litPixels(image: Image): Int {
        var count = 0
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (image.getPixel(x, y, Channel.Red) + image.getPixel(x, y, Channel.Green) + image.getPixel(x, y, Channel.Blue) > 0.0) {
                    count++
                }
            }
        }
        return count
    }

    private fun baseline(): Int = litPixels(AnnotateZoom().annotate(blackImage(), WCSConverter(wcs)))

    private fun annotate(decorate: DecorationConfig): Image {
        initTestRun()
        val config = ProcessConfig(
            annotate = AnnotateConfig(enabled = true, decorate = decorate),
            output = OutputFormatConfig(outputName = "grid_test", outputImageExtensions = mutableListOf("png")),
        )
        val process = AstroProcess(config)
        process.workingDirectory = testDir
        return process.processAnnotate(blackImage(), emptyMap(), wcs, config.annotate, config.output)
    }

    @Test
    fun `AnnotateZoom draws the grid only if requested`() {
        val converter = WCSConverter(wcs)

        val without = litPixels(AnnotateZoom().annotate(blackImage(), converter))

        val zoom = AnnotateZoom()
        zoom.grid = true
        val with = litPixels(zoom.annotate(blackImage(), converter))
        assertTrue(with > without + 100, "grid lines expected, lit pixels: $with, without grid: $without")
    }

    @Test
    fun `AnnotateZoom grid spacing is configurable`() {
        val converter = WCSConverter(wcs)

        val dense = AnnotateZoom()
        dense.grid = true
        dense.gridSpacing = 0.05
        val sparse = AnnotateZoom()
        sparse.grid = true
        sparse.gridSpacing = 0.5

        assertTrue(litPixels(dense.annotate(blackImage(), converter)) > litPixels(sparse.annotate(blackImage(), converter)))
    }

    @Test
    fun `decorate coordinates grid draws a grid`() {
        val image = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false),
            coordinates = CoordinatesConfig(grid = true)))
        assertTrue(litPixels(image) > baseline() + 100)
    }

    @Test
    fun `legacy decorate grid still draws a grid`() {
        val image = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false),
            grid = true))
        assertTrue(litPixels(image) > baseline() + 100)
    }

    @Test
    fun `no grid by default`() {
        val image = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false)))
        assertEquals(baseline(), litPixels(image))
    }

    @Test
    fun `labels make room in the margin and add text`() {
        val converter = WCSConverter(wcs)
        val plain = AnnotateZoom().annotate(blackImage(), converter)

        val zoom = AnnotateZoom()
        zoom.labels = true
        val labelled = zoom.annotate(blackImage(), converter)

        assertTrue(labelled.width > plain.width, "left margin must hold the declination labels")
        assertTrue(labelled.height > plain.height, "bottom margin must hold the right ascension labels")
        assertTrue(litPixels(labelled) > litPixels(plain) + 100)
    }

    @Test
    fun `ticks draw marks at the border without changing the size`() {
        val converter = WCSConverter(wcs)
        val plain = AnnotateZoom().annotate(blackImage(), converter)

        val zoom = AnnotateZoom()
        zoom.ticks = true
        val ticked = zoom.annotate(blackImage(), converter)

        assertEquals(plain.width, ticked.width)
        assertEquals(plain.height, ticked.height)
        assertTrue(litPixels(ticked) > litPixels(plain) + 50)
    }

    @Test
    fun `decorate coordinates labels and ticks are used`() {
        val plain = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false)))
        val labelled = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false),
            coordinates = CoordinatesConfig(grid = true, labels = true, ticks = true)))

        assertTrue(labelled.width > plain.width)
        assertTrue(litPixels(labelled) > litPixels(plain) + 100)
    }

    private fun differingPixels(a: Image, b: Image, inRegion: (Int, Int) -> Boolean = { _, _ -> true }): Int {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var count = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (inRegion(x, y) && a.getPixel(x, y, Channel.Red) != b.getPixel(x, y, Channel.Red)) count++
            }
        }
        return count
    }

    @Test
    fun `scale bar is drawn without changing the size`() {
        val converter = WCSConverter(wcs)
        val plain = AnnotateZoom().annotate(blackImage(), converter)

        val zoom = AnnotateZoom()
        zoom.scaleBar = true
        val withBar = zoom.annotate(blackImage(), converter)

        assertEquals(plain.width, withBar.width)
        assertEquals(plain.height, withBar.height)
        assertTrue(differingPixels(plain, withBar) > 50)
    }

    @Test
    fun `scale bar position selects the corner`() {
        val converter = WCSConverter(wcs)
        val plain = AnnotateZoom().annotate(blackImage(), converter)
        val centerX = plain.width / 2
        val centerY = plain.height / 2

        val topRight = AnnotateZoom()
        topRight.scaleBar = true
        topRight.scaleBarPosition = AnnotateZoom.ScaleBarPosition.TopRight
        val topRightImage = topRight.annotate(blackImage(), converter)

        assertTrue(differingPixels(plain, topRightImage) { x, y -> x > centerX && y < centerY } > 50)
        assertEquals(0, differingPixels(plain, topRightImage) { x, y -> x < centerX || y > centerY })

        val bottomLeft = AnnotateZoom()
        bottomLeft.scaleBar = true
        bottomLeft.scaleBarPosition = AnnotateZoom.ScaleBarPosition.BottomLeft
        val bottomLeftImage = bottomLeft.annotate(blackImage(), converter)

        assertTrue(differingPixels(plain, bottomLeftImage) { x, y -> x < centerX && y > centerY } > 50)
        assertEquals(0, differingPixels(plain, bottomLeftImage) { x, y -> x > centerX || y < centerY })
    }

    @Test
    fun `scale bar needs a plate solution`() {
        val zoom = AnnotateZoom()
        zoom.scaleBar = true
        val plain = AnnotateZoom().annotate(blackImage(), null)
        assertEquals(0, differingPixels(plain, zoom.annotate(blackImage(), null)))
    }

    @Test
    fun `decorate coordinates scale bar is used`() {
        val plain = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false)))
        val withBar = annotate(DecorationConfig(enabled = true, platesolveMarkers = PlatesolveMarkersConfig(enabled = false),
            coordinates = CoordinatesConfig(grid = true, labels = true, ticks = true, scaleBar = true, scaleBarPosition = AnnotateZoom.ScaleBarPosition.TopLeft)))

        assertTrue(litPixels(withBar) > litPixels(plain) + 50)
    }
}
