package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.color.SyntheticStar
import ch.obermuhlner.kimage.astro.color.syntheticStarField
import ch.obermuhlner.kimage.astro.color.syntheticStars
import ch.obermuhlner.kimage.astro.process.AlignConfig
import ch.obermuhlner.kimage.astro.process.AnnotateConfig
import ch.obermuhlner.kimage.astro.process.AstroProcess
import ch.obermuhlner.kimage.astro.process.AutoStretchConfig
import ch.obermuhlner.kimage.astro.process.BlurConfig
import ch.obermuhlner.kimage.astro.process.CalibrateConfig
import ch.obermuhlner.kimage.astro.process.DebayerConfig
import ch.obermuhlner.kimage.astro.process.DecorationConfig
import ch.obermuhlner.kimage.astro.process.EnhanceConfig
import ch.obermuhlner.kimage.astro.process.EnhanceStepConfig
import ch.obermuhlner.kimage.astro.process.FormatConfig
import ch.obermuhlner.kimage.astro.process.RectangleConfig
import ch.obermuhlner.kimage.astro.process.RotateConfig
import ch.obermuhlner.kimage.astro.process.ScaleConfig
import ch.obermuhlner.kimage.astro.process.transformCoverageMask
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.astro.process.FrameRejectConfig
import ch.obermuhlner.kimage.astro.process.HighDynamicRangeConfig
import ch.obermuhlner.kimage.astro.process.HistogramConfig
import ch.obermuhlner.kimage.astro.process.SigmoidConfig
import ch.obermuhlner.kimage.astro.process.MatchBackground
import ch.obermuhlner.kimage.astro.process.MosaicConfig
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.StackConfig
import ch.obermuhlner.kimage.astro.process.findStackedMetadataFile
import ch.obermuhlner.kimage.astro.process.readStackedMetadata
import ch.obermuhlner.kimage.astro.process.writeStackedMetadata
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.mask.COVERAGE_EDGE_ERODE_PIXELS
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/**
 * A mosaic with a gap between the panels and a rotated panel: the stitcher saves the coverage mask,
 * the enhance stage fills the uncovered area and sets it back to exactly black.
 */
class MosaicCoverageMaskIntegrationTest {

    @TempDir
    lateinit var tempDir: File

    private val workDir: File get() = tempDir.resolve("target")
    private val stackedDirectory: File get() = workDir.resolve("astro-process/stacked")
    private val scale = 0.01
    private val stars = syntheticStars(60, 460, 0.8, 0.7, maxPeak = 0.4)

    /** Sigma of the sky noise of the lights: a stretch needs a sky that is not perfectly flat. */
    private var lightNoise = 0.0

    private class PanelSpec(val name: String, val x: Double, val y: Double, val angle: Double = 0.0)

    /** p1 and p3 leave a gap, p3 is shifted down and p2 is rotated: the canvas has empty corners and a hole. */
    private val panels = listOf(PanelSpec("p1", 0.0, 0.0), PanelSpec("p2", 430.0, 20.0, 25.0), PanelSpec("p3", 230.0, 90.0))

    private fun wcsOf(spec: PanelSpec): TanWcs {
        val a = Math.toRadians(spec.angle)
        return TanWcs(150.0, 30.0, 229.5 - spec.x, 79.5 - spec.y, -scale * cos(a), scale * sin(a), -scale * sin(a), -scale * cos(a))
    }

    private fun writeLight(spec: PanelSpec, index: Int) {
        val shifted = stars.map { SyntheticStar(it.x - spec.x, it.y - spec.y, it.peak, it.redToGreen, it.blueToGreen) }
        val image: Image = syntheticStarField(shifted, 200, 160, sky = listOf(0.1, 0.1, 0.1), saturatedStar = false, noise = lightNoise)
        val file = workDir.resolve("${spec.name}/light_000$index.tif")
        file.parentFile.mkdirs()
        ImageWriter.write(image, file)
    }

    private fun writeLights() {
        for (spec in panels) for (index in 1..3) writeLight(spec, index)
    }

    private fun config(steps: List<EnhanceStepConfig> = emptyList(), annotate: AnnotateConfig = AnnotateConfig()) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(searchParentDirectories = false),
        align = AlignConfig(reject = FrameRejectConfig(enabled = false)),
        stack = StackConfig(algorithm = StackAlgorithm.Median),
        enhance = EnhanceConfig(steps = steps.toMutableList(), histogram = HistogramConfig(enabled = false)),
        output = OutputFormatConfig(outputName = "mosaic_out", outputImageExtensions = mutableListOf("tif")),
        annotate = annotate,
        mosaic = MosaicConfig(enabled = true, matchBackground = MatchBackground.None),
    )

    private val fakeResolver = object : PanelWcsResolver {
        override fun resolve(panel: Panel, stackedFile: File, image: Image): PanelPlacement? =
            panels.firstOrNull { it.name == panel.name }?.let { PanelPlacement(wcsOf(it), PlacementSource.PlateSolver, PlacementConfidence.Normal) }
    }

    private fun process(config: ProcessConfig = config()): AstroProcess {
        Thread.sleep(1100) // a rewritten file gets a different modification time, every run gets its own log file
        return AstroProcess(config).also {
            it.workingDirectory = workDir
            it.panelWcsResolver = fakeResolver
        }
    }

    private fun run(config: ProcessConfig = config()) = process(config).processAstro()
    private fun runFromStacked(config: ProcessConfig = config()) = process(config).processAstroFromStacked()

    private fun maskFiles() = stackedDirectory.listFiles().orEmpty().filter { it.name.startsWith("mosaic_coverage_") }
    private fun stitchedFile() = stackedDirectory.listFiles().orEmpty().single { it.name.startsWith("mosaic_stacked_") && it.extension == "fits" }
    private fun outputFile() = workDir.walkTopDown().single { it.isFile && it.name == "mosaic_out.tif" }
    private fun lastLog(): String = workDir.resolve("astro-process/logs").listFiles().orEmpty().maxByOrNull { it.lastModified() }!!.readText()

    private fun covered(mask: Image, x: Int, y: Int) = mask.channels.first().let { mask[it][y, x] > 0.5 }
    private fun isBlack(image: Image, x: Int, y: Int) = image.channels.all { image[it][y, x] == 0.0 }

    /** True if an uncovered pixel of [mask] is within [distance] pixels (Chebyshev) of the pixel. */
    private fun nearUncovered(mask: Image, x: Int, y: Int, distance: Int) = (-distance..distance).any { dy -> (-distance..distance).any { dx ->
        x + dx in 0 until mask.width && y + dy in 0 until mask.height && !covered(mask, x + dx, y + dy)
    } }

    @Test
    fun `the mask file is written and the uncovered area of the output is exactly black`() {
        writeLights()
        run(config(listOf(EnhanceStepConfig(blur = BlurConfig(0.3)))))

        val masks = maskFiles()
        assertEquals(1, masks.size, masks.toString())
        assertTrue(masks.single().extension == "fits")
        assertFalse(masks.single().name.startsWith("mosaic_stacked_"))
        assertEquals(masks.single().name, readStackedMetadata(findStackedMetadataFile(stackedDirectory, null)).coverageFile)

        val mask = ImageReader.read(masks.single())
        val output = ImageReader.read(outputFile())
        assertEquals(output.width, mask.width)
        assertEquals(output.height, mask.height)
        var uncovered = 0
        var coveredCount = 0
        for (y in 0 until output.height) for (x in 0 until output.width) {
            if (covered(mask, x, y)) {
                coveredCount++
            } else {
                uncovered++
                assertTrue(isBlack(output, x, y), "pixel ($x, $y) is not covered but not black")
            }
        }
        assertTrue(uncovered > 5000, "uncovered $uncovered")
        assertTrue(coveredCount > 30000, "covered $coveredCount")
        // there is a hole inside the canvas, not only empty corners
        assertTrue((0 until output.height).any { y -> (1 until output.width - 1).any { x -> !covered(mask, x, y) && covered(mask, x - 1, y) && (x until output.width).any { covered(mask, it, y) } } })
    }

    @Test
    fun `the high dynamic range of the mosaic is black in the uncovered area and measured on covered pixels`() {
        lightNoise = 0.005
        writeLights()
        run(config(listOf(
            EnhanceStepConfig(autoStretch = AutoStretchConfig(targetBackground = 0.05), addToHighDynamicRange = true),
            EnhanceStepConfig(sigmoid = SigmoidConfig(midpoint = 0.3), addToHighDynamicRange = true),
            EnhanceStepConfig(sigmoid = SigmoidConfig(midpoint = 0.3), addToHighDynamicRange = true),
            EnhanceStepConfig(highDynamicRange = HighDynamicRangeConfig(skyTarget = 0.15)),
        )))

        val mask = ImageReader.read(maskFiles().single())
        val output = ImageReader.read(outputFile())
        val sky = mutableListOf<Double>()
        for (y in 0 until output.height) for (x in 0 until output.width) {
            if (covered(mask, x, y)) sky += output[output.channels.first()][y, x]
            else assertTrue(isBlack(output, x, y), "pixel ($x, $y) is not covered but not black")
        }
        // the sky of the result lands on the target because only covered pixels are measured
        assertEquals(0.15, sky.sorted()[sky.size / 2], 0.03)
    }

    @Test
    fun `auto stretch of the mosaic measures only covered pixels`() {
        lightNoise = 0.005
        writeLights()
        run(config(listOf(EnhanceStepConfig(autoStretch = AutoStretchConfig(targetBackground = 0.2)))))

        val mask = ImageReader.read(maskFiles().single())
        val output = ImageReader.read(outputFile())
        val values = mutableListOf<Double>()
        for (channel in output.channels) for (y in 0 until output.height) for (x in 0 until output.width) {
            if (covered(mask, x, y) && !nearUncovered(mask, x, y, COVERAGE_EDGE_ERODE_PIXELS)) values += output[channel][y, x]
        }
        values.sort()
        assertEquals(0.2, values[values.size / 2], 0.002)
    }

    @Test
    fun `the fill keeps the blur at the edge of the covered area from darkening`() {
        writeLights()
        run(config(List(4) { EnhanceStepConfig(blur = BlurConfig(1.0)) }))

        val mask = ImageReader.read(maskFiles().single())
        val output = ImageReader.read(outputFile())
        val channel = output.channels.first()
        val edge = mutableListOf<Double>()
        for (y in 0 until output.height) for (x in 0 until output.width) {
            // the first pixels next to the black band: four 3x3 blurs reach into the uncovered area
            val band = COVERAGE_EDGE_ERODE_PIXELS
            if (covered(mask, x, y) && !nearUncovered(mask, x, y, band) && nearUncovered(mask, x, y, band + 1)) edge += output[channel][y, x]
        }
        assertTrue(edge.size > 100, "edge pixels ${edge.size}")
        val median = edge.sorted()[edge.size / 2]
        assertTrue(median > 0.098, "median at the edge $median: blurred with black")
    }

    /** Chebyshev distance of every pixel to the nearest black pixel of [image] (0 for black pixels). */
    private fun distanceToBlack(image: Image): Array<IntArray> {
        val far = Int.MAX_VALUE / 2
        val d = Array(image.height) { y -> IntArray(image.width) { x -> if (isBlack(image, x, y)) 0 else far } }
        for (y in 0 until image.height) for (x in 0 until image.width) {
            if (y > 0) d[y][x] = minOf(d[y][x], d[y - 1][x] + 1)
            if (x > 0) d[y][x] = minOf(d[y][x], d[y][x - 1] + 1)
            if (y > 0 && x > 0) d[y][x] = minOf(d[y][x], d[y - 1][x - 1] + 1)
            if (y > 0 && x < image.width - 1) d[y][x] = minOf(d[y][x], d[y - 1][x + 1] + 1)
        }
        for (y in image.height - 1 downTo 0) for (x in image.width - 1 downTo 0) {
            if (y < image.height - 1) d[y][x] = minOf(d[y][x], d[y + 1][x] + 1)
            if (x < image.width - 1) d[y][x] = minOf(d[y][x], d[y][x + 1] + 1)
            if (y < image.height - 1 && x < image.width - 1) d[y][x] = minOf(d[y][x], d[y + 1][x + 1] + 1)
            if (y < image.height - 1 && x > 0) d[y][x] = minOf(d[y][x], d[y + 1][x - 1] + 1)
        }
        return d
    }

    @Test
    fun `the seam between the black area and the data has no bright or dark rim`() {
        writeLights()
        run(config(listOf(EnhanceStepConfig(blur = BlurConfig(1.0)))))

        val output = ImageReader.read(outputFile())
        val mask = ImageReader.read(maskFiles().single())
        val channel = output.channels.first()
        val distance = distanceToBlack(output)
        val near = mutableListOf<Double>()
        val far = mutableListOf<Double>()
        for (y in 0 until output.height) for (x in 0 until output.width) {
            // the flat sky only: the stars of the synthetic field would dominate the means
            if (output[channel][y, x] > 0.15) continue
            when (distance[y][x]) {
                1, 2 -> near += output[channel][y, x]
                in 5..10 -> far += output[channel][y, x]
            }
        }
        assertTrue(near.size > 100, "near ${near.size}")
        assertTrue(far.size > 100, "far ${far.size}")
        assertEquals(far.average(), near.average(), 0.02)
        // the black band has the width of the named constant: no covered pixel of the eroded mask is black
        val band = COVERAGE_EDGE_ERODE_PIXELS
        var bandPixels = 0
        for (y in 0 until output.height) for (x in 0 until output.width) {
            if (!covered(mask, x, y)) continue
            val nearUncovered = (-band..band).any { dy -> (-band..band).any { dx ->
                x + dx in 0 until output.width && y + dy in 0 until output.height && !covered(mask, x + dx, y + dy)
            } }
            assertEquals(nearUncovered, isBlack(output, x, y), "($x, $y)")
            if (nearUncovered) bandPixels++
        }
        assertTrue(bandPixels > 100, "band $bandPixels")
    }

    @Test
    fun `with an empty enhance chain the covered pixels equal the stitched image`() {
        writeLights()
        run()

        val stitched = ImageReader.read(stitchedFile())
        val output = ImageReader.read(outputFile())
        val mask = ImageReader.read(maskFiles().single())
        for (channel in output.channels) for (y in 0 until output.height) for (x in 0 until output.width) {
            if (covered(mask, x, y) && !nearUncovered(mask, x, y, COVERAGE_EDGE_ERODE_PIXELS)) assertEquals(stitched[channel][y, x], output[channel][y, x], 1e-3, "($x, $y)")
        }
    }

    @Test
    fun `from stacked and an unchanged rerun give the output of the fresh run and load the mask`() {
        writeLights()
        val steps = listOf(EnhanceStepConfig(blur = BlurConfig(0.3)))
        run(config(steps))
        val fresh = ImageReader.read(outputFile())
        val maskTime = maskFiles().single().lastModified()

        runFromStacked(config(steps))
        assertTrue("coverage mask was loaded" in lastLog(), lastLog())
        assertEquals(fresh.width, ImageReader.read(outputFile()).width)
        assertSameImage(fresh, ImageReader.read(outputFile()))

        run(config(steps))
        val log = lastLog()
        assertTrue("is reused" in log, log)
        assertTrue("coverage mask was loaded" in log, log)
        assertFalse("Stitching panels" in log, log)
        assertEquals(maskTime, maskFiles().single().lastModified())
        assertSameImage(fresh, ImageReader.read(outputFile()))
    }

    @Test
    fun `stitching again replaces the mask file`() {
        writeLights()
        run()
        val before = maskFiles().single()
        val time = before.lastModified()

        writeLight(panels[0], 4)
        run()

        val after = maskFiles()
        assertEquals(1, after.size, after.toString())
        assertNotEquals(time, after.single().lastModified())
    }

    @Test
    fun `stacked metadata without a mask file is read and enhanced without a mask`() {
        writeLights()
        run()
        val metadataFile = findStackedMetadataFile(stackedDirectory, null)
        val metadata = readStackedMetadata(metadataFile)
        assertNotNull(metadata.coverageFile)
        writeStackedMetadata(metadataFile, metadata.copy(coverageFile = null))
        // the field of an old file is simply absent
        metadataFile.writeText(metadataFile.readLines().filterNot { it.contains("coverageFile") }.joinToString("\n").replace(Regex(",\\s*\\}"), "\n}"))
        assertNull(readStackedMetadata(metadataFile).coverageFile)

        runFromStacked()
        assertFalse("coverage mask was loaded" in lastLog(), lastLog())
        assertTrue(outputFile().isFile)
    }

    @Test
    fun `annotate on a mosaic writes the annotated image`() {
        writeLights()
        run(config(annotate = AnnotateConfig(enabled = true, decorate = DecorationConfig(enabled = true, title = "Mosaic"))))

        val annotated = workDir.resolve("astro-process/annotated").walkTopDown().filter { it.isFile && it.extension == "tif" }.toList()
        assertTrue(annotated.isNotEmpty(), "no annotated image")
        assertTrue(ImageReader.read(annotated.first()).width > 0)
    }

    // --- derived mask for old stitched images ---

    private fun removeCoverageField(metadataFile: File) {
        val metadata = readStackedMetadata(metadataFile)
        writeStackedMetadata(metadataFile, metadata.copy(coverageFile = null))
        metadataFile.writeText(metadataFile.readLines().filterNot { it.contains("coverageFile") }.joinToString("\n").replace(Regex(",\\s*\\}"), "\n}"))
        assertNull(readStackedMetadata(metadataFile).coverageFile)
    }

    private fun count(text: String, part: String) = text.windowed(part.length).count { it == part }

    @Test
    fun `a stitched image without mask file and metadata field is black outside the footprint and the mask is derived`() {
        writeLights()
        run()
        val mask = ImageReader.read(maskFiles().single())
        maskFiles().single().delete()
        removeCoverageField(findStackedMetadataFile(stackedDirectory, null))

        runFromStacked(config(listOf(EnhanceStepConfig(blur = BlurConfig(0.3)))))

        val log = lastLog()
        assertEquals(1, count(log, "The coverage mask was derived from black pixels"), log)
        assertFalse("The coverage mask was loaded from" in log, log)
        val output = ImageReader.read(outputFile())
        var uncovered = 0
        for (y in 0 until output.height) for (x in 0 until output.width) {
            if (!covered(mask, x, y)) {
                uncovered++
                assertTrue(isBlack(output, x, y), "pixel ($x, $y) is not covered but not black")
            }
        }
        assertTrue(uncovered > 5000, "uncovered $uncovered")
    }

    /** A 3x3 block of covered sky pixels with a flat neighbourhood: (x, y) is the center. */
    private fun flatSkySpot(stitched: Image, mask: Image): Pair<Int, Int> {
        val channel = stitched.channels.first()
        for (y in 8 until stitched.height - 8) for (x in 8 until stitched.width - 8) {
            var ok = true
            loop@ for (dy in -4..4) for (dx in -4..4) {
                if (!covered(mask, x + dx, y + dy) || Math.abs(stitched[channel][y + dy, x + dx] - 0.1) > 0.02) { ok = false; break@loop }
            }
            if (ok) return Pair(x, y)
        }
        throw AssertionError("no flat sky spot")
    }

    @Test
    fun `with a mask file black pixels inside the footprint are sky and not holes`() {
        writeLights()
        run()
        val stitchedPath = stitchedFile()
        val stitched = ImageReader.read(stitchedPath)
        val mask = ImageReader.read(maskFiles().single())
        val (cx, cy) = flatSkySpot(stitched, mask)
        val modified = ch.obermuhlner.kimage.core.image.MatrixImage(stitched.width, stitched.height, stitched.channels) { channel, rows, cols ->
            val m = FloatMatrix(rows, cols)
            for (y in 0 until rows) for (x in 0 until cols) {
                m[y, x] = if (Math.abs(x - cx) <= 1 && Math.abs(y - cy) <= 1) 0.0 else stitched[channel][y, x]
            }
            m
        }
        ImageWriter.write(modified, stitchedPath)
        val steps = listOf(EnhanceStepConfig(blur = BlurConfig(1.0)))

        runFromStacked(config(steps))
        assertTrue("The coverage mask was loaded from" in lastLog(), lastLog())
        assertFalse("derived from black pixels" in lastLog(), lastLog())
        val withFile = ImageReader.read(outputFile())
        val channel = withFile.channels.first()
        assertEquals(0.0, withFile[channel][cy, cx], 0.0)

        maskFiles().single().delete()
        // the enhance steps of the first run are cached
        workDir.resolve("astro-process/enhanced").deleteRecursively()
        runFromStacked(config(steps))
        assertTrue("derived from black pixels" in lastLog(), lastLog())
        val derived = ImageReader.read(outputFile())
        // the block is sky for the mask file: blurred with the black pixels, so the neighbour is darker than next to a filled hole
        assertTrue(withFile[channel][cy, cx + 2] > 0.0, "the block is sky for the mask file: ${withFile[channel][cy, cx + 2]}")
        assertEquals(0.0, derived[channel][cy, cx + 2], 0.0, "the block is a hole for the derived mask, its edge band is black")
    }

    @Test
    fun `a metadata file naming a missing mask file falls back to the derived mask with a warning`() {
        writeLights()
        run()
        maskFiles().single().delete()
        assertNotNull(readStackedMetadata(findStackedMetadataFile(stackedDirectory, null)).coverageFile)

        runFromStacked()

        val log = lastLog()
        assertTrue("does not exist" in log, log)
        assertEquals(1, count(log, "The coverage mask was derived from black pixels"), log)
        assertTrue(outputFile().isFile)
    }

    // --- geometry steps keep the mask aligned ---

    /** The mask of the stitched image in the geometry of the stitched image. */
    private fun stitchedCoverage(): (Int, Int) -> Boolean {
        val mask = ImageReader.read(maskFiles().single())
        return { x, y -> x in 0 until mask.width && y in 0 until mask.height && covered(mask, x, y) }
    }

    /**
     * Checks that the black area of [output] matches the data area of [expected] (a function of the output pixel):
     * a black pixel needs an uncovered expected pixel within 1 pixel, a data pixel a covered one.
     */
    /** Exact geometry: uncovered pixels are black, covered pixels are black only inside the edge band. */
    private fun assertBlackBand(output: Image, expected: (Int, Int) -> Boolean) {
        val band = COVERAGE_EDGE_ERODE_PIXELS
        for (y in 0 until output.height) for (x in 0 until output.width) {
            val nearEdge = (-band..band).any { dy -> (-band..band).any { dx ->
                x + dx in 0 until output.width && y + dy in 0 until output.height && !expected(x + dx, y + dy)
            } }
            assertEquals(nearEdge, isBlack(output, x, y), "($x, $y)")
        }
    }

    private fun assertBlackAreaMatches(output: Image, expected: (Int, Int) -> Boolean) {
        var black = 0
        var data = 0
        for (y in 0 until output.height) for (x in 0 until output.width) {
            val near = (-1..1).flatMap { dy -> (-1..1).map { dx -> expected(x + dx, y + dy) } }
            if (isBlack(output, x, y)) {
                black++
                assertTrue((-COVERAGE_EDGE_ERODE_PIXELS - 1..COVERAGE_EDGE_ERODE_PIXELS + 1).any { dy -> (-COVERAGE_EDGE_ERODE_PIXELS - 1..COVERAGE_EDGE_ERODE_PIXELS + 1).any { dx -> !expected(x + dx, y + dy) } }, "black pixel ($x, $y) is inside the data")
            } else {
                data++
                assertTrue(near.any { it }, "data pixel ($x, $y) is outside the data")
            }
        }
        assertTrue(black > 1000, "black $black")
        assertTrue(data > 10000, "data $data")
    }

    private fun geometryRun(step: EnhanceStepConfig): Image {
        writeLights()
        run(config(listOf(step)))
        return ImageReader.read(outputFile())
    }

    @Test
    fun `crop cuts the black area like the data`() {
        val crop = RectangleConfig(enabled = true, x = 50, y = 30, width = 300, height = 150)
        val output = geometryRun(EnhanceStepConfig(crop = crop))
        val coverage = stitchedCoverage()
        assertEquals(300, output.width)
        assertEquals(150, output.height)
        assertBlackBand(output) { x, y -> coverage(x + 50, y + 30) }
    }

    private fun assertRotate90(angle: Double, source: (Int, Int, Int, Int) -> Pair<Int, Int>) {
        val output = geometryRun(EnhanceStepConfig(rotate = RotateConfig(angle)))
        val coverage = stitchedCoverage()
        val stitched = ImageReader.read(stitchedFile())
        assertBlackBand(output) { x, y -> source(x, y, stitched.width, stitched.height).let { (sx, sy) -> coverage(sx, sy) } }
    }

    @Test
    fun `rotate 90 turns the black area like the data`() = assertRotate90(90.0) { x, y, _, h -> Pair(y, h - 1 - x) }

    @Test
    fun `rotate 180 turns the black area like the data`() = assertRotate90(180.0) { x, y, w, h -> Pair(w - 1 - x, h - 1 - y) }

    @Test
    fun `rotate 270 turns the black area like the data`() = assertRotate90(270.0) { x, y, w, _ -> Pair(w - 1 - y, x) }

    @Test
    fun `rotate by a free angle turns the black area like the data`() {
        val angle = 20.0
        val output = geometryRun(EnhanceStepConfig(rotate = RotateConfig(angle)))
        val coverage = stitchedCoverage()
        val stitched = ImageReader.read(stitchedFile())
        val a = Math.toRadians(angle)
        val cosA = cos(a)
        val sinA = sin(a)
        assertEquals(stitched.width, output.width)
        assertBlackAreaMatches(output) { x, y ->
            val u = x - output.width / 2.0
            val v = y - output.height / 2.0
            coverage(Math.floor(cosA * u + sinA * v + stitched.width / 2.0).toInt(), Math.floor(-sinA * u + cosA * v + stitched.height / 2.0).toInt())
        }
    }

    private fun assertScale(factor: Double) {
        val output = geometryRun(EnhanceStepConfig(scale = ScaleConfig(factor)))
        val coverage = stitchedCoverage()
        assertBlackAreaMatches(output) { x, y -> coverage(Math.floor(x / factor).toInt(), Math.floor(y / factor).toInt()) }
    }

    @Test
    fun `scale up scales the black area like the data`() = assertScale(2.0)

    @Test
    fun `scale down scales the black area like the data`() = assertScale(0.5)

    @Test
    fun `the mask has the size of the image after a geometry step and never stays stale`() {
        val mask = FloatMatrix(40, 60) { _, col -> if (col < 30) 1f else 0f }
        val crop = EnhanceStepConfig(crop = RectangleConfig(true, 10, 5, 20, 10))
        val rotate = EnhanceStepConfig(rotate = RotateConfig(90.0))
        val free = EnhanceStepConfig(rotate = RotateConfig(33.0))
        val scale = EnhanceStepConfig(scale = ScaleConfig(1.5))
        val blur = EnhanceStepConfig(blur = BlurConfig(1.0))
        for ((step, size) in listOf(crop to (20 to 10), rotate to (40 to 60), free to (60 to 40), scale to (90 to 60), blur to (60 to 40))) {
            val result = transformCoverageMask(mask, step, size.first, size.second)!!
            assertEquals(size.first, result.cols, step.type.name)
            assertEquals(size.second, result.rows, step.type.name)
            assertTrue((0 until result.rows * result.cols).all { result[it] == 0.0 || result[it] == 1.0 }, "binary after ${step.type}")
        }
        // a step that changes the size in an unknown way must not leave a stale mask
        assertNull(transformCoverageMask(mask, blur, 30, 40))
        assertNull(transformCoverageMask(mask, crop, 21, 10))
    }

    private fun assertSameImage(expected: Image, actual: Image) {
        assertEquals(expected.width, actual.width)
        assertEquals(expected.height, actual.height)
        for (channel in expected.channels) for (y in 0 until expected.height) for (x in 0 until expected.width) {
            assertEquals(expected[channel][y, x], actual[channel][y, x], 1e-9, "($x, $y)")
        }
    }
}
