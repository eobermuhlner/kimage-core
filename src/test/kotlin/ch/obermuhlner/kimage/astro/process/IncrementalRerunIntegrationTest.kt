package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.astro.quality.FrameWeighting
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import kotlin.math.abs

/** Later runs only repeat the work that is affected by a change, also after an interrupted run. */
class IncrementalRerunIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private val stages = listOf("calibrated", "normalized", "aligned")

    private fun config(referenceFile: String? = "light1", configure: ProcessConfig.() -> Unit = {}) = ProcessConfig(
        target = TargetConfig(ra = 83.82, dec = -5.39),
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(enabled = false, searchParentDirectories = false, autoStretchPreview = AutoStretchPreviewConfig(enabled = true)),
        normalizeBackground = NormalizeBackgroundConfig(enabled = true),
        align = AlignConfig(
            referenceFile = referenceFile,
            reject = FrameRejectConfig(enabled = false),
            autoStretchPreview = AutoStretchPreviewConfig(enabled = true),
        ),
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = true)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = false),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
    ).apply(configure)

    private fun run(config: ProcessConfig = config(), directory: File = testDir, configureProcess: (AstroProcess) -> Unit = {}) {
        Thread.sleep(50) // a rewritten file gets a different modification time
        val process = AstroProcess(config)
        process.workingDirectory = directory
        configureProcess(process)
        process.processAstro()
    }

    /** The run stops after the frames were calibrated and normalized, but before they are aligned. */
    private fun runInterruptedBeforeAlign(directory: File, configure: ProcessConfig.() -> Unit = {}) {
        val failingSolver = object : PlateSolver {
            override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? =
                throw IllegalStateException("interrupted before align")
        }
        val exception = assertThrows<IllegalStateException> {
            run(config { configure(); platesolve = PlatesolveConfig(enabled = true) }, directory) { it.plateSolverFactory = { failingSolver } }
        }
        assertEquals("interrupted before align", exception.message)
    }

    /** The run stops after the frames were aligned, but before they are stacked. */
    private fun runInterruptedBeforeStack(directory: File, referenceFile: String? = "light1", configure: ProcessConfig.() -> Unit = {}) {
        val exception = assertThrows<IllegalArgumentException> {
            run(config(referenceFile) { configure(); stack.maxDiskSpaceBytes = "interrupted" }, directory)
        }
        assertTrue(exception.message!!.contains("interrupted"), exception.message)
    }

    /** The run stops after the frames were stacked, but before the stack is enhanced. */
    private fun runInterruptedBeforeEnhance(directory: File, configure: ProcessConfig.() -> Unit = {}) {
        val broken = directory.resolve("astro-process/broken/stacked/broken.tif")
        broken.parentFile.mkdirs()
        broken.writeText("no image")
        assertThrows<Exception> {
            run(config { configure(); sources = mutableListOf(SourceConfig(name = "broken")) }, directory)
        }
        broken.delete()
    }

    /** Frames light1..light4 in the test directory, more frames in the directory `spare`. */
    private fun createFrames() {
        initTestRun()
        createRandomAstroImages(testDir, "light", 6)
        testDir.resolve("spare").mkdirs()
        for (name in listOf("light5.png", "light6.png")) {
            check(testDir.resolve(name).renameTo(testDir.resolve("spare/$name")))
        }
    }

    private fun addFrame(directory: File = testDir) {
        testDir.resolve("spare/light5.png").copyTo(directory.resolve("light5.png"))
    }

    /** Two directories with the same frames: one for the interrupted and one for the uninterrupted sequence of runs. */
    private fun createTwoDirectories(): Pair<File, File> {
        createFrames()
        return listOf("interrupted", "uninterrupted").map { name ->
            val directory = testDir.resolve(name)
            directory.mkdirs()
            for (index in 1..4) testDir.resolve("light$index.png").copyTo(directory.resolve("light$index.png"))
            directory
        }.let { (a, b) -> a to b }
    }

    /** Replaces the content of light2 and deletes its calibrated file, so that it is calibrated again. */
    private fun replaceSecondFrame(directory: File) {
        testDir.resolve("spare/light6.png").copyTo(directory.resolve("light2.png"), overwrite = true)
        assertTrue(directory.resolve("astro-process/calibrated/light2.tif").delete())
    }

    private fun times(stage: String, directory: File = testDir): Map<String, Long> =
        directory.resolve("astro-process/$stage").listFiles { f -> f.extension in setOf("tif", "jpg", "transform") }!!
            .associate { it.name to it.lastModified() }.toSortedMap()

    private fun assertRewritten(before: Map<String, Long>, after: Map<String, Long>, names: Set<String>) {
        assertTrue(before.keys.containsAll(names), "missing before: $names in $before")
        assertTrue(after.keys.containsAll(names), "missing after: $names in $after")
        assertEquals(names, before.keys.filter { before[it] != after[it] }.toSet())
    }

    private fun stackedFiles(directory: File = testDir) =
        directory.resolve("astro-process/stacked").listFiles { f -> f.extension == "tif" && f.name.contains("_stacked_") }!!.toList()

    private fun stackedMetadata(count: Int): StackedMetadata =
        readStackedMetadata(testDir.resolve("astro-process/stacked/light1_stacked_$count.json"))

    private fun assertSameImage(expectedFile: File, actualFile: File, tolerance: Double = 0.0) =
        assertEquals(0.0, maxDifference(expectedFile, actualFile), tolerance)

    /**
     * An image that is read again from its 16 bit file is rounded, unlike the image in memory of the run that created it.
     * This applies to a master frame or stack that an interrupted run left behind.
     */
    private val roundingTolerance = 1e-4

    private fun maxDifference(expectedFile: File, actualFile: File): Double {
        val expected = ImageReader.read(expectedFile)
        val actual = ImageReader.read(actualFile)
        assertEquals(expected.width to expected.height, actual.width to actual.height)
        var result = 0.0
        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            for (y in 0 until expected.height) {
                for (x in 0 until expected.width) {
                    result = maxOf(result, abs(expected[x, y, channel] - actual[x, y, channel]))
                }
            }
        }
        return result
    }

    private fun signatureFile(directory: File = testDir) = directory.resolve("astro-process/stacked/stack-settings.txt")

    private val stackResults = setOf(
        "light1_stacked_4.tif", "light1_stacked_4_preview.jpg", "light1_stacked-max_4.tif", "light1_stacked-max_4_preview.jpg",
    )

    @Test
    fun `adding a frame only processes the new frame`() {
        createFrames()
        run()
        val before = stages.associateWith { times(it) }
        assertEquals(4, stackedMetadata(4).stackedCount)

        addFrame()
        run()

        for (stage in stages) {
            assertRewritten(before.getValue(stage), times(stage), emptySet())
            assertTrue(times(stage).containsKey("light5.tif"), "$stage of the new frame")
        }
        assertEquals(5, stackedMetadata(5).stackedCount)
        assertEquals(listOf("light1", "light2", "light3", "light4", "light5"), stackedMetadata(5).frames)
    }

    @Test
    fun `deleting a calibrated file only processes this frame and stacks again`() {
        createFrames()
        run()
        val before = (stages + "stacked").associateWith { times(it) }

        assertTrue(testDir.resolve("astro-process/calibrated/light2.tif").delete())
        run()

        assertRewritten(before.getValue("calibrated"), times("calibrated"), setOf("light2.tif", "light2_preview.jpg"))
        assertRewritten(before.getValue("normalized"), times("normalized"), setOf("light2.tif"))
        assertRewritten(before.getValue("aligned"), times("aligned"), setOf("light2.tif", "light2.transform", "light2_preview.jpg"))
        assertRewritten(before.getValue("stacked"), times("stacked"), stackResults)
    }

    @Test
    fun `a second run without changes rewrites nothing`() {
        createFrames()
        run()
        val before = (stages + "stacked").associateWith { times(it) }

        run()

        for ((stage, expected) in before) assertEquals(expected, times(stage), stage)
    }

    @Test
    fun `a run that stopped before align continues with the changed frame`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        for (directory in listOf(interrupted, uninterrupted)) {
            run(directory = directory)
            replaceSecondFrame(directory)
        }
        val old = stackedFiles(interrupted).single().copyTo(testDir.resolve("old.tif"))
        val alignedBefore = times("aligned", interrupted)

        runInterruptedBeforeAlign(interrupted)
        run(directory = interrupted)
        run(directory = uninterrupted)

        assertSameImage(stackedFiles(uninterrupted).single(), stackedFiles(interrupted).single())
        assertNotEquals(0.0, maxDifference(old, stackedFiles(interrupted).single()))
        assertRewritten(alignedBefore, times("aligned", interrupted), setOf("light2.tif", "light2.transform", "light2_preview.jpg"))
    }

    @Test
    fun `a run that stopped before align continues without background normalization`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        val configure: ProcessConfig.() -> Unit = { normalizeBackground.enabled = false }
        for (directory in listOf(interrupted, uninterrupted)) {
            run(config(configure = configure), directory)
            replaceSecondFrame(directory)
        }

        runInterruptedBeforeAlign(interrupted, configure)
        run(config(configure = configure), interrupted)
        run(config(configure = configure), uninterrupted)

        assertSameImage(stackedFiles(uninterrupted).single(), stackedFiles(interrupted).single())
    }

    @Test
    fun `a calibrated file that is newer than the normalized file is normalized again`() {
        createFrames()
        run()
        val normalizedBefore = times("normalized")
        val calibrated = testDir.resolve("astro-process/calibrated/light3.tif")
        assertTrue(calibrated.setLastModified(System.currentTimeMillis()))

        run()

        assertRewritten(normalizedBefore, times("normalized"), setOf("light3.tif"))
    }

    @Test
    fun `a run that stopped before stacking stacks the changed frame`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        for (directory in listOf(interrupted, uninterrupted)) {
            run(directory = directory)
            replaceSecondFrame(directory)
        }
        val old = stackedFiles(interrupted).single().copyTo(testDir.resolve("old.tif"))

        runInterruptedBeforeStack(interrupted)
        val alignedBefore = times("aligned", interrupted)
        run(directory = interrupted)
        run(directory = uninterrupted)

        assertSameImage(stackedFiles(uninterrupted).single(), stackedFiles(interrupted).single())
        assertNotEquals(0.0, maxDifference(old, stackedFiles(interrupted).single()))
        assertEquals(alignedBefore, times("aligned", interrupted))
    }

    @Test
    fun `a run that stopped before enhancing enhances the new stack`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        val configure: ProcessConfig.() -> Unit = {
            enhance.steps = mutableListOf(EnhanceStepConfig(sigmoid = SigmoidConfig(midpoint = 0.2, strength = 4.0)))
        }
        for (directory in listOf(interrupted, uninterrupted)) {
            run(config(configure = configure), directory)
            replaceSecondFrame(directory)
        }

        val old = interrupted.resolve("astro-process/output/test_output.tif").copyTo(testDir.resolve("old.tif"))

        runInterruptedBeforeEnhance(interrupted, configure)
        run(config(configure = configure), interrupted)
        run(config(configure = configure), uninterrupted)

        val output = "astro-process/output/test_output.tif"
        assertSameImage(uninterrupted.resolve(output), interrupted.resolve(output), roundingTolerance)
        assertTrue(maxDifference(old, interrupted.resolve(output)) > 100 * roundingTolerance)

        val enhanced = times("enhanced", interrupted)
        run(config(configure = configure), interrupted)
        assertEquals(enhanced, times("enhanced", interrupted), "the finished steps are reused")
    }

    @Test
    fun `an interrupted run without stack enhances the changed frame`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        val configure: ProcessConfig.() -> Unit = {
            stack.perFrame = true
            enhance.steps = mutableListOf(EnhanceStepConfig(sigmoid = SigmoidConfig(midpoint = 0.2, strength = 4.0)))
            output.outputName = "frame_{frameIndex}"
        }
        for (directory in listOf(interrupted, uninterrupted)) {
            run(config(configure = configure), directory)
            replaceSecondFrame(directory)
        }

        // the output directory cannot be created: the run stops at the first frame, after all frames were aligned
        assertThrows<Exception> { run(config { configure(); output.outputDirectory = "light1.png/output" }, interrupted) }
        run(config(configure = configure), interrupted)
        run(config(configure = configure), uninterrupted)

        for (index in 1..4) {
            val output = "astro-process/output/frame_$index.tif"
            assertSameImage(uninterrupted.resolve(output), interrupted.resolve(output))
        }
    }

    @Test
    fun `frames aligned to another reference by an interrupted run are not mixed`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        for (directory in listOf(interrupted, uninterrupted)) run(directory = directory)

        // the failing frame stops the run after some frames were aligned to light3
        val last = interrupted.resolve("astro-process/normalized/light4.tif")
        val content = last.readBytes()
        val modified = last.lastModified()
        last.writeText("no image")
        assertThrows<Exception> { run(config("light3") { performance.threads = 1 }, interrupted) }
        last.writeBytes(content)
        assertTrue(last.setLastModified(modified))

        run(directory = interrupted)
        for (index in 1..4) {
            assertSameImage(uninterrupted.resolve("astro-process/aligned/light$index.tif"), interrupted.resolve("astro-process/aligned/light$index.tif"))
        }
        assertSameImage(stackedFiles(uninterrupted).single(), stackedFiles(interrupted).single())
    }

    @Test
    fun `an interrupted change of the reference continues with the missing frames`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        for (directory in listOf(interrupted, uninterrupted)) run(directory = directory)

        val last = interrupted.resolve("astro-process/normalized/light4.tif")
        val content = last.readBytes()
        val modified = last.lastModified()
        last.writeText("no image")
        assertThrows<Exception> { run(config("light3") { performance.threads = 1 }, interrupted) }
        last.writeBytes(content)
        assertTrue(last.setLastModified(modified))
        val finished = times("aligned", interrupted)
        assertEquals(setOf("light1.tif", "light2.tif", "light3.tif"), finished.keys.filter { it.endsWith(".tif") }.toSet())

        run(config("light3"), interrupted)
        run(config("light3"), uninterrupted)

        assertEquals(finished, times("aligned", interrupted).filterKeys { it in finished })
        assertSameImage(stackedFiles(uninterrupted).single(), stackedFiles(interrupted).single())
    }

    @Test
    fun `a new master frame of an interrupted run affects all frames`() {
        val (interrupted, uninterrupted) = createTwoDirectories()
        val configure: ProcessConfig.() -> Unit = { calibrate.enabled = true }
        for (directory in listOf(interrupted, uninterrupted)) {
            createRandomAstroImages(directory.resolve("bias"), "bias", 2, addSignal = false)
        }
        interrupted.resolve("bias").listFiles()!!.forEach { it.copyTo(uninterrupted.resolve("bias/${it.name}"), overwrite = true) }
        for (directory in listOf(interrupted, uninterrupted)) run(config(configure = configure), directory)

        noiseBiasLevel = 0.03
        createRandomAstroImages(testDir.resolve("newbias"), "bias", 2, addSignal = false)
        for (directory in listOf(interrupted, uninterrupted)) {
            testDir.resolve("newbias").listFiles()!!.forEach { it.copyTo(directory.resolve("bias/${it.name}"), overwrite = true) }
            assertTrue(directory.resolve("bias").listFiles { f -> f.name.startsWith("master_") }!!.single().delete())
        }

        // stops after the master frame was created
        assertThrows<IllegalStateException> { run(config { configure(); format.inputDirectory = "missing" }, interrupted) }
        run(config(configure = configure), interrupted)
        run(config(configure = configure), uninterrupted)

        fun minBackground(directory: File) =
            directory.resolve("astro-process/normalized/minBackground.yaml").readLines().map { it.substringAfter(": ").toDouble() }
        for ((expected, actual) in minBackground(uninterrupted).zip(minBackground(interrupted))) {
            assertEquals(expected, actual, roundingTolerance)
        }
        for (name in listOf("light1", "light2", "light3", "light4")) {
            val calibrated = "astro-process/calibrated/$name.tif"
            assertSameImage(uninterrupted.resolve(calibrated), interrupted.resolve(calibrated), roundingTolerance)
        }
        assertSameImage(stackedFiles(uninterrupted).single(), stackedFiles(interrupted).single(), roundingTolerance)
    }

    @Test
    fun `a missing minimum background is determined from all frames`() {
        createFrames()
        run()
        val minBackground = testDir.resolve("astro-process/normalized/minBackground.yaml")
        val expected = minBackground.readText()
        val stacked = stackedFiles().single().copyTo(testDir.resolve("old.tif"))

        assertTrue(minBackground.delete())
        assertTrue(testDir.resolve("astro-process/normalized/light2.tif").delete())
        run()

        assertEquals(expected, minBackground.readText())
        assertSameImage(stacked, stackedFiles().single())
    }

    @Test
    fun `a frame that could not be aligned is tried again when it was changed by an interrupted run`() {
        createFrames()
        val noise = createRandomAstroImage(width, height, emptyList(), addSignal = false)
        ImageWriter.write(noise, testDir.resolve("light5.png"))
        run()
        assertEquals(4, stackedMetadata(4).stackedCount)

        testDir.resolve("spare/light5.png").copyTo(testDir.resolve("light5.png"), overwrite = true)
        assertTrue(testDir.resolve("astro-process/calibrated/light5.tif").delete())
        runInterruptedBeforeAlign(testDir)
        run()

        assertEquals(listOf("light1", "light2", "light3", "light4", "light5"), stackedMetadata(5).frames)
    }

    @Test
    fun `changing the weighting restacks without touching the frames`() =
        assertRestacked(before = {}, after = { stack.weighting = FrameWeighting.Fwhm })

    @Test
    fun `changing the algorithm restacks without touching the frames`() =
        assertRestacked(before = {}, after = { stack.algorithm = StackAlgorithm.Median })

    @Test
    fun `changing kappa restacks without touching the frames`() =
        assertRestacked(
            before = { stack.algorithm = StackAlgorithm.SigmaClipAverage },
            after = { stack.algorithm = StackAlgorithm.SigmaClipAverage; stack.kappa = 1.0 },
        )

    private fun assertRestacked(before: ProcessConfig.() -> Unit, after: ProcessConfig.() -> Unit) {
        createFrames()
        run(config(configure = before))
        val frameTimes = stages.associateWith { times(it) }
        val stackedTimes = times("stacked")
        val oldStack = stackedFiles().single().copyTo(testDir.resolve("old.tif"))

        run(config(configure = after))

        for ((stage, expected) in frameTimes) assertEquals(expected, times(stage), stage)
        assertRewritten(stackedTimes, times("stacked"), stackResults)
        assertNotEquals(0.0, maxDifference(oldStack, stackedFiles().single()))

        val restacked = times("stacked")
        run(config(configure = after))
        assertEquals(restacked, times("stacked"), "the new stack is reused")
    }

    @Test
    fun `changed settings of an interrupted run are not mixed up with the old stack`() {
        createFrames()
        run()
        runInterruptedBeforeStack(testDir) { stack.algorithm = StackAlgorithm.Median }
        run(config { stack.algorithm = StackAlgorithm.Median })
        val median = stackedFiles().single().copyTo(testDir.resolve("median.tif"))

        run()
        assertNotEquals(0.0, maxDifference(median, stackedFiles().single()))
    }

    @Test
    fun `a stack without signature is reused and the signature is written`() {
        createFrames()
        run()
        assertTrue(signatureFile().exists())
        val signature = signatureFile().readText()
        val before = times("stacked")
        assertTrue(signatureFile().delete())

        run()

        assertEquals(before, times("stacked"))
        assertEquals(signature, signatureFile().readText())
    }

    @Test
    fun `changing the reference aligns all frames again and rewrites their previews`() {
        createFrames()
        run()
        val before = stages.associateWith { times(it) }

        run(config("light3"))

        assertRewritten(before.getValue("calibrated"), times("calibrated"), emptySet())
        assertRewritten(before.getValue("normalized"), times("normalized"), emptySet())
        assertRewritten(before.getValue("aligned"), times("aligned"), before.getValue("aligned").keys)
        assertEquals(12, before.getValue("aligned").size, "image, transform and preview of 4 frames")
        assertFalse(testDir.resolve("astro-process/aligned/failed.txt").exists())
    }
}
