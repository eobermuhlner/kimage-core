package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
import ch.obermuhlner.kimage.astro.platesolve.GnomonicProjection
import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Random
import kotlin.math.abs

/** Stitching in row bands, the output scale and the size check of the canvas. */
class MosaicBandedStitchTest {

    private val scale = 0.01 // degrees per pixel
    private val width = 90
    private val height = 70

    private fun panelWcs(raCenter: Double, decCenter: Double, rotationDegrees: Double = 0.0): TanWcs {
        val angle = Math.toRadians(rotationDegrees)
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        return TanWcs(raCenter, decCenter, (width - 1) / 2.0, (height - 1) / 2.0, -scale * c, scale * s, -scale * s, -scale * c)
    }

    private fun noiseImage(seed: Long, gradient: Double): Image {
        val random = Random(seed)
        val values = FloatMatrix(height, width) { row, col -> (1.0 + gradient * col + 0.2 * random.nextDouble()).toFloat() }
        return MatrixImage(width, height, Channel.Gray to values)
    }

    /** 2 x 2 panels with noise and different levels, one rotated. */
    private fun panels(loaded: MutableList<String> = mutableListOf()): List<StitchPanel> {
        val centers = listOf(Triple("p1", -40.0, -30.0), Triple("p2", 40.0, -30.0), Triple("p3", -40.0, 30.0), Triple("p4", 40.0, 30.0))
        return centers.mapIndexed { index, (name, dx, dy) ->
            val (ra, dec) = GnomonicProjection.unproject(Math.toRadians(-dx * scale), Math.toRadians(-dy * scale), 150.0, 30.0)
            val wcs = panelWcs(ra, dec, if (index == 3) 7.0 else 0.0)
            val image = noiseImage(index.toLong(), 0.002 * index)
            StitchPanel(name, width, height, wcs) { loaded += name; image }
        }
    }

    @Test
    fun `banded stitch is identical to the stitch in one band`() {
        val whole = stitchPanels(
            panels(), Resampling.Lanczos3, 1.0, true, MatchBackground.Plane,
            bandHeight = 100000,
        )
        for (band in listOf(1, 7, 33)) {
            val banded = stitchPanels(
                panels(), Resampling.Lanczos3, 1.0, true, MatchBackground.Plane,
                bandHeight = band,
            )
            assertEquals(whole.image.width, banded.image.width)
            assertEquals(whole.image.height, banded.image.height)
            var maxDifference = 0.0
            for (y in 0 until whole.image.height) for (x in 0 until whole.image.width) {
                maxDifference = maxOf(maxDifference, abs(whole.image[Channel.Gray][y, x] - banded.image[Channel.Gray][y, x]))
                assertEquals(whole.coverage(x, y), banded.coverage(x, y), "coverage at $x,$y band $band")
                assertEquals(whole.overlaps(x, y), banded.overlaps(x, y), "overlaps at $x,$y band $band")
            }
            assertTrue(maxDifference < 1e-6, "band height $band differs by $maxDifference")
        }
    }

    @Test
    fun `an output scale of one half halves the width and height of the canvas`() {
        val full = stitchPanels(panels(), Resampling.Lanczos3, 1.0)
        val half = stitchPanels(panels(), Resampling.Lanczos3, 0.5)

        assertTrue(abs(half.image.width - full.image.width / 2.0) <= 1.0, "width ${half.image.width} of ${full.image.width}")
        assertTrue(abs(half.image.height - full.image.height / 2.0) <= 1.0, "height ${half.image.height} of ${full.image.height}")
        assertEquals(full.canvas.pixelScale * 2, half.canvas.pixelScale, 1e-9)
        // the WCS of the half size canvas maps the same sky to the half size pixels
        val (ra, dec) = full.canvas.wcs.pixelToSky(40.0, 30.0)
        val (x, y) = half.canvas.wcs.skyToPixel(ra, dec)!!
        assertEquals((40.0 + 0.5) / 2 - 0.5, x, 0.6)
        assertEquals((30.0 + 0.5) / 2 - 0.5, y, 0.6)
    }

    @Test
    fun `a canvas that does not fit into the memory fails before any panel is loaded`() {
        val loaded = mutableListOf<String>()
        val error = assertThrows<IllegalArgumentException> {
            stitchPanels(panels(loaded), Resampling.Lanczos3, 1.0, availableMemory = 10_000L)
        }
        assertTrue(loaded.isEmpty(), "no panel is loaded: $loaded")
        val message = error.message!!
        assertTrue(message.contains("mosaic.outputScale"), message)
        assertTrue(Regex("\\d+ x \\d+").containsMatchIn(message), message)
        assertTrue(message.contains("memory", ignoreCase = true), message)
    }

    @Test
    fun `only the panels that touch a band are loaded`() {
        val loaded = mutableListOf<String>()
        stitchPanels(panels(loaded), Resampling.Lanczos3, 1.0, bandHeight = 10)
        // one load per band and panel that touches the band, not all 4 panels for every band
        val bands = (loaded.size)
        assertTrue(bands < 4 * 14, "loads $bands")
    }
}
