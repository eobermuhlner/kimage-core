package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
import ch.obermuhlner.kimage.astro.platesolve.GnomonicProjection
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Canvas, reprojection, feather weights and the stitch of panels with known WCS. */
class MosaicStitchTest {

    private val scale = 0.01 // degrees per pixel

    /** North up, east left, centered on [raCenter]/[decCenter] at the pixel center of a [width] x [height] panel. */
    private fun panelWcs(raCenter: Double, decCenter: Double, width: Int, height: Int, rotationDegrees: Double = 0.0): TanWcs {
        val angle = Math.toRadians(rotationDegrees)
        val c = kotlin.math.cos(angle)
        val s = kotlin.math.sin(angle)
        // diag(-scale, -scale) rotated
        return TanWcs(raCenter, decCenter, (width - 1) / 2.0, (height - 1) / 2.0, -scale * c, scale * s, -scale * s, -scale * c)
    }

    private fun gradientImage(width: Int, height: Int, f: (Int, Int) -> Double): Image =
        MatrixImage(width, height, Channel.Gray to DoubleMatrix.matrixOf(height, width) { row, col -> f(col, row) })

    // ---- computeCanvas

    @Test
    fun `computeCanvas of two panels gives size offsets and pixel scale and is north up`() {
        val a = PanelFootprint("a", panelWcs(100.0, 0.0, 100, 80), 100, 80)
        val b = PanelFootprint("b", panelWcs(100.8, 0.0, 100, 80), 100, 80) // 80 pixels to the east = to the left

        val canvas = computeCanvas(listOf(a, b), 1.0)

        assertEquals(180, canvas.width, "width")
        assertEquals(80, canvas.height, "height")
        assertEquals(scale, canvas.pixelScale, 1e-6)
        val offsetA = canvas.offsets.getValue("a")
        val offsetB = canvas.offsets.getValue("b")
        assertEquals(80.0, offsetA.first, 0.05)
        assertEquals(0.0, offsetA.second, 0.05)
        assertEquals(0.0, offsetB.first, 0.05)
        assertEquals(0.0, offsetB.second, 0.05)

        // north up, east left: CD = diag(-scale, -scale) in the pixels of the image (y points down)
        assertEquals(-canvas.pixelScale, canvas.wcs.cd11, 1e-12)
        assertEquals(0.0, canvas.wcs.cd12, 1e-12)
        assertEquals(0.0, canvas.wcs.cd21, 1e-12)
        assertEquals(-canvas.pixelScale, canvas.wcs.cd22, 1e-12)
    }

    @Test
    fun `computeCanvas uses the median pixel scale divided by the output scale`() {
        val fine = PanelFootprint("fine", panelWcs(100.0, 0.0, 100, 80).let { it.copy(cd11 = it.cd11 * 0.5, cd22 = it.cd22 * 0.5) }, 100, 80)
        val normal1 = PanelFootprint("n1", panelWcs(100.5, 0.0, 100, 80), 100, 80)
        val normal2 = PanelFootprint("n2", panelWcs(101.0, 0.0, 100, 80), 100, 80)

        assertEquals(scale, computeCanvas(listOf(fine, normal1, normal2), 1.0).pixelScale, 1e-9)
        assertEquals(2 * scale, computeCanvas(listOf(fine, normal1, normal2), 0.5).pixelScale, 1e-9)
    }

    @Test
    fun `computeCanvas of a rotated panel is north up and larger than the panel`() {
        val rotated = PanelFootprint("r", panelWcs(100.0, 0.0, 100, 100, rotationDegrees = 45.0), 100, 100)
        val canvas = computeCanvas(listOf(rotated), 1.0)
        assertTrue(canvas.width in 140..143, "width ${canvas.width}")
        assertTrue(canvas.height in 140..143, "height ${canvas.height}")
    }

    // ---- reprojection

    @Test
    fun `identity reprojection reproduces the source exactly`() {
        val wcs = panelWcs(100.0, 20.0, 40, 30)
        val image = gradientImage(40, 30) { x, y -> 0.1 + 0.01 * x + 0.02 * y + 0.05 * sin(x * 0.7) * sin(y * 0.4) }
        val canvas = computeCanvas(listOf(PanelFootprint("p", wcs, 40, 30)), 1.0)
        assertEquals(40, canvas.width)
        assertEquals(30, canvas.height)

        val reprojected = reprojectPanel(image, wcs, canvas, Resampling.Lanczos3)!!

        for (y in 0 until 30) for (x in 0 until 40) {
            val value = reprojected.value(0, x, y)
            assertNotNull(value, "valid at $x,$y")
            assertEquals(image[Channel.Gray][y, x], value!!.toDouble(), 1e-5, "at $x,$y")
        }
    }

    private fun manualCanvas(width: Int, height: Int, wcs: TanWcs) = MosaicCanvas(width, height, wcs, scale, emptyMap())

    @Test
    fun `integer shift reproduces the shifted source exactly inside the valid area`() {
        val panel = panelWcs(100.0, 0.0, 40, 30)
        val image = gradientImage(40, 30) { x, y -> 0.1 + 0.01 * x + 0.02 * y + 0.05 * sin(x * 0.7) * sin(y * 0.4) }
        // canvas pixel (u, v) shows panel pixel (u - 5, v - 3)
        val canvasWcs = panel.copy(crpix1 = panel.crpix1 + 5, crpix2 = panel.crpix2 + 3)

        val reprojected = reprojectPanel(image, panel, manualCanvas(60, 40, canvasWcs), Resampling.Lanczos3)!!

        var valid = 0
        for (v in 0 until 40) for (u in 0 until 60) {
            val value = reprojected.value(0, u, v)
            val x = u - 5
            val y = v - 3
            if (x in 0..39 && y in 0..29) {
                assertNotNull(value, "valid at $u,$v")
                assertEquals(image[Channel.Gray][y, x], value!!.toDouble(), 1e-5, "at $u,$v")
                valid++
            } else {
                assertNull(value, "no data at $u,$v")
            }
        }
        assertEquals(40 * 30, valid)
    }

    @Test
    fun `sub pixel shift interpolates a smooth image`() {
        val panel = panelWcs(100.0, 0.0, 60, 50)
        val f = { x: Double, y: Double -> 0.3 + 0.1 * sin(x * 0.1) + 0.1 * sin(y * 0.12) }
        val image = gradientImage(60, 50) { x, y -> f(x.toDouble(), y.toDouble()) }
        val canvasWcs = panel.copy(crpix1 = panel.crpix1 + 0.5, crpix2 = panel.crpix2 + 0.25)

        val reprojected = reprojectPanel(image, panel, manualCanvas(60, 50, canvasWcs), Resampling.Lanczos3)!!

        for (v in 5 until 45) for (u in 5 until 55) {
            assertEquals(f(u - 0.5, v - 0.25), reprojected.value(0, u, v)!!.toDouble(), 2e-3, "at $u,$v")
        }
    }

    @Test
    fun `rotation by 90 degrees maps pixels exactly`() {
        val n = 31
        val canvasWcs = panelWcs(100.0, 0.0, n, n)
        // CD_panel = CD_canvas * [[0, -1], [1, 0]]: panel x = cx + (v - cy), panel y = cy - (u - cx)
        val panel = canvasWcs.copy(cd11 = 0.0, cd12 = scale, cd21 = -scale, cd22 = 0.0)
        val image = gradientImage(n, n) { x, y -> 0.1 + 0.01 * x + 0.02 * y + 0.05 * sin(x * 0.7) * sin(y * 0.4) }

        val reprojected = reprojectPanel(image, panel, manualCanvas(n, n, canvasWcs), Resampling.Lanczos3)!!

        val c = (n - 1) / 2
        for (v in 0 until n) for (u in 0 until n) {
            val px = c + (v - c)
            val py = c - (u - c)
            assertEquals(image[Channel.Gray][py, px], reprojected.value(0, u, v)!!.toDouble(), 1e-5, "at $u,$v")
        }
    }

    // ---- feather weights

    @Test
    fun `feather weights are zero outside and grow towards the interior`() {
        val width = 20
        val height = 14
        val valid = BooleanArray(width * height) { index -> val x = index % width; val y = index / width; x in 3..16 && y in 2..11 }

        val weights = featherWeights(valid, width, height)

        assertEquals(0f, weights[0])
        assertEquals(0f, weights[1 * width + 10])
        assertEquals(1f, weights[2 * width + 10], 1e-6f) // the first valid row
        assertEquals(1f, weights[5 * width + 3], 1e-6f) // the first valid column
        assertTrue(weights[3 * width + 10] > weights[2 * width + 10])
        assertTrue(weights[5 * width + 9] > weights[5 * width + 4])
        assertTrue(weights[6 * width + 9] >= weights[5 * width + 9])
    }

    @Test
    fun `feather weights treat the image border as an edge`() {
        val valid = BooleanArray(10 * 10) { true }
        val weights = featherWeights(valid, 10, 10)
        assertEquals(1f, weights[0], 1e-6f)
        assertEquals(1f, weights[5], 1e-6f)
        assertTrue(weights[5 * 10 + 5] > 3f)
    }

    // ---- stitch

    @Test
    fun `overlap is the weighted mean with weights falling towards the panel edges`() {
        val wcsA = panelWcs(100.0, 0.0, 100, 40)
        val wcsB = panelWcs(100.5, 0.0, 100, 40) // 50 pixels to the east
        val a = gradientImage(100, 40) { _, _ -> 1.0 }
        val b = gradientImage(100, 40) { _, _ -> 3.0 }
        val inputs = listOf(
            StitchPanel("a", 100, 40, wcsA) { a },
            StitchPanel("b", 100, 40, wcsB) { b },
        )

        val mosaic = stitchPanels(inputs, Resampling.Bilinear, 1.0)

        assertEquals(150, mosaic.image.width)
        val row = 20
        val data = mosaic.image[Channel.Gray]
        // b is on the left (east), a on the right: b covers x 0..99, a covers 50..149
        assertEquals(3.0, data[row, 5], 1e-5)
        assertEquals(1.0, data[row, 145], 1e-5)
        // the overlap runs from 50 to 99: close to b's right edge the weight of b is small, close to a's left edge the weight of a is small
        val nearA = data[row, 55] // near a's left edge: b dominates
        val nearB = data[row, 95] // near b's right edge: a dominates
        assertTrue(nearA > 2.5, "nearA $nearA")
        assertTrue(nearB < 1.5, "nearB $nearB")
        // monotonic transition
        for (x in 51..99) assertTrue(data[row, x] <= data[row, x - 1] + 1e-6, "monotonic at $x")
        // symmetric midpoint is the plain mean
        assertEquals(2.0, (data[row, 74] + data[row, 75]) / 2, 0.1)
    }

    @Test
    fun `pixels without coverage stay zero`() {
        val wcsA = panelWcs(100.0, 0.0, 50, 50)
        val wcsB = panelWcs(100.0, 1.0, 50, 50) // one degree = 100 pixels to the north: a gap
        val image = gradientImage(50, 50) { _, _ -> 2.0 }
        val mosaic = stitchPanels(
            listOf(StitchPanel("a", 50, 50, wcsA) { image }, StitchPanel("b", 50, 50, wcsB) { image }),
            Resampling.Bilinear, 1.0
        )
        val data = mosaic.image[Channel.Gray]
        assertTrue(mosaic.image.height > 100)
        assertEquals(0.0, data[mosaic.image.height / 2, 25])
        assertEquals(2.0, data[2, 25], 1e-5)
        assertEquals(2.0, data[mosaic.image.height - 3, 25], 1e-5)
    }

    @Test
    fun `no data pixels of a panel get no weight`() {
        val wcsA = panelWcs(100.0, 0.0, 60, 40)
        val wcsB = panelWcs(100.4, 0.0, 60, 40) // 40 pixels to the east
        val a = gradientImage(60, 40) { _, _ -> 1.0 }
        val b = gradientImage(60, 40) { x, _ -> if (x >= 30) 0.0 else 5.0 } // right half has no data
        val mosaic = stitchPanels(
            listOf(StitchPanel("a", 60, 40, wcsA) { a }, StitchPanel("b", 60, 40, wcsB) { b }),
            Resampling.Bilinear, 1.0
        )
        val data = mosaic.image[Channel.Gray]
        // b covers canvas x 0..59, its right half (x 30..59) is no data: there only a contributes
        assertEquals(1.0, data[20, 50], 1e-5)
        assertEquals(5.0, data[20, 5], 1e-5)
    }

    // ---- ground truth

    private class Truth(private val raCenter: Double, private val decCenter: Double, private val pixelScale: Double) {
        private val stars = listOf(
            Triple(-90.0, -40.0, 0.6), Triple(-60.0, 30.0, 0.5), Triple(-20.0, -10.0, 0.7), Triple(10.0, 35.0, 0.4),
            Triple(30.0, -30.0, 0.6), Triple(55.0, 5.0, 0.5), Triple(85.0, -35.0, 0.45), Triple(95.0, 30.0, 0.55),
            Triple(-45.0, -45.0, 0.5), Triple(0.0, 0.0, 0.8), Triple(70.0, 40.0, 0.5), Triple(-100.0, 20.0, 0.4),
        )

        /** Value at the sky position. */
        fun at(ra: Double, dec: Double): Double {
            val (xi, eta) = GnomonicProjection.project(ra, dec, raCenter, decCenter)
            val tx = -Math.toDegrees(xi) / pixelScale // east left, like the north up canvas
            val ty = -Math.toDegrees(eta) / pixelScale
            var value = 0.2 + 0.0004 * tx + 0.0003 * ty
            for ((sx, sy, peak) in stars) {
                val dx = tx - sx
                val dy = ty - sy
                value += peak * exp(-(dx * dx + dy * dy) / (2 * 2.0 * 2.0))
            }
            return value
        }
    }

    private fun renderPanel(truth: Truth, wcs: TanWcs, width: Int, height: Int): Image =
        gradientImage(width, height) { x, y ->
            val (ra, dec) = wcs.pixelToSky(x.toDouble(), y.toDouble())
            truth.at(ra, dec)
        }

    @Test
    fun `ground truth mosaic of overlapping panels reconstructs the original`() {
        val truth = Truth(150.0, 30.0, scale)
        val width = 120
        val height = 100
        // 2 x 2 panels, one of them rotated, overlapping by about 25 pixels
        val centers = listOf(
            Triple("p1", -48.0, -38.0), Triple("p2", 48.0, -38.0), Triple("p3", -48.0, 38.0), Triple("p4", 48.0, 38.0),
        )
        val panels = centers.mapIndexed { index, (name, dx, dy) ->
            // tangent plane offsets in pixels (east left, north up) to sky
            val (ra, dec) = GnomonicProjection.unproject(
                Math.toRadians(-dx * scale), Math.toRadians(-dy * scale), 150.0, 30.0
            )
            val wcs = panelWcs(ra, dec, width, height, rotationDegrees = if (index == 3) 7.0 else 0.0)
            Triple(name, wcs, renderPanel(truth, wcs, width, height))
        }

        val mosaic = stitchPanels(panels.map { (name, wcs, image) -> StitchPanel(name, width, height, wcs) { image } }, Resampling.Lanczos3, 1.0)

        val canvas = mosaic.canvas
        val data = mosaic.image[Channel.Gray]
        var sumSq = 0.0
        var count = 0
        var seam = 0.0
        for (y in 0 until canvas.height) for (x in 0 until canvas.width) {
            val coverage = mosaic.coverage(x, y)
            if (!coverage) {
                assertEquals(0.0, data[y, x], "no coverage at $x,$y")
                continue
            }
            val (ra, dec) = canvas.wcs.pixelToSky(x.toDouble(), y.toDouble())
            val error = abs(data[y, x] - truth.at(ra, dec))
            sumSq += error * error
            count++
            if (mosaic.overlaps(x, y)) seam = maxOf(seam, error)
        }
        val rms = sqrt(sumSq / count)
        assertTrue(count > canvas.width * canvas.height / 2, "most of the canvas is covered")
        assertTrue(rms < 0.01, "rms $rms")
        assertTrue(seam < 0.05, "seam metric (largest error in the overlaps) $seam")
    }
}
