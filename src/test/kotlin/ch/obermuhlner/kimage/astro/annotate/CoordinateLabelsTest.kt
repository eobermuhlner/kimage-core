package ch.obermuhlner.kimage.astro.annotate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoordinateLabelsTest {

    private val minute = 15.0 / 60.0 // 1 minute of RA in degrees
    private val hour = 15.0
    private val second = 15.0 / 3600.0

    @Test
    fun rightAscensionFormatFollowsTheStep() {
        assertEquals("5h", formatRightAscension(75.0, hour))
        assertEquals("5h35m", formatRightAscension(83.75, minute))
        assertEquals("5h35m20s", formatRightAscension(83.8333333333, 10 * second))
    }

    @Test
    fun rightAscensionWrapsAroundAtTwentyFourHours() {
        assertEquals("0h", formatRightAscension(359.9999999, hour))
        assertEquals("0h00m", formatRightAscension(0.0, minute))
    }

    @Test
    fun declinationFormatFollowsTheStep() {
        assertEquals("-5°", formatDeclination(-5.0, 1.0))
        assertEquals("-5°30′", formatDeclination(-5.5, 10.0 / 60.0))
        assertEquals("+20°15′", formatDeclination(20.25, 15.0 / 60.0))
        assertEquals("-5°00′20″", formatDeclination(-5.0 - 20.0 / 3600.0, 10.0 / 3600.0))
    }

    @Test
    fun declinationZeroHasNoMinusSign() {
        assertEquals("+0°", formatDeclination(0.0, 1.0))
        assertEquals("+0°", formatDeclination(-1e-12, 1.0))
    }

    private fun line(kind: GridLine.Kind, value: Double, label: String, vararg points: Pair<Double, Double>) =
        GridLine(kind, value, listOf(points.toList()), label)

    @Test
    fun rightAscensionLineLabelIsAtTheBottomBorder() {
        val grid = listOf(line(GridLine.Kind.Ra, 80.0, "RA", 100.0 to -50.0, 100.0 to 450.0))
        val labels = computeBorderLabels(grid, 200, 400)

        assertEquals(1, labels.size)
        assertEquals(BorderLabel.Side.Bottom, labels[0].side)
        assertEquals(100.0, labels[0].position, 1e-9)
        assertEquals("RA", labels[0].text)
    }

    @Test
    fun declinationLineLabelIsAtTheLeftBorder() {
        val grid = listOf(line(GridLine.Kind.Dec, -5.0, "DEC", -10.0 to 50.0, 300.0 to 50.0))
        val labels = computeBorderLabels(grid, 200, 400)

        assertEquals(1, labels.size)
        assertEquals(BorderLabel.Side.Left, labels[0].side)
        assertEquals(50.0, labels[0].position, 1e-9)
    }

    @Test
    fun crossingIsInterpolatedAlongTheSegment() {
        // diagonal Dec line enters the left border at y = 100
        val grid = listOf(line(GridLine.Kind.Dec, -5.0, "DEC", -50.0 to 0.0, 50.0 to 200.0))
        val labels = computeBorderLabels(grid, 200, 400)

        assertEquals(BorderLabel.Side.Left, labels[0].side)
        assertEquals(100.0, labels[0].position, 1e-9)
    }

    @Test
    fun fallsBackToOtherBordersIfThePreferredOneIsNotCrossed() {
        // vertical Dec line never touches the left or right border
        val dec = line(GridLine.Kind.Dec, -5.0, "DEC", 100.0 to -10.0, 100.0 to 410.0)
        // horizontal RA line never touches the bottom or top border
        val ra = line(GridLine.Kind.Ra, 80.0, "RA", -10.0 to 100.0, 210.0 to 100.0)
        val labels = computeBorderLabels(listOf(dec, ra), 200, 400)

        assertEquals(BorderLabel.Side.Top, labels.single { it.text == "DEC" }.side)
        assertEquals(BorderLabel.Side.Left, labels.single { it.text == "RA" }.side)
    }

    @Test
    fun lineInsideTheImageHasNoLabel() {
        val grid = listOf(line(GridLine.Kind.Ra, 80.0, "RA", 100.0 to 50.0, 100.0 to 300.0))
        assertTrue(computeBorderLabels(grid, 200, 400).isEmpty())
    }

    @Test
    fun gridLinesFromAWcsCarryLabels() {
        val wcs = mapOf(
            "CRVAL1" to "83.82", "CRVAL2" to "-5.39", "CRPIX1" to "500.0", "CRPIX2" to "400.0",
            "CD1_1" to "-0.00095", "CD1_2" to "0.0", "CD2_1" to "0.0", "CD2_2" to "0.00095",
            "CDELT1" to "-0.00095", "CDELT2" to "0.00095", "CROTA1" to "0.0", "CROTA2" to "0.0",
        )
        val grid = computeCoordinateGrid(WCSConverter(wcs), 1000, 800)

        assertTrue(grid.all { it.label.isNotBlank() })
        assertTrue(grid.filter { it.kind == GridLine.Kind.Ra }.all { it.label.contains('h') })
        assertTrue(grid.filter { it.kind == GridLine.Kind.Dec }.all { it.label.contains('°') })

        val labels = computeBorderLabels(grid, 1000, 800)
        assertTrue(labels.any { it.side == BorderLabel.Side.Bottom })
        assertTrue(labels.any { it.side == BorderLabel.Side.Left })
    }
}
