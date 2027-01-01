package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
import ch.obermuhlner.kimage.astro.process.BranchConfig
import ch.obermuhlner.kimage.astro.process.EnhanceConfig
import ch.obermuhlner.kimage.astro.process.EnhanceStepConfig
import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import nom.tam.fits.Fits
import nom.tam.fits.FitsFactory
import nom.tam.fits.Header
import nom.tam.util.BufferedDataInputStream
import nom.tam.util.BufferedFile
import java.io.File

/** A stacked panel with its size and WCS, the image is only loaded while the panel is blended. */
class StitchPanel(
    val name: String,
    val width: Int,
    val height: Int,
    val wcs: TanWcs,
    val image: () -> Image,
)

/** The stitched [image] on the [canvas], with the number of panels that cover every pixel. */
class StitchedMosaic(
    val image: Image,
    val canvas: MosaicCanvas,
    private val panelCount: ByteArray,
    /** Per panel name the root mean square difference to its neighbours in the overlaps after matching, absent for panels without overlap or without matching. */
    val panelResiduals: Map<String, Double> = emptyMap(),
) {
    /** True if at least one panel has data at the canvas pixel. */
    fun coverage(x: Int, y: Int): Boolean = panelCount[y * canvas.width + x] > 0

    /** The coverage as a mask for the enhance stage: 1 where at least one panel has data, 0 elsewhere (rows are the canvas height). */
    fun coverageMask(): Matrix {
        val mask = FloatMatrix(canvas.height, canvas.width)
        for (index in panelCount.indices) if (panelCount[index] > 0) mask[index] = 1.0
        return mask
    }

    /** True if at least two panels have data at the canvas pixel. */
    fun overlaps(x: Int, y: Int): Boolean = panelCount[y * canvas.width + x] > 1
}

/** The blending weight grows over this many pixels from the edge of a panel, further inside all pixels have the same weight. */
const val DEFAULT_FEATHER_WIDTH = 128

/** A band of the canvas has at most this many pixels, unless a single row is wider. */
const val DEFAULT_BAND_PIXELS = 1 shl 20

/** The corrections for the matching are estimated on a canvas with at most this many pixels along the longer side. */
private const val MATCHING_CANVAS_SIZE = 2000

private const val ASSUMED_CHANNELS = 3

/** The enhance stage holds the mask as floats (4 bytes) and the fill needs about 16 bytes per pixel for its temporary arrays. */
private const val MASK_AND_FILL_BYTES_PER_PIXEL = 20L

/**
 * Fails if a canvas of the size of [canvas] cannot be held in [availableMemory]: the result needs 4 bytes per pixel and channel,
 * 1 byte for the coverage, the coverage mask and the fill of the uncovered area, and the enhance stage holds [copies] copies of the image
 * (see [imageCopiesOfEnhance]: the working image and every high dynamic range exposure).
 */
internal fun checkCanvasFits(canvas: MosaicCanvas, availableMemory: Long, copies: Int = 2) {
    val pixels = canvas.width.toLong() * canvas.height
    val needed = pixels * (ASSUMED_CHANNELS * 4L * copies + 1 + MASK_AND_FILL_BYTES_PER_PIXEL)
    require(pixels <= Int.MAX_VALUE && needed <= availableMemory * 0.8) {
        "The mosaic canvas of ${canvas.width} x ${canvas.height} pixels needs about ${needed / (1024 * 1024)} MB of memory (the result and $copies copies for the enhance steps) " +
            "but only ${availableMemory / (1024 * 1024)} MB are available: set mosaic.outputScale to a smaller value or give the program more memory (-Xmx)"
    }
}

/**
 * The number of copies of the image that the enhance steps hold at the same time: the stitched image, the working image
 * and one image per `addToHighDynamicRange` exposure (the branches run one after the other, the largest counts).
 */
fun imageCopiesOfEnhance(enhance: EnhanceConfig): Int {
    fun exposures(steps: List<EnhanceStepConfig>) = steps.count { it.enabled && it.addToHighDynamicRange }
    fun branchExposures(branches: List<BranchConfig>?): Int =
        branches.orEmpty().maxOfOrNull { exposures(it.steps) + branchExposures(it.branches) } ?: 0
    return 2 + exposures(enhance.steps) + branchExposures(enhance.branches)
}

/**
 * Blends the [panels] on one canvas: every panel is reprojected, matched to its neighbours (see [matchPanels]),
 * weighted with [featherWeights] and the result is the weighted mean `sum(w * v) / sum(w)`; pixels without any panel stay 0.
 *
 * [outputScale] is the `mosaic.outputScale` (it selects the pixel scale of the canvas directly, a full size canvas is never built),
 * [normalizeScale] and [matchBackground] the settings of the same name.
 * The corrections are applied to the linear data before the blend.
 *
 * The canvas is blended in bands of [bandHeight] rows (default: about [DEFAULT_BAND_PIXELS] pixels), only the panels that touch the band
 * are loaded, one at a time. The result does not depend on the band height.
 * The weights grow over [featherWidth] pixels from the edge of a panel.
 */
fun stitchPanels(
    panels: List<StitchPanel>,
    resampling: Resampling,
    outputScale: Double,
    normalizeScale: Boolean = false,
    matchBackground: MatchBackground = MatchBackground.None,
    bandHeight: Int? = null,
    featherWidth: Int = DEFAULT_FEATHER_WIDTH,
    availableMemory: Long = Runtime.getRuntime().maxMemory(),
    enhanceCopies: Int = 2,
): StitchedMosaic {
    val footprints = panels.map { PanelFootprint(it.name, it.wcs, it.width, it.height) }
    val canvas = computeCanvas(footprints, outputScale)
    checkCanvasFits(canvas, availableMemory, enhanceCopies)
    val width = canvas.width
    val height = canvas.height

    var channels: List<Channel>? = null
    fun load(panel: StitchPanel): Image {
        val image = panel.image()
        if (channels == null) channels = image.channels
        check(image.channels == channels) { "The panel ${panel.name} has the channels ${image.channels}, the other panels have $channels" }
        return image
    }

    // corrections per channel and panel, estimated on a small canvas and applied before the blend
    var corrections: List<List<PanelCorrection>>? = null
    val panelResiduals = mutableMapOf<String, Double>()
    if (normalizeScale || matchBackground != MatchBackground.None) {
        val matchingScale = minOf(1.0, MATCHING_CANVAS_SIZE.toDouble() / maxOf(width, height))
        val matchingCanvas = if (matchingScale >= 1.0) canvas else computeCanvas(footprints, outputScale * matchingScale)
        val reprojected = mutableListOf<Pair<Int, ReprojectedPanel>>()
        for ((index, panel) in panels.withIndex()) {
            val image = load(panel)
            reprojectPanel(image, panel.wcs, matchingCanvas, resampling)?.let { reprojected += Pair(index, it) }
        }
        val matchedChannels = channels ?: error("No panel to stitch")
        val residualsPerChannel = mutableListOf<List<Double>>()
        corrections = matchedChannels.indices.map { c ->
            val matching = matchPanels(
                reprojected.map { (_, it) -> MatchPanel(it.x0, it.y0, it.width, it.height, it.channels[c], it.valid) },
                matchingCanvas.width, matchingCanvas.height, normalizeScale, matchBackground,
            )
            val perPanel = MutableList(panels.size) { PanelCorrection() }
            for ((position, pair) in reprojected.withIndex()) perPanel[pair.first] = matching.corrections[position]
            residualsPerChannel += matching.residuals
            perPanel
        }
        for ((position, pair) in reprojected.withIndex()) {
            val values = residualsPerChannel.map { it[position] }.filter { !it.isNaN() }
            if (values.isNotEmpty()) panelResiduals[panels[pair.first].name] = values.average()
        }
    }

    val rectangles = panels.map { canvasRectangle(it.width, it.height, it.wcs, canvas) }
    val panelCount = ByteArray(width * height)
    var outputs: List<FloatMatrix>? = null

    val bandRows = (bandHeight ?: maxOf(1, DEFAULT_BAND_PIXELS / width)).coerceAtLeast(1)
    val margin = featherWidth + 2 // pixels further than the feather width from a band are not needed for its weights
    var bandStart = 0
    while (bandStart < height) {
        val bandEnd = minOf(height, bandStart + bandRows) // exclusive
        var weighted: List<FloatArray>? = null
        var weightSum: FloatArray? = null

        for ((panelIndex, panel) in panels.withIndex()) {
            val rectangle = rectangles[panelIndex] ?: continue
            if (rectangle.y1 < bandStart || rectangle.y0 >= bandEnd) continue

            val image = load(panel)
            val rows = maxOf(0, bandStart - margin)..minOf(height - 1, bandEnd - 1 + margin)
            val reprojected = reprojectPanel(image, panel.wcs, canvas, resampling, rows) ?: continue
            val weights = featherWeights(reprojected.valid, reprojected.width, reprojected.height, featherWidth)

            val bandWeighted = weighted ?: List(image.channels.size) { FloatArray(width * (bandEnd - bandStart)) }.also { weighted = it }
            val bandWeightSum = weightSum ?: FloatArray(width * (bandEnd - bandStart)).also { weightSum = it }
            for (y in maxOf(bandStart, reprojected.y0) until minOf(bandEnd, reprojected.y0 + reprojected.height)) {
                val ly = y - reprojected.y0
                for (lx in 0 until reprojected.width) {
                    val local = ly * reprojected.width + lx
                    if (!reprojected.valid[local]) continue
                    val x = reprojected.x0 + lx
                    val index = (y - bandStart) * width + x
                    val w = weights[local]
                    bandWeightSum[index] += w
                    val countIndex = y * width + x
                    if (panelCount[countIndex] < Byte.MAX_VALUE) panelCount[countIndex]++
                    for (c in bandWeighted.indices) {
                        val correction = corrections?.get(c)?.get(panelIndex) ?: PanelCorrection()
                        val value = if (correction.isIdentity) reprojected.channels[c][local].toDouble()
                        else correction.apply(reprojected.channels[c][local].toDouble(), x, y, width, height)
                        bandWeighted[c][index] += (w * value).toFloat()
                    }
                }
            }
        }

        val bandWeighted = weighted
        val bandWeightSum = weightSum
        if (bandWeighted != null && bandWeightSum != null) {
            val matrices = outputs ?: bandWeighted.indices.map { FloatMatrix(height, width) }.also { outputs = it }
            for (y in bandStart until bandEnd) {
                for (x in 0 until width) {
                    val index = (y - bandStart) * width + x
                    val w = bandWeightSum[index]
                    if (w > 0f) {
                        for (c in matrices.indices) matrices[c][y, x] = (bandWeighted[c][index] / w).toDouble()
                    }
                }
            }
        }
        bandStart = bandEnd
    }

    val usedChannels = channels ?: error("No panel to stitch")
    val matrices = outputs ?: usedChannels.map { FloatMatrix(height, width) }
    return StitchedMosaic(MatrixImage(width, height, usedChannels, matrices), canvas, panelCount, panelResiduals)
}

private val WCS_KEYS = listOf("CRVAL1", "CRVAL2", "CRPIX1", "CRPIX2", "CDELT1", "CDELT2", "CROTA1", "CROTA2", "CD1_1", "CD1_2", "CD2_1", "CD2_2")

/** The WCS keywords of the primary header of a FITS file, empty if there are none or the file is not FITS. */
fun readFitsWcs(file: File): Map<String, String> {
    if (file.extension.lowercase() !in listOf("fits", "fit")) return emptyMap()
    return try {
        val header = file.inputStream().use { Header.readHeader(BufferedDataInputStream(it)) } ?: return emptyMap()
        WCS_KEYS.filter { header.containsKey(it) }.associateWith { header.getDoubleValue(it).toString() }
    } catch (_: Exception) {
        emptyMap()
    }
}

/** Writes the [image] as FITS (like `ImageWriter`) with the WCS keywords in the header. */
fun writeFitsWithWcs(image: Image, wcs: Map<String, String>, output: File) {
    output.parentFile?.mkdirs()
    val data = Array(image.channels.size) { channelIndex ->
        val matrix = image[image.channels[channelIndex]]
        Array(image.height) { y -> FloatArray(image.width) { x -> matrix[y, x].toFloat() } }
    }
    val fits = Fits()
    val hdu = FitsFactory.hduFactory(data)
    for ((key, value) in wcs) {
        if (key == "NAXIS1" || key == "NAXIS2") continue
        val number = value.toDoubleOrNull()
        if (number != null) hdu.header.addValue(key, number, null) else hdu.header.addValue(key, value, null)
    }
    fits.addHDU(hdu)
    BufferedFile(output, "rw").use { fits.write(it) }
}

/** Writes the coverage [mask] (1 covered, 0 uncovered) as a single channel FITS file. */
fun writeCoverageMask(mask: Matrix, wcs: Map<String, String>, output: File) {
    writeFitsWithWcs(MatrixImage(mask.cols, mask.rows, listOf(Channel.Gray), listOf(mask)), wcs, output)
}

/** Reads a coverage mask written by [writeCoverageMask]. */
fun readCoverageMask(file: File): Matrix {
    val image = ch.obermuhlner.kimage.core.image.io.ImageReader.read(file)
    val source = image[image.channels.first()]
    val mask = FloatMatrix(image.height, image.width)
    for (index in 0 until image.width * image.height) if (source[index] > 0.5) mask[index] = 1.0
    return mask
}

/**
 * A text that changes if a placed panel (name, stacked file with size and time, placement) or a setting of the mosaic changes,
 * so that a rerun can tell whether the stitched image is still valid.
 */
fun mosaicFingerprint(panels: List<Triple<String, File, TanWcs>>, mosaic: ch.obermuhlner.kimage.astro.process.MosaicConfig): String = buildString {
    appendLine("mosaic: $mosaic")
    for ((name, file, wcs) in panels) {
        appendLine("panel $name ${file.name} ${file.length()} ${file.lastModified()} $wcs")
    }
}
