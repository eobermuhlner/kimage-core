package ch.obermuhlner.kimage.astro.platesolve

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** No test accesses the network: the download is replaced by a function. */
class VizieRMirrorFallbackTest {

    @TempDir
    lateinit var cacheDir: File

    private val primary = "https://primary.example/viz-bin/asu-tsv"
    private val mirror = "https://mirror.example/viz-bin/asu-tsv"

    private fun fixture(name: String) = javaClass.getResource("/vizier/$name")!!.readText()

    @Test
    fun `default hosts contain the CDS server first and at least one mirror`() {
        assertEquals("https://vizier.cds.unistra.fr/viz-bin/asu-tsv", VIZIER_BASE_URLS.first())
        assertTrue(VIZIER_BASE_URLS.size >= 2)
    }

    @Test
    fun `color catalog uses the mirror when the first server fails`() {
        val urls = mutableListOf<String>()
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { url ->
            urls += url
            if (url.startsWith(primary)) throw java.io.FileNotFoundException("404") else fixture("gaia-colors.tsv")
        })

        assertEquals(4, catalog.getColorStars(83.8, -5.4, 0.5).size)
        assertEquals(2, urls.size)
        assertTrue(urls[0].startsWith(primary))
        assertTrue(urls[1].startsWith(mirror))
    }

    @Test
    fun `color catalog uses the mirror when the first server returns an unparsable page`() {
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { url ->
            if (url.startsWith(primary)) "<html>unavailable</html>" else fixture("gaia-colors.tsv")
        })

        assertEquals(4, catalog.getColorStars(83.8, -5.4, 0.5).size)
    }

    @Test
    fun `color catalog does not ask the mirror when the first server works`() {
        val urls = mutableListOf<String>()
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { url ->
            urls += url
            fixture("gaia-colors.tsv")
        })

        catalog.getColorStars(83.8, -5.4, 0.5)
        assertEquals(1, urls.size)
    }

    @Test
    fun `color catalog gives an empty list and caches nothing when all servers fail`() {
        val catalog = VizieRColorStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { throw java.io.IOException("offline") })

        assertTrue(catalog.getColorStars(83.8, -5.4, 0.5).isEmpty())
        assertEquals(0, cacheDir.listFiles()!!.size)
    }

    @Test
    fun `star catalog uses the mirror when the first server fails`() {
        val urls = mutableListOf<String>()
        val catalog = VizieRStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { url ->
            urls += url
            if (url.startsWith(primary)) throw java.io.FileNotFoundException("404") else fixture("gaia-colors.tsv")
        })

        assertEquals(4, catalog.getStars(83.8, -5.4, 0.5).size)
        assertTrue(urls[0].startsWith(primary))
        assertTrue(urls[1].startsWith(mirror))
    }

    @Test
    fun `star catalog uses the mirror when the first server returns an unparsable page`() {
        val catalog = VizieRStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { url ->
            if (url.startsWith(primary)) "<html>unavailable</html>" else fixture("gaia-colors.tsv")
        })

        assertEquals(4, catalog.getStars(83.8, -5.4, 0.5).size)
    }

    @Test
    fun `star catalog gives an empty list and caches nothing when all servers fail`() {
        val catalog = VizieRStarCatalog(cacheDir = cacheDir, baseUrls = listOf(primary, mirror), download = { throw java.io.IOException("offline") })

        assertTrue(catalog.getStars(83.8, -5.4, 0.5).isEmpty())
        assertEquals(0, cacheDir.listFiles()!!.size)
    }
}
