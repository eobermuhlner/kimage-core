package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.astro.align.Star
import ch.obermuhlner.kimage.astro.process.AstroProcess
import ch.obermuhlner.kimage.astro.process.PlatesolveConfig
import ch.obermuhlner.kimage.astro.process.PlatesolveType
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.TargetConfig
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** No test accesses the network: the catalog and the download are replaced. */
class InternalPlateSolverSearchTest {

    @TempDir
    lateinit var cacheDir: File

    private class RecordingCatalog : StarCatalog {
        val radii = mutableListOf<Double>()
        override fun getStars(ra: Double, dec: Double, radius: Double): List<Star> {
            radii += radius
            return emptyList()
        }
    }

    private fun blankImage() = MatrixImage(10, 10, ch.obermuhlner.kimage.core.image.Channel.Gray to FloatMatrix(10, 10))

    @Test
    fun `search radius is derived from the field of view when known`() {
        val catalog = RecordingCatalog()
        InternalPlateSolver(catalog, fov = 1.76).solve(blankImage(), File("x.tif"), 115.0, -14.0)

        assertEquals(1, catalog.radii.size)
        assertTrue(catalog.radii[0] > 1.76 * 0.7, "covers the half diagonal of the field: ${catalog.radii[0]}")
        assertTrue(catalog.radii[0] < 2.0, "is smaller than the default: ${catalog.radii[0]}")
    }

    @Test
    fun `explicit search radius wins over the field of view`() {
        val catalog = RecordingCatalog()
        InternalPlateSolver(catalog, fov = 1.76).solve(blankImage(), File("x.tif"), 115.0, -14.0, 0.5)
        assertEquals(0.5, catalog.radii[0], 1e-9)
    }

    @Test
    fun `search radius defaults to 2 degrees without field of view`() {
        val catalog = RecordingCatalog()
        InternalPlateSolver(catalog).solve(blankImage(), File("x.tif"), 115.0, -14.0)
        assertEquals(2.0, catalog.radii[0], 1e-9)
    }

    @Test
    fun `the internal solver of the process gets the field of view of the target`() {
        val config = ProcessConfig(target = TargetConfig(fov = 1.5), platesolve = PlatesolveConfig(enabled = true, platesolveType = PlatesolveType.Internal))
        val solver = AstroProcess(config).plateSolverFactory(config.platesolve) as InternalPlateSolver
        assertEquals(1.5, solver.fov)
    }

    @Test
    fun `star catalog requests only bright stars with a large row limit`() {
        val urls = mutableListOf<String>()
        val catalog = VizieRStarCatalog(cacheDir = cacheDir, baseUrls = listOf("https://x.example/asu-tsv"), download = { url ->
            urls += url
            javaClass.getResource("/vizier/gaia-colors.tsv")!!.readText()
        })

        catalog.getStars(83.8, -5.4, 1.0)

        val url = urls.single()
        assertTrue(url.contains("phot_g_mean_mag=%3C"), "magnitude constraint is missing: $url")
        val maxRows = Regex("-out.max=(\\d+)").find(url)!!.groupValues[1].toInt()
        assertTrue(maxRows >= 10000, "row limit too small: $maxRows")
    }

    @Test
    fun `star catalog cache file name depends on the query so that old caches are not reused`() {
        VizieRStarCatalog(cacheDir = cacheDir, baseUrls = listOf("https://x.example/asu-tsv"), download = {
            javaClass.getResource("/vizier/gaia-colors.tsv")!!.readText()
        }).getStars(83.8, -5.4, 1.0)

        val name = cacheDir.listFiles()!!.single().name
        assertNotEquals("vizier_I_355_gaiadr3_83.8_-5.4_1.0.csv", name)
    }
}
