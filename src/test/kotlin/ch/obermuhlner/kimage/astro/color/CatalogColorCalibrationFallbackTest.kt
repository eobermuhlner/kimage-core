package ch.obermuhlner.kimage.astro.color

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.util.Log
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** The fall-back cases of `calibrateCatalogColors`: the same image instance is returned and a warning is logged. */
class CatalogColorCalibrationFallbackTest {

    @TempDir
    lateinit var tempDir: File

    private val solvedWcs = SYNTHETIC_WCS

    private class FakeCatalog(val stars: List<CatalogColorStar> = emptyList()) : ColorStarCatalog {
        var calls = 0
        override fun getColorStars(ra: Double, dec: Double, radius: Double): List<CatalogColorStar> {
            calls++
            return stars
        }
    }

    private fun run(image: Image, wcs: Map<String, String>?, catalog: ColorStarCatalog): Pair<Image, String> {
        val directory = tempDir.resolve("log${tempDir.list()!!.size}")
        val result = Log.withFile(directory) { image.calibrateCatalogColors(wcs, catalog, CatalogColorSettings()) }
        return Pair(result, directory.listFiles()!!.single().readText())
    }

    @Test
    fun `a monochrome image is returned unchanged with a warning`() {
        val image = MatrixImage(8, 8, listOf(Channel.Gray)) { _, rows, cols -> FloatMatrix(rows, cols) { _, _ -> 0.5f } }
        val (result, log) = run(image, solvedWcs, FakeCatalog())
        assertSame(image, result)
        assertTrue(log.contains("WARNING: whitebalance Catalog: the image has no red, green and blue channels"), log)
    }

    @Test
    fun `a missing plate solution returns the image unchanged with a warning`() {
        val image = syntheticStarField(syntheticStars(40, 320, redToGreen = 1.0, blueToGreen = 1.0))
        val catalog = FakeCatalog()
        val (result, log) = run(image, null, catalog)
        assertSame(image, result)
        assertTrue(log.contains("WARNING: whitebalance Catalog: no plate solution"), log)
        assertTrue(log.contains("the image is not changed"), log)
        assertTrue(catalog.calls == 0)
    }

    @Test
    fun `an empty catalog returns the image unchanged with a warning`() {
        val image = syntheticStarField(syntheticStars(40, 320, redToGreen = 1.0, blueToGreen = 1.0))
        val (result, log) = run(image, solvedWcs, FakeCatalog())
        assertSame(image, result)
        assertTrue(log.contains("WARNING: whitebalance Catalog: the catalog returned no stars"), log)
        assertTrue(log.contains("the image is not changed"), log)
    }

    @Test
    fun `an incomplete plate solution returns the image unchanged with a warning`() {
        val image = syntheticStarField(syntheticStars(40, 320, redToGreen = 1.0, blueToGreen = 1.0))
        val catalog = FakeCatalog()
        val (result, log) = run(image, mapOf("CRVAL1" to "10.0", "CRVAL2" to "20.0"), catalog)
        assertSame(image, result)
        assertTrue(log.contains("WARNING: whitebalance Catalog: the plate solution is incomplete"), log)
        assertTrue(catalog.calls == 0)
    }
}
