package ch.obermuhlner.kimage.astro.annotate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class CoordinateGridTest {

    private fun wcs(crval1: Double, crval2: Double, scale: Double = 0.00095, rotationDegrees: Double = 0.0): Map<String, String> {
        val rot = Math.toRadians(rotationDegrees)
        val cd11 = -scale * Math.cos(rot)
        val cd12 = -scale * Math.sin(rot)
        val cd21 = -scale * Math.sin(rot)
        val cd22 = scale * Math.cos(rot)
        return mapOf(
            "CTYPE1" to "RA---TAN",
            "CTYPE2" to "DEC--TAN",
            "CRVAL1" to crval1.toString(),
            "CRVAL2" to crval2.toString(),
            "CRPIX1" to "500.0",
            "CRPIX2" to "400.0",
            "CD1_1" to cd11.toString(),
            "CD1_2" to cd12.toString(),
            "CD2_1" to cd21.toString(),
            "CD2_2" to cd22.toString(),
            "CDELT1" to (-scale).toString(),
            "CDELT2" to scale.toString(),
            "CROTA1" to "0.0",
            "CROTA2" to "0.0",
        )
    }

    private fun angularDifference(a: Double, b: Double): Double {
        var d = (a - b) % 360.0
        if (d > 180) d -= 360.0
        if (d < -180) d += 360.0
        return abs(d)
    }

    @Test
    fun deprojectionIsInverseOfProjection() {
        val converter = WCSConverter(wcs(83.82, -5.39, scale = 0.01, rotationDegrees = 20.0))
        for ((ra, dec) in listOf(83.82 to -5.39, 85.0 to -3.0, 80.0 to -9.0, 86.5 to -1.0)) {
            val (x, y) = converter.convertRADecToXYOrNull(ra, dec)!!
            val (raBack, decBack) = converter.convertXYToRADecTan(x, y)
            assertEquals(0.0, angularDifference(ra, raBack), 1e-7)
            assertEquals(dec, decBack, 1e-7)
        }
    }

    private fun assertLinesAreOnTheSky(converter: WCSConverter, grid: List<GridLine>) {
        for (line in grid) {
            for (segment in line.segments) {
                for ((x, y) in segment) {
                    val (ra, dec) = converter.convertXYToRADecTan(x, y)
                    when (line.kind) {
                        GridLine.Kind.Ra -> if (abs(dec) < 89.99) assertEquals(0.0, angularDifference(ra, line.valueDegrees), 1e-6, "RA line ${line.valueDegrees} at $x,$y")
                        GridLine.Kind.Dec -> assertEquals(line.valueDegrees, dec, 1e-6, "Dec line at $x,$y")
                    }
                }
            }
        }
    }

    @Test
    fun narrowFieldHasReasonableNumberOfLines() {
        val converter = WCSConverter(wcs(83.82, -5.39))
        val grid = computeCoordinateGrid(converter, 1000, 800)

        val raLines = grid.count { it.kind == GridLine.Kind.Ra && it.segments.isNotEmpty() }
        val decLines = grid.count { it.kind == GridLine.Kind.Dec && it.segments.isNotEmpty() }
        assertTrue(raLines in 2..12, "RA lines: $raLines")
        assertTrue(decLines in 2..12, "Dec lines: $decLines")
        assertLinesAreOnTheSky(converter, grid)
    }

    @Test
    fun wideFieldDoesNotDrawMirroredLines() {
        // about 50 degrees wide: the old whole-sky sweep drew far hemisphere lines through the image
        val converter = WCSConverter(wcs(83.82, -5.39, scale = 0.05, rotationDegrees = 30.0))
        val grid = computeCoordinateGrid(converter, 1000, 800)

        assertTrue(grid.isNotEmpty())
        assertLinesAreOnTheSky(converter, grid)
    }

    @Test
    fun rightAscensionWrapAroundIsHandled() {
        val converter = WCSConverter(wcs(0.0, 20.0, scale = 0.002))
        val grid = computeCoordinateGrid(converter, 1000, 800)

        val raValues = grid.filter { it.kind == GridLine.Kind.Ra && it.segments.isNotEmpty() }.map { it.valueDegrees }
        assertTrue(raValues.all { it >= 0.0 && it < 360.0 }, "RA values must be normalized: $raValues")
        assertTrue(raValues.any { it > 180.0 } && raValues.any { it < 180.0 }, "lines on both sides of 0h: $raValues")
        assertLinesAreOnTheSky(converter, grid)
    }

    @Test
    fun poleInsideTheFieldDoesNotFail() {
        val converter = WCSConverter(wcs(10.0, 89.95, scale = 0.002))
        val grid = computeCoordinateGrid(converter, 1000, 800)

        assertTrue(grid.any { it.kind == GridLine.Kind.Ra && it.segments.isNotEmpty() })
        assertLinesAreOnTheSky(converter, grid)
    }

    @Test
    fun manualSpacingIsUsedForDeclinationLines() {
        val converter = WCSConverter(wcs(83.82, -5.39, scale = 0.001))
        val grid = computeCoordinateGrid(converter, 1000, 800, spacingDegrees = 0.25)

        val decValues = grid.filter { it.kind == GridLine.Kind.Dec && it.segments.isNotEmpty() }.map { it.valueDegrees }.sorted()
        assertTrue(decValues.size >= 2, "Dec lines: $decValues")
        for (i in 1 until decValues.size) {
            assertEquals(0.25, decValues[i] - decValues[i - 1], 1e-9)
        }
        assertLinesAreOnTheSky(converter, grid)
    }
}
