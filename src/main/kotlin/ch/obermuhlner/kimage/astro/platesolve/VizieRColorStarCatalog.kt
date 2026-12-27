package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.astro.color.CatalogColorStar
import ch.obermuhlner.kimage.astro.color.ColorStarCatalog
import ch.obermuhlner.kimage.util.Log
import java.io.File

/**
 * A [ColorStarCatalog] that fetches position, Gaia G magnitude and BP-RP color from VizieR and caches the response.
 *
 * The cache file name differs from the one of [VizieRStarCatalog]. A network or parse error returns an empty list.
 *
 * @property maxMagnitude only stars brighter than this Gaia G magnitude are requested
 * @property maxRows maximum number of requested rows
 * @property baseUrls VizieR servers, tried in order until one delivers a valid response
 * @property download returns the response for an URL, replaceable for tests
 */
class VizieRColorStarCatalog(
    private val catalogId: String = "I/355/gaiadr3",
    private val cacheDir: File = File(System.getProperty("user.home"), ".kimage-astro-process/star-catalog"),
    private val maxMagnitude: Double = 18.0,
    private val maxRows: Int = 100000,
    private val baseUrls: List<String> = VIZIER_BASE_URLS,
    private val download: (String) -> String = ::defaultVizieRDownload,
) : ColorStarCatalog {

    override fun getColorStars(ra: Double, dec: Double, radius: Double): List<CatalogColorStar> {
        val cacheFile = File(cacheDir, "vizier_color_${catalogId.replace("/", "_")}_${ra}_${dec}_${radius}_${maxMagnitude}_$maxRows.tsv")
        val content: String
        if (cacheFile.exists()) {
            content = cacheFile.readText()
        } else {
            val query = "-c.ra=$ra&-c.dec=$dec&-c.rd=$radius&-out.max=$maxRows&-out=RA_ICRS&-out=DE_ICRS&-out=Gmag&-out=BP-RP&Gmag=%3C$maxMagnitude"
            Log.info("Downloading color star catalog data for RA=$ra Dec=$dec Radius=$radius...")
            content = downloadFromVizieR(baseUrls, catalogId, query, download) { parseVizieRColorTSV(it) != null }
                ?: return emptyList()
            cacheDir.mkdirs()
            cacheFile.writeText(content)
        }
        val stars = parseVizieRColorTSV(content) ?: return emptyList()
        Log.info("Parsed ${stars.size} color stars from catalog")
        return stars
    }
}

/** Parses the tab separated VizieR response, `null` if it has no column header and separator line. */
internal fun parseVizieRColorTSV(content: String): List<CatalogColorStar>? {
    val lines = content.lines().filter { !it.startsWith("#") }
    val separator = lines.indexOfFirst { it.startsWith("---") }
    if (separator < 1) return null
    val header = lines.subList(0, separator).first { it.isNotBlank() }.split('\t').map { it.trim() }
    val raIndex = header.indexOf("RA_ICRS")
    val decIndex = header.indexOf("DE_ICRS")
    val magIndex = header.indexOf("Gmag")
    val colorIndex = header.indexOf("BP-RP")
    if (raIndex < 0 || decIndex < 0 || magIndex < 0 || colorIndex < 0) return null

    val stars = mutableListOf<CatalogColorStar>()
    for (line in lines.drop(separator + 1)) {
        if (line.isBlank()) continue
        val parts = line.split('\t').map { it.trim() }
        val ra = parts.getOrNull(raIndex)?.toDoubleOrNull() ?: continue
        val dec = parts.getOrNull(decIndex)?.toDoubleOrNull() ?: continue
        val magnitude = parts.getOrNull(magIndex)?.toDoubleOrNull() ?: continue
        stars += CatalogColorStar(ra, dec, magnitude, parts.getOrNull(colorIndex)?.toDoubleOrNull())
    }
    return stars
}
