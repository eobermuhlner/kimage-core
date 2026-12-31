package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.astro.process.readStackedMetadata
import ch.obermuhlner.kimage.astro.process.stackedMetadataFile
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.imageExtension
import nom.tam.fits.Header
import nom.tam.util.BufferedDataInputStream
import java.io.File

/** Where the position of a panel on the sky comes from. */
enum class PlacementSource { PlateSolver, Header }

/** How far the position of a panel can be trusted, a WCS from the header is only an approximation. */
enum class PlacementConfidence { Normal, Lower }

/** The [wcs] of a stacked panel and how it was found. */
data class PanelPlacement(val wcs: TanWcs, val source: PlacementSource, val confidence: PlacementConfidence)

/** Finds where a stacked panel lies on the sky. */
interface PanelWcsResolver {
    /** The placement of the stacked [image] of the [panel] in the [stackedFile], `null` if the panel cannot be placed. */
    fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement?
}

/** Tries the [resolvers] in order and returns the first placement. */
class FallbackPanelWcsResolver(private val resolvers: List<PanelWcsResolver>) : PanelWcsResolver {
    constructor(vararg resolvers: PanelWcsResolver) : this(resolvers.toList())

    override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? =
        resolvers.firstNotNullOfOrNull { it.resolve(panel, stackedFile, image) }
}

/** Uses the plate solve that was already done for the stacked panel and is stored in its metadata. */
class MetadataPanelWcsResolver : PanelWcsResolver {
    override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? {
        val metadataFile = stackedMetadataFile(stackedFile)
        if (!metadataFile.isFile) return null
        val wcs = readStackedMetadata(metadataFile).wcs?.let { TanWcs.fromMap(it) } ?: return null
        return PanelPlacement(wcs, PlacementSource.PlateSolver, PlacementConfidence.Normal)
    }
}

/** Uses the WCS keywords in the header of the stacked FITS file, with lower confidence. */
class HeaderPanelWcsResolver : PanelWcsResolver {
    override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? {
        val wcs = TanWcs.fromMap(readFitsWcs(stackedFile)) ?: return null
        return PanelPlacement(wcs, PlacementSource.Header, PlacementConfidence.Lower)
    }
}

/**
 * Plate solves the stacked panel with the [solver], using the RA/DEC of the FITS header of the stacked panel
 * (or else of its first light frame) as search hint.
 *
 * @param workingDirectory the directory the directories of the panel sessions are relative to
 * @param searchRadius the search radius in degrees passed to the solver, `null` for the default of the solver
 */
class SolverPanelWcsResolver(
    private val solver: PlateSolver,
    private val workingDirectory: File,
    private val searchRadius: Double? = null,
) : PanelWcsResolver {
    override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? {
        val hint = (listOf(stackedFile) + firstLightFrames(panel)).firstNotNullOfOrNull { readRaDecHint(it) }
        val result = try {
            solver.solve(image, stackedFile, hint?.first, hint?.second, searchRadius)
        } catch (e: Exception) {
            null
        } ?: return null
        val wcs = TanWcs.fromMap(result) ?: return null
        return PanelPlacement(wcs, PlacementSource.PlateSolver, PlacementConfidence.Normal)
    }

    private fun firstLightFrames(panel: Panel): List<File> =
        panel.sessions.mapNotNull { session ->
            workingDirectory.resolve(session.directory).listFiles().orEmpty()
                .filter { it.isFile && it.imageExtension in listOf("fits", "fit", "fts") }
                .minByOrNull { it.name }
        }
}

/** The sky position (RA, Dec in degrees) in the FITS header of the [file], `null` if it is not FITS or has none. */
fun readRaDecHint(file: File): Pair<Double, Double>? {
    if (file.extension.lowercase() !in listOf("fits", "fit", "fts")) return null
    val header = try {
        file.inputStream().use { Header.readHeader(BufferedDataInputStream(it)) } ?: return null
    } catch (_: Exception) {
        return null
    }
    fun text(key: String): String? = if (header.containsKey(key)) header.getStringValue(key) ?: header.getDoubleValue(key).toString() else null

    val ra = text("RA")?.toDoubleOrNull()
    val dec = text("DEC")?.toDoubleOrNull()
    if (ra != null && dec != null) return Pair(ra, dec)

    val objectRa = text("OBJCTRA")?.let { parseSexagesimal(it) }
    val objectDec = text("OBJCTDEC")?.let { parseSexagesimal(it) }
    if (objectRa != null && objectDec != null) {
        // OBJCTRA is in hours unless it is already given in degrees as a plain number
        val raDegrees = if (text("OBJCTRA")!!.toDoubleOrNull() != null) objectRa else objectRa * 15.0
        return Pair(raDegrees, objectDec)
    }
    return null
}

/** Parses `"05 35 17.3"`, `"-05:23:28"` or `"12.5"` into a number of the first unit. */
internal fun parseSexagesimal(text: String): Double? {
    val trimmed = text.trim()
    val negative = trimmed.startsWith("-")
    val parts = trimmed.trimStart('+', '-').split(' ', ':').filter { it.isNotEmpty() }.map { it.toDoubleOrNull() ?: return null }
    if (parts.isEmpty() || parts.size > 3) return null
    val value = parts.indices.sumOf { parts[it] / Math.pow(60.0, it.toDouble()) }
    return if (negative) -value else value
}
