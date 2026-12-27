package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.util.Log
import ch.obermuhlner.kimage.astro.align.Star
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Interface for star catalogs.
 */
interface StarCatalog {
    fun getStars(ra: Double, dec: Double, radius: Double): List<Star>
}

/** VizieR servers in the order they are tried: the CDS server first, then its mirrors. */
internal val VIZIER_BASE_URLS = listOf(
    "https://vizier.cds.unistra.fr/viz-bin/asu-tsv",
    "https://vizier.cfa.harvard.edu/viz-bin/asu-tsv",
)

internal fun defaultVizieRDownload(url: String): String {
    val connection = URL(url).openConnection()
    connection.connectTimeout = 30000
    connection.readTimeout = 120000
    return connection.getInputStream().bufferedReader().use { it.readText() }
}

/**
 * Downloads [query] from the first of the [baseUrls] that answers with a response accepted by [isValid].
 * Errors and invalid responses (such as an HTML error page) are logged and the next server is tried.
 *
 * @return the response, or `null` if no server delivered a valid response
 */
internal fun downloadFromVizieR(
    baseUrls: List<String>,
    catalogId: String,
    query: String,
    download: (String) -> String,
    isValid: (String) -> Boolean,
): String? {
    for (baseUrl in baseUrls) {
        val url = "$baseUrl?-source=$catalogId&$query"
        Log.info("VizieR URL: $url")
        try {
            val content = download(url)
            if (isValid(content)) {
                return content
            }
            Log.info("Error parsing the VizieR response from $baseUrl")
        } catch (e: Exception) {
            Log.info("Error downloading from VizieR $baseUrl: ${e.message}")
        }
    }
    return null
}

/**
 * A StarCatalog implementation that fetches data from VizieR and caches it locally.
 *
 * Only stars brighter than [maxMagnitude] are requested: VizieR returns the rows nearest to the center first,
 * so without a limit the row limit is filled with faint stars from a tiny area around the center.
 *
 * @property baseUrls VizieR servers, tried in order until one delivers a valid response
 * @property download returns the response for an URL, replaceable for tests
 * @property maxMagnitude only stars brighter than this magnitude are requested
 * @property maxRows maximum number of requested rows
 */
class VizieRStarCatalog(
    private val catalogId: String = "I/355/gaiadr3", // Gaia DR3
    private val cacheDir: File = File(System.getProperty("user.home"), ".kimage-astro-process/star-catalog"),
    private val baseUrls: List<String> = VIZIER_BASE_URLS,
    private val download: (String) -> String = ::defaultVizieRDownload,
    private val maxMagnitude: Double = 15.0,
    private val maxRows: Int = 20000,
) : StarCatalog {

    init {
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
    }

    override fun getStars(ra: Double, dec: Double, radius: Double): List<Star> {
        val magColumn = if (catalogId.contains("gaiadr3")) "phot_g_mean_mag" else "mag"
        val query = "-c.ra=$ra&-c.dec=$dec&-c.rd=$radius&-out.max=$maxRows&-out=_RA&-out=_DE&-out=$magColumn&$magColumn=%3C$maxMagnitude"
        val cacheFile = File(cacheDir, "vizier_${catalogId.replace("/", "_")}_${ra}_${dec}_${radius}_${maxMagnitude}_$maxRows.csv")

        if (!cacheFile.exists()) {
            Log.info("Downloading star catalog data for RA=$ra Dec=$dec Radius=$radius...")
            val content = downloadFromVizieR(baseUrls, catalogId, query, download) { response ->
                response.lines().any { it.startsWith("---") }
            } ?: return emptyList()
            cacheFile.writeText(content)
        }

        val stars = parseVizieRTSV(cacheFile)
        Log.info("Parsed ${stars.size} stars from catalog")
        return stars
    }

    private fun parseVizieRTSV(file: File): List<Star> {
        val stars = mutableListOf<Star>()
        var dataStarted = false
        file.forEachLine { line ->
            if (line.startsWith("---")) {
                dataStarted = true
                return@forEachLine
            }
            if (!dataStarted) {
                return@forEachLine
            }
            
            val parts = line.split(Regex("\\s+")).filter { it.isNotEmpty() }.map { it.trim() }
            if (parts.size >= 2) {
                val ra = parts[0].toDoubleOrNull()
                val dec = parts[1].toDoubleOrNull()
                val mag = if (parts.size >= 3) parts[2].toDoubleOrNull() ?: 20.0 else 20.0
                if (ra != null && dec != null) {
                    val brightness = (20.0 - mag).coerceIn(0.0, 20.0) / 20.0
                    stars.add(Star(ra, dec, brightness, 1.0, 1.0))
                } else {
                    // Log.info("Failed to parse RA/Dec from parts: $parts")
                }
            } else {
                // Log.info("Too few parts in line: $line -> $parts")
            }
        }
        return stars
    }
}
