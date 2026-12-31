package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
import ch.obermuhlner.kimage.astro.platesolve.GnomonicProjection
import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.image.AbstractImageProcessingTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Background and scale matching of the overlaps of stitched panels. */
class MosaicMatchingTest : AbstractImageProcessingTest() {
    override fun getEpsilon(): Double = 1e-3

    private val canvasWidth = 280
    private val canvasHeight = 100

    private class Errors(val gain: Double, val offset: Double, val planeX: Double, val planeY: Double)

    private fun sky(x: Int, y: Int): Double = 0.3 + 0.1 * sin(x * 0.05) * cos(y * 0.07) + 0.0005 * x

    /** A panel of the canvas rectangle starting at [x0], observed with the [errors]: the correction has to undo them. */
    private fun panel(x0: Int, width: Int, errors: Errors, star: Pair<Int, Int>? = null): MatchPanel {
        val data = FloatArray(width * canvasHeight)
        for (ly in 0 until canvasHeight) for (lx in 0 until width) {
            val x = x0 + lx
            val (nx, ny) = planeCoordinates(x, ly, canvasWidth, canvasHeight)
            var truth = sky(x, ly)
            if (star != null) {
                val dx = x - star.first
                val dy = ly - star.second
                truth += 5.0 * exp(-(dx * dx + dy * dy) / 8.0)
            }
            data[ly * width + lx] = ((truth - errors.offset - errors.planeX * nx - errors.planeY * ny) / errors.gain).toFloat()
        }
        return MatchPanel(x0, 0, width, canvasHeight, data, BooleanArray(width * canvasHeight) { true })
    }

    private val none = Errors(1.0, 0.0, 0.0, 0.0)
    private val errorsA = Errors(1.2, 0.05, 0.03, -0.02)
    private val errorsC = Errors(0.85, -0.04, -0.02, 0.03)

    @Test
    fun `recovers known gain offset and plane of a chain of panels`() {
        // A overlaps B overlaps C, A and C do not overlap, B is the anchor; a star only in the overlap of A and B is an outlier
        val panels = listOf(
            panel(0, 120, errorsA, star = Pair(100, 50)),
            panel(80, 120, none),
            panel(160, 120, errorsC),
        )

        val matching = matchPanels(panels, canvasWidth, canvasHeight, normalizeScale = true, matchBackground = MatchBackground.Plane)

        assertEquals(1, matching.anchor)
        for ((index, expected) in listOf(errorsA, none, errorsC).withIndex()) {
            val c = matching.corrections[index]
            assertEquals(expected.gain, c.gain, 0.005, "gain $index")
            assertEquals(expected.offset, c.offset, 0.005, "offset $index")
            assertEquals(expected.planeX, c.planeX, 0.005, "planeX $index")
            assertEquals(expected.planeY, c.planeY, 0.005, "planeY $index")
        }
    }

    @Test
    fun `without normalizeScale the gain stays 1 and the offset is still matched`() {
        val offsetOnlyA = Errors(1.0, 0.07, 0.0, 0.0)
        val offsetOnlyC = Errors(1.0, -0.05, 0.0, 0.0)
        val panels = listOf(panel(0, 120, offsetOnlyA), panel(80, 120, none), panel(160, 120, offsetOnlyC))

        val matching = matchPanels(panels, canvasWidth, canvasHeight, normalizeScale = false, matchBackground = MatchBackground.Offset)

        for (c in matching.corrections) {
            assertEquals(1.0, c.gain, 0.0)
            assertEquals(0.0, c.planeX, 0.0)
            assertEquals(0.0, c.planeY, 0.0)
        }
        assertEquals(0.07, matching.corrections[0].offset, 0.002)
        assertEquals(-0.05, matching.corrections[2].offset, 0.002)
    }

    @Test
    fun `without background matching only the gain is corrected`() {
        val gainOnlyA = Errors(1.2, 0.0, 0.0, 0.0)
        val panels = listOf(panel(0, 120, gainOnlyA), panel(80, 120, none))

        val matching = matchPanels(panels, canvasWidth, canvasHeight, normalizeScale = true, matchBackground = MatchBackground.None)

        assertEquals(1.2, matching.corrections[0].gain, 0.005)
        assertEquals(0.0, matching.corrections[0].offset, 0.0)
        assertEquals(0.0, matching.corrections[0].planeX, 0.0)
    }

    @Test
    fun `a panel without overlap is left uncorrected`() {
        val panels = listOf(panel(0, 60, errorsA), panel(100, 60, none), panel(220, 60, errorsC))

        val matching = matchPanels(panels, canvasWidth, canvasHeight, normalizeScale = true, matchBackground = MatchBackground.Plane)

        for (c in matching.corrections) {
            assertEquals(1.0, c.gain, 1e-6)
            assertEquals(0.0, c.offset, 1e-6)
            assertEquals(0.0, c.planeX, 1e-6)
            assertEquals(0.0, c.planeY, 1e-6)
        }
    }

    @Test
    fun `a single panel needs no matching`() {
        val matching = matchPanels(listOf(panel(0, 100, errorsA)), canvasWidth, canvasHeight, normalizeScale = true, matchBackground = MatchBackground.Plane)
        assertEquals(1.0, matching.corrections.single().gain, 0.0)
    }

    // ---- ground truth

    private val scale = 0.01

    private val stars = listOf(
        Triple(-90.0, -40.0, 0.6), Triple(-60.0, 30.0, 0.5), Triple(-20.0, -10.0, 0.7), Triple(10.0, 35.0, 0.4),
        Triple(30.0, -30.0, 0.6), Triple(55.0, 5.0, 0.5), Triple(85.0, -35.0, 0.45), Triple(95.0, 30.0, 0.55),
        Triple(-45.0, -45.0, 0.5), Triple(0.0, 0.0, 0.8), Triple(70.0, 40.0, 0.5), Triple(-100.0, 20.0, 0.4),
    )

    private fun truthAt(ra: Double, dec: Double): Double {
        val (xi, eta) = GnomonicProjection.project(ra, dec, 150.0, 30.0)
        val tx = -Math.toDegrees(xi) / scale
        val ty = -Math.toDegrees(eta) / scale
        var value = 0.2 + 0.0004 * tx + 0.0003 * ty
        for ((sx, sy, peak) in stars) {
            val dx = tx - sx
            val dy = ty - sy
            value += peak * exp(-(dx * dx + dy * dy) / 8.0)
        }
        return value
    }

    private val panelWidth = 120
    private val panelHeight = 100

    /** Three panels in a row, the middle one is correct, the outer ones have a gradient and a scale error. */
    private fun errorPanels(): List<StitchPanel> {
        val allErrors = listOf(Errors(1.15, 0.05, 0.08, -0.05), none, Errors(0.9, -0.04, -0.06, 0.07))
        return listOf(-90.0, 0.0, 90.0).mapIndexed { index, dx ->
            val (ra, dec) = GnomonicProjection.unproject(Math.toRadians(-dx * scale), 0.0, 150.0, 30.0)
            val wcs = TanWcs(ra, dec, (panelWidth - 1) / 2.0, (panelHeight - 1) / 2.0, -scale, 0.0, 0.0, -scale)
            val errors = allErrors[index]
            val image: Image = MatrixImage(panelWidth, panelHeight, Channel.Gray to DoubleMatrix.matrixOf(panelHeight, panelWidth) { row, col ->
                val (pra, pdec) = wcs.pixelToSky(col.toDouble(), row.toDouble())
                val nx = (col - panelWidth / 2.0) / panelWidth + dx / 300.0
                val ny = (row - panelHeight / 2.0) / panelWidth
                (truthAt(pra, pdec) - errors.offset - errors.planeX * nx - errors.planeY * ny) / errors.gain
            })
            StitchPanel("p$index", panelWidth, panelHeight, wcs) { image }
        }
    }

    private fun seamError(mosaic: StitchedMosaic): Double {
        val data = mosaic.image[Channel.Gray]
        var seam = 0.0
        for (y in 0 until mosaic.canvas.height) for (x in 0 until mosaic.canvas.width) {
            if (!mosaic.overlaps(x, y)) continue
            val (ra, dec) = mosaic.canvas.wcs.pixelToSky(x.toDouble(), y.toDouble())
            seam = maxOf(seam, abs(data[y, x] - truthAt(ra, dec)))
        }
        return seam
    }

    @Test
    fun `ground truth seams are absent with matching and visible without`() {
        val matched = stitchPanels(errorPanels(), Resampling.Lanczos3, 1.0, normalizeScale = true, matchBackground = MatchBackground.Plane)
        val unmatched = stitchPanels(errorPanels(), Resampling.Lanczos3, 1.0, normalizeScale = false, matchBackground = MatchBackground.None)

        val matchedSeam = seamError(matched)
        val unmatchedSeam = seamError(unmatched)
        assertTrue(matchedSeam < 0.03, "seam with matching $matchedSeam")
        assertTrue(unmatchedSeam > 0.1, "seam without matching $unmatchedSeam")
    }

    @Test
    fun `reference image of a matched mosaic is seamless`() {
        val matched = stitchPanels(errorPanels(), Resampling.Lanczos3, 1.0, normalizeScale = true, matchBackground = MatchBackground.Plane)
        assertReferenceImage("matched", matched.image)
    }
}
