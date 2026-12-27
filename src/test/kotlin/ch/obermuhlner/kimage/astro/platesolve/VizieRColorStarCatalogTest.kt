package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.astro.color.catalogSearchRadius
import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.astro.color.SYNTHETIC_WCS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.cos
import kotlin.math.hypot

/** No test accesses the network: the download is replaced by a function. */
class VizieRColorStarCatalogTest {

    @TempDir
    lateinit var cacheDir: File

    private fun fixture(name: String) = javaClass.getResource("/vizier/$name")!!.readText()

    @Test
    fun `fixture is parsed into stars with position, magnitude and color and missing colors`() {
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, download = { fixture("gaia-colors.tsv") })
        val stars = catalog.getColorStars(83.8, -5.4, 0.5)

        assertEquals(4, stars.size)
        assertEquals(83.8, stars[0].ra, 1e-9)
        assertEquals(-5.4, stars[0].dec, 1e-9)
        assertEquals(10.123, stars[0].magnitude, 1e-9)
        assertEquals(0.82, stars[0].bpRp!!, 1e-9)
        assertEquals(-0.15, stars[3].bpRp!!, 1e-9)
        assertNull(stars[2].bpRp, "row without BP or RP has a missing color")
        assertEquals(14.0, stars[2].magnitude, 1e-9)
    }

    @Test
    fun `an empty response gives an empty list`() {
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, download = { fixture("gaia-colors-empty.tsv") })
        assertTrue(catalog.getColorStars(83.8, -5.4, 0.5).isEmpty())
    }

    @Test
    fun `the second call of the same field reads the cache and does not download`() {
        var downloads = 0
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, download = { downloads++; fixture("gaia-colors.tsv") })

        val first = catalog.getColorStars(83.8, -5.4, 0.5)
        val second = catalog.getColorStars(83.8, -5.4, 0.5)

        assertEquals(1, downloads)
        assertEquals(first, second)
    }

    @Test
    fun `a download error gives an empty list and nothing is cached`() {
        var downloads = 0
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, baseUrls = listOf("https://single.example/asu-tsv"), download = { downloads++; throw java.io.IOException("offline") })

        assertTrue(catalog.getColorStars(83.8, -5.4, 0.5).isEmpty())
        assertTrue(catalog.getColorStars(83.8, -5.4, 0.5).isEmpty())
        assertEquals(2, downloads, "a failure must not be cached")
    }

    @Test
    fun `an unparsable response gives an empty list and is not cached`() {
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, download = { "<html>error</html>" })
        assertTrue(catalog.getColorStars(83.8, -5.4, 0.5).isEmpty())
        assertEquals(0, cacheDir.listFiles()!!.size)
    }

    @Test
    fun `the cache file name differs from the one of the star catalog`() {
        VizieRColorStarCatalog(cacheDir = cacheDir, download = { fixture("gaia-colors.tsv") }).getColorStars(83.8, -5.4, 0.5)
        val name = cacheDir.listFiles()!!.single().name
        assertNotEquals("vizier_I_355_gaiadr3_83.8_-5.4_0.5.csv", name)
        assertTrue(name.contains("color"), name)
    }

    @Test
    fun `the search radius covers the image corners`() {
        val width = 3000
        val height = 2000
        val wcs = SYNTHETIC_WCS + mapOf("CRPIX1" to "${width / 2.0}", "CRPIX2" to "${height / 2.0}")
        val radius = catalogSearchRadius(wcs, width, height)
        assertNotNull(radius)

        val converter = WCSConverter(wcs)
        val centerRa = wcs["CRVAL1"]!!.toDouble()
        val centerDec = wcs["CRVAL2"]!!.toDouble()
        for ((x, y) in listOf(0.0 to 0.0, width.toDouble() to 0.0, 0.0 to height.toDouble(), width.toDouble() to height.toDouble())) {
            val (ra, dec) = converter.convertXYToRADec(x, y)
            val distance = hypot((ra - centerRa) * cos(Math.toRadians(centerDec)), dec - centerDec)
            assertTrue(radius!! >= distance, "corner $x,$y at $distance degrees is outside the radius $radius")
        }
        assertTrue(radius!! < 2.0 * hypot(width.toDouble(), height.toDouble()) / 2 * 0.001, "radius $radius is not excessive")
    }

    @Test
    fun `the search radius of an incomplete plate solution is null`() {
        assertNull(catalogSearchRadius(mapOf("CRVAL1" to "1.0"), 100, 100))
    }
}
