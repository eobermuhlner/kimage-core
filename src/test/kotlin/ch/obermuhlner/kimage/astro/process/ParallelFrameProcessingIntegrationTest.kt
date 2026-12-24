package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.calibrateLight
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.StackAlgorithm
import ch.obermuhlner.kimage.util.parallelMapOrdered
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

/**
 * Parallel frame processing gives the same results as sequential processing.
 */
class ParallelFrameProcessingIntegrationTest : AbstractAstroProcessIntegrationTest() {

    private val frameCount = 6

    private lateinit var sequentialDir: File
    private lateinit var parallelDir: File

    private fun config(
        threads: Int,
        calibrate: Boolean,
        normalizeBackground: NormalizeBackgroundConfig = NormalizeBackgroundConfig(enabled = false),
        align: AlignConfig = AlignConfig(reject = FrameRejectConfig(enabled = false), autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
    ) = ProcessConfig(
        format = FormatConfig(inputImageExtension = "png", outputImageExtension = "tif", debayer = DebayerConfig(enabled = false)),
        calibrate = CalibrateConfig(
            enabled = calibrate,
            inputImageExtension = "png",
            searchParentDirectories = false,
            autoStretchPreview = AutoStretchPreviewConfig(enabled = false),
        ),
        normalizeBackground = normalizeBackground,
        align = align,
        stack = StackConfig(algorithm = StackAlgorithm.Average, autoStretchPreview = AutoStretchPreviewConfig(enabled = false)),
        enhance = EnhanceConfig(steps = mutableListOf(), histogram = HistogramConfig(enabled = false)),
        annotate = AnnotateConfig(enabled = false),
        output = OutputFormatConfig(outputName = "test_output", outputImageExtensions = mutableListOf("tif")),
        performance = PerformanceConfig(threads = threads),
    )

    /** The same generated frames in two working directories. */
    private fun createFrames(withCalibration: Boolean) {
        width = 60
        height = 60
        satelliteTrailProbability = 0.0
        initTestRun()
        sequentialDir = testDir.resolve("sequential")
        parallelDir = testDir.resolve("parallel")

        createRandomAstroImages(sequentialDir, "light", frameCount)
        if (withCalibration) {
            createRandomFlatImages(sequentialDir.resolve("flat"), "flat", 3)
            createRandomAstroImages(sequentialDir.resolve("dark"), "dark", 3, jitter = 0.0, addSignal = false)
            createRandomAstroImages(sequentialDir.resolve("bias"), "bias", 3, jitter = 0.0, addSignal = false, addReadNoise = false)
        }
        sequentialDir.copyRecursively(parallelDir)
    }

    private fun run(directory: File, config: ProcessConfig) {
        val process = AstroProcess(config)
        process.workingDirectory = directory
        process.processAstro()
    }

    private fun logText(directory: File): String =
        directory.resolve("astro-process/logs").listFiles { f -> f.extension == "log" }!!.single().readText()

    private fun logLines(directory: File): List<String> = logText(directory).lines().filter { it.isNotBlank() }.map { it.drop(24) }

    private fun assertImagesIdentical(expected: Image, actual: Image, name: String) {
        assertEquals(expected.channels, actual.channels, name)
        assertEquals(expected.width, actual.width, name)
        assertEquals(expected.height, actual.height, name)
        for (channel in expected.channels) {
            for (y in 0 until expected.height) {
                for (x in 0 until expected.width) {
                    assertEquals(expected[x, y, channel], actual[x, y, channel], "$name $channel at $x,$y")
                }
            }
        }
    }

    private fun assertDirectoriesIdentical(relativeDir: String, extension: String = "tif") {
        val sequential = sequentialDir.resolve(relativeDir).listFiles { f -> f.extension == extension }!!.sortedBy { it.name }
        val parallel = parallelDir.resolve(relativeDir).listFiles { f -> f.extension == extension }!!.sortedBy { it.name }
        assertEquals(sequential.map { it.name }, parallel.map { it.name })
        assertTrue(sequential.isNotEmpty(), "no files in $relativeDir")
        for (i in sequential.indices) {
            assertImagesIdentical(ImageReader.read(sequential[i]), ImageReader.read(parallel[i]), sequential[i].name)
        }
    }

    private fun assertMasterFramesIdentical() {
        for (name in listOf("flat", "dark", "bias")) {
            val sequential = sequentialDir.resolve(name).listFiles { f -> f.name.startsWith("master_") }!!.single()
            val parallel = parallelDir.resolve(name).listFiles { f -> f.name.startsWith("master_") }!!.single()
            assertImagesIdentical(ImageReader.read(sequential), ImageReader.read(parallel), sequential.name)
        }
    }

    @Test
    fun `calibrated frames with calibration are identical for 1 and 4 threads`() {
        createFrames(withCalibration = true)

        run(sequentialDir, config(1, calibrate = true))
        run(parallelDir, config(4, calibrate = true))

        assertDirectoriesIdentical("astro-process/calibrated")
        assertMasterFramesIdentical()
    }

    @Test
    fun `calibrated frames without calibration are identical for 1 and 4 threads`() {
        createFrames(withCalibration = false)

        run(sequentialDir, config(1, calibrate = false))
        run(parallelDir, config(4, calibrate = false))

        assertDirectoriesIdentical("astro-process/calibrated")
        assertEquals(
            sequentialDir.resolve("astro-process/aligned/alignment-report.tsv").readText(),
            parallelDir.resolve("astro-process/aligned/alignment-report.tsv").readText(),
        )
    }

    @Test
    fun `calibrating on several threads does not modify the master frames`() {
        createFrames(withCalibration = true)
        val bias = ImageReader.read(sequentialDir.resolve("bias/bias1.png"))
        val dark = ImageReader.read(sequentialDir.resolve("dark/dark1.png"))
        val flat = ImageReader.read(sequentialDir.resolve("flat/flat1.png"))
        val biasBefore = ImageReader.read(sequentialDir.resolve("bias/bias1.png"))
        val darkBefore = ImageReader.read(sequentialDir.resolve("dark/dark1.png"))
        val flatBefore = ImageReader.read(sequentialDir.resolve("flat/flat1.png"))
        val lights = (1..frameCount).map { sequentialDir.resolve("light$it.png") }

        lights.parallelMapOrdered(4) { _, file -> calibrateLight(ImageReader.read(file), bias, dark, flat, 1.0, 0.01) }

        assertImagesIdentical(biasBefore, bias, "bias")
        assertImagesIdentical(darkBefore, dark, "dark")
        assertImagesIdentical(flatBefore, flat, "flat")
    }

    @Test
    fun `the log of a parallel run has one marked block per frame without foreign lines`() {
        createFrames(withCalibration = true)

        run(parallelDir, config(4, calibrate = true))

        val allLines = logLines(parallelDir)
        val lines = allLines.takeWhile { !it.startsWith("Finished Calibrating $frameCount light frames") } + allLines.filter { it.startsWith("Finished Calibrating $frameCount light frames") }
        val markers = lines.filter { it.startsWith("--- ") }
        assertEquals((1..frameCount).map { "--- light$it.png ---" }.toSet(), markers.toSet(), lines.toString())
        assertEquals(frameCount, markers.size, "one block per frame")

        val frameName = Regex("""light\d+""")
        var current: String? = null
        for (line in lines) {
            when {
                line.startsWith("--- ") -> current = line.removePrefix("--- ").removeSuffix(" ---").removeSuffix(".png")
                line.startsWith("Finished Calibrating $frameCount light frames") -> current = null
                current != null -> {
                    for (match in frameName.findAll(line)) {
                        assertEquals(current, match.value, "foreign line in block $current: $line")
                    }
                }
            }
        }
        assertTrue(lines.any { it.startsWith("Processing frames with 4 threads") }, "thread count is logged")
    }

    @Test
    fun `the log of a one thread run has the old structure`() {
        createFrames(withCalibration = true)

        run(sequentialDir, config(1, calibrate = true))

        val lines = logLines(sequentialDir)
        assertFalse(lines.any { it.startsWith("--- ") }, "no block markers with one thread")
        val calibrateStage = lines.takeWhile { !it.startsWith("Finished Calibrating $frameCount light frames") }
        val loaded = calibrateStage.filter { it.startsWith("Loading ") && it.contains("light") }.map { Regex("""light\d+""").find(it)!!.value }
        assertEquals((1..frameCount).map { "light$it" }, loaded)
    }

    @Test
    fun `a corrupt frame stops the run with one error naming the frame`() {
        createFrames(withCalibration = false)
        parallelDir.resolve("light3.png").writeBytes(byteArrayOf(1, 2, 3, 4, 5))

        val e = assertThrows<Exception> { run(parallelDir, config(4, calibrate = false)) }

        assertTrue(e.message!!.contains("light3"), e.message)
        assertTrue(e.message!!.startsWith("Failed to process frame"), e.message)
        val errors = logText(parallelDir).lines().filter { it.length > 24 && it.drop(24).startsWith("ERROR:") }
        assertEquals(1, errors.size, errors.toString())
        assertTrue(errors.single().contains("light3"), errors.single())
    }

    @Test
    fun `a rerun after a finished run does not process any frame again`() {
        createFrames(withCalibration = false)
        run(parallelDir, config(4, calibrate = false))
        val calibrated = parallelDir.resolve("astro-process/calibrated").listFiles { f -> f.extension == "tif" }!!.sortedBy { it.name }
        val modified = calibrated.map { it.lastModified() }
        parallelDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)

        run(parallelDir, config(4, calibrate = false))

        val lines = logLines(parallelDir)
        assertFalse(lines.any { it.startsWith("Reading light frame") }, "no frame may be read again")
        assertFalse(lines.any { it.startsWith("--- ") }, "no frame block for skipped frames")
        assertEquals(modified, calibrated.map { it.lastModified() })
    }

    private val normalizeVariants = mapOf(
        "neutralize only" to NormalizeBackgroundConfig(
            enabled = true,
            normalize = BackgroundNormalizeConfig(enabled = false),
            neutralize = BackgroundNeutralizeConfig(enabled = true, offset = 0.05),
        ),
        "normalize only" to NormalizeBackgroundConfig(
            enabled = true,
            normalize = BackgroundNormalizeConfig(enabled = true, offset = 0.02),
            neutralize = BackgroundNeutralizeConfig(enabled = false),
        ),
        "neutralize and normalize" to NormalizeBackgroundConfig(
            enabled = true,
            normalize = BackgroundNormalizeConfig(enabled = true, offset = 0.02),
            neutralize = BackgroundNeutralizeConfig(enabled = true, offset = 0.05),
        ),
    )

    private fun normalizedLines(directory: File): List<String> =
        logLines(directory).dropWhile { !it.startsWith("### Normalizing backgrounds") }.takeWhile { !it.startsWith("### Aligning") }

    @Test
    fun `normalized frames are identical for 1 and 4 threads`() {
        for ((variant, normalizeConfig) in normalizeVariants) {
            createFrames(withCalibration = false)

            run(sequentialDir, config(1, calibrate = false, normalizeBackground = normalizeConfig))
            run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))

            assertDirectoriesIdentical("astro-process/normalized")
            if (normalizeConfig.normalize.enabled) {
                assertEquals(
                    sequentialDir.resolve("astro-process/normalized/minBackground.yaml").readText(),
                    parallelDir.resolve("astro-process/normalized/minBackground.yaml").readText(),
                    variant,
                )
            }
            assertDirectoriesIdentical("astro-process/aligned")
        }
    }

    @Test
    fun `normalize logs thread count and intact frame blocks`() {
        createFrames(withCalibration = false)

        run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeVariants.getValue("neutralize and normalize")))

        val lines = normalizedLines(parallelDir)
        assertTrue(lines.any { it.startsWith("Processing frames with 4 threads") }, "thread count is logged for normalize")
        val markers = lines.filter { it.startsWith("--- ") }
        // one block per frame in the minimum background pass and one in the normalize loop
        assertEquals(frameCount * 2, markers.size, lines.toString())
        assertEquals((1..frameCount).map { "--- light$it.tif ---" }.toSet(), markers.toSet())

        val frameName = Regex("""light\d+""")
        var current: String? = null
        for (line in lines) {
            when {
                line.startsWith("--- ") -> current = line.removePrefix("--- ").removeSuffix(" ---").removeSuffix(".tif")
                line.startsWith("Finished ") && !line.startsWith("Finished Reading") -> {
                    // a stage level line ends the block region only for the ones outside blocks
                }
                current != null -> for (match in frameName.findAll(line)) {
                    assertEquals(current, match.value, "foreign line in block $current: $line")
                }
            }
        }
    }

    @Test
    fun `a rerun after a finished normalize does not normalize any frame again`() {
        createFrames(withCalibration = false)
        val normalizeConfig = normalizeVariants.getValue("neutralize and normalize")
        run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))
        val normalized = parallelDir.resolve("astro-process/normalized").listFiles { f -> f.extension == "tif" }!!.sortedBy { it.name }
        val modified = normalized.map { it.lastModified() }
        parallelDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)

        run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))

        assertFalse(logLines(parallelDir).any { it.startsWith("Loading calibrated") }, "no frame may be normalized again")
        assertEquals(modified, normalized.map { it.lastModified() })
    }

    @Test
    fun `deleting one normalized file recreates only that frame with the same result`() {
        createFrames(withCalibration = false)
        val normalizeConfig = normalizeVariants.getValue("neutralize and normalize")
        run(sequentialDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))
        val normalizedDir = sequentialDir.resolve("astro-process/normalized")
        val files = normalizedDir.listFiles { f -> f.extension == "tif" }!!.sortedBy { it.name }
        val deleted = files[2]
        val expected = ImageReader.read(deleted)
        val modifiedOthers = files.filter { it != deleted }.associate { it.name to it.lastModified() }
        deleted.delete()
        sequentialDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)

        run(sequentialDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))

        assertImagesIdentical(expected, ImageReader.read(deleted), deleted.name)
        val loaded = logLines(sequentialDir).filter { it.startsWith("Loading calibrated") }
        assertEquals(1, loaded.size, loaded.toString())
        assertTrue(loaded.single().contains(deleted.nameWithoutExtension), loaded.single())
        for (file in files.filter { it != deleted }) {
            assertEquals(modifiedOthers[file.name], file.lastModified(), file.name)
        }
    }

    // ---- align stage ----

    private enum class AlignVariant { Plain, Blurred, Unalignable, Best }

    private fun createAlignFrames(variant: AlignVariant) {
        width = 120
        height = 120
        satelliteTrailProbability = 0.0
        initTestRun()
        sequentialDir = testDir.resolve("sequential")
        parallelDir = testDir.resolve("parallel")
        val count = 8
        when (variant) {
            AlignVariant.Blurred -> createRandomAstroImages(sequentialDir, "light", count, starWidthForFrame = { if (it == 4) 2.5 else 0.5 })
            else -> createRandomAstroImages(sequentialDir, "light", count)
        }
        if (variant == AlignVariant.Unalignable) {
            ImageWriter.write(createRandomAstroImage(width, height, emptyList(), addSignal = false), sequentialDir.resolve("light9.png"))
        }
        sequentialDir.copyRecursively(parallelDir)
    }

    private fun alignConfig(variant: AlignVariant) = AlignConfig(
        reference = if (variant == AlignVariant.Best) AlignReference.Best else AlignReference.First,
        reject = FrameRejectConfig(enabled = variant == AlignVariant.Blurred),
        autoStretchPreview = AutoStretchPreviewConfig(enabled = false),
    )

    private fun textWithoutModificationTime(file: File): String =
        if (file.name == "frame-quality.tsv") {
            file.readLines().filter { it.isNotBlank() }.joinToString("\n") { line -> line.split("\t").filterIndexed { i, _ -> i != 2 }.joinToString("\t") }
        } else {
            file.readText()
        }

    private fun assertAlignOutputsIdentical() {
        assertDirectoriesIdentical("astro-process/aligned")
        val sequential = sequentialDir.resolve("astro-process/aligned").listFiles { f -> f.isFile && f.extension != "tif" }!!.sortedBy { it.name }
        val parallel = parallelDir.resolve("astro-process/aligned").listFiles { f -> f.isFile && f.extension != "tif" }!!.sortedBy { it.name }
        assertEquals(sequential.map { it.name }, parallel.map { it.name })
        assertTrue(sequential.any { it.name == "alignment-report.tsv" })
        assertTrue(sequential.any { it.extension == "transform" })
        for (i in sequential.indices) {
            assertEquals(textWithoutModificationTime(sequential[i]), textWithoutModificationTime(parallel[i]), sequential[i].name)
        }
        assertDirectoriesIdentical("astro-process/stacked")
        assertDirectoriesIdentical("astro-process/output")
    }

    @Test
    fun `aligned frames and reports are identical for 1 and 4 threads`() {
        for (variant in AlignVariant.values()) {
            createAlignFrames(variant)

            run(sequentialDir, config(1, calibrate = false, align = alignConfig(variant)))
            run(parallelDir, config(4, calibrate = false, align = alignConfig(variant)))

            assertAlignOutputsIdentical()
            if (variant == AlignVariant.Unalignable) {
                assertEquals(listOf("light9"), parallelDir.resolve("astro-process/aligned/failed.txt").readLines().drop(1))
            }
            if (variant == AlignVariant.Blurred) {
                assertFalse(parallelDir.resolve("astro-process/aligned/light4.tif").exists())
            }
        }
    }

    @Test
    fun `a second run keeps the failed frame rows in the same order for 1 and 4 threads`() {
        createAlignFrames(AlignVariant.Unalignable)
        run(sequentialDir, config(1, calibrate = false, align = alignConfig(AlignVariant.Unalignable)))
        run(parallelDir, config(4, calibrate = false, align = alignConfig(AlignVariant.Unalignable)))
        sequentialDir.resolve("astro-process/logs").deleteRecursively()
        parallelDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)

        run(sequentialDir, config(1, calibrate = false, align = alignConfig(AlignVariant.Unalignable)))
        run(parallelDir, config(4, calibrate = false, align = alignConfig(AlignVariant.Unalignable)))

        assertAlignOutputsIdentical()
        assertTrue(logText(parallelDir).contains("alignment failed in an earlier run"))
    }

    @Test
    fun `a changed alignment setting realigns all frames with identical results for 1 and 4 threads`() {
        createAlignFrames(AlignVariant.Plain)
        val first = alignConfig(AlignVariant.Plain)
        run(sequentialDir, config(1, calibrate = false, align = first))
        run(parallelDir, config(4, calibrate = false, align = first))
        val changed = first.copy(positionTolerance = first.positionTolerance + 1.0)
        sequentialDir.resolve("astro-process/logs").deleteRecursively()
        parallelDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)

        run(sequentialDir, config(1, calibrate = false, align = changed))
        run(parallelDir, config(4, calibrate = false, align = changed))

        assertAlignOutputsIdentical()
        assertTrue(logText(parallelDir).contains("aligning all frames again"))
    }

    @Test
    fun `the log of a parallel align has intact blocks and logs the thread count`() {
        createAlignFrames(AlignVariant.Plain)

        run(parallelDir, config(4, calibrate = false, align = alignConfig(AlignVariant.Plain)))

        val lines = logLines(parallelDir).dropWhile { !it.startsWith("### Aligning") }.let { it.take(1) + it.drop(1).takeWhile { line -> !line.startsWith("### ") } }
        assertTrue(lines.any { it.startsWith("Processing frames with 4 threads") }, "thread count is logged for align")
        val markers = lines.filter { it.startsWith("--- ") }
        assertEquals((1..8).map { "--- light$it.tif ---" }.toSet(), markers.toSet(), lines.toString())
        assertEquals(8, markers.size)
        val frameName = Regex("""light\d+""")
        var current: String? = null
        for (line in lines) {
            when {
                line.startsWith("--- ") -> current = line.removePrefix("--- ").removeSuffix(" ---").removeSuffix(".tif")
                line.startsWith("Finished ") && !line.startsWith("Finished Reading") -> {}
                current != null -> for (match in frameName.findAll(line)) {
                    assertEquals(current, match.value, "foreign line in block $current: $line")
                }
            }
        }
        val identity = parallelDir.resolve("astro-process/aligned/light1.transform").readLines().filter { it.isNotBlank() }
        assertEquals(3, identity.size)
    }

    // ---- atomic writes, failure and resume ----

    private fun stageDirectories(directory: File) = listOf("calibrated", "normalized", "aligned").map { directory.resolve("astro-process/$it") }

    private fun truncate(file: File) = file.writeBytes(file.readBytes().copyOf(60))

    @Test
    fun `a truncated frame stops a parallel run without leaving tmp files or output of that frame`() {
        createFrames(withCalibration = false)
        truncate(parallelDir.resolve("light3.png"))
        val normalizeConfig = normalizeVariants.getValue("neutralize and normalize")

        val e = assertThrows<Exception> { run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig)) }

        assertTrue(e.message!!.contains("light3"), e.message)
        val errors = logText(parallelDir).lines().filter { it.length > 24 && it.drop(24).startsWith("ERROR:") }
        assertEquals(1, errors.size, errors.toString())
        assertTrue(errors.single().contains("light3"), errors.single())
        for (stage in stageDirectories(parallelDir)) {
            val names = stage.list()?.toList() ?: emptyList()
            assertFalse(names.any { it.endsWith(".tmp") }, "tmp file in $stage: $names")
            assertFalse(names.any { it.startsWith("light3") }, "output of the failed frame in $stage: $names")
        }
    }

    @Test
    fun `after replacing the truncated frame a second run equals a run that never failed`() {
        createFrames(withCalibration = false)
        val good = sequentialDir.resolve("light3.png").readBytes()
        truncate(parallelDir.resolve("light3.png"))
        val normalizeConfig = normalizeVariants.getValue("neutralize and normalize")
        assertThrows<Exception> { run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig)) }
        parallelDir.resolve("light3.png").writeBytes(good)

        run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))
        run(sequentialDir, config(1, calibrate = false, normalizeBackground = normalizeConfig))

        assertDirectoriesIdentical("astro-process/calibrated")
        assertDirectoriesIdentical("astro-process/normalized")
        assertDirectoriesIdentical("astro-process/aligned")
        assertDirectoriesIdentical("astro-process/stacked")
        assertEquals(
            sequentialDir.resolve("astro-process/aligned/alignment-report.tsv").readText(),
            parallelDir.resolve("astro-process/aligned/alignment-report.tsv").readText(),
        )
    }

    @Test
    fun `after the first failure no new frames are started`() {
        createFrames(withCalibration = false)
        truncate(parallelDir.resolve("light1.png"))

        assertThrows<Exception> { run(parallelDir, config(2, calibrate = false)) }

        val calibrated = parallelDir.resolve("astro-process/calibrated").listFiles { f -> f.extension == "tif" }!!.size
        assertTrue(calibrated <= 2, "frames started after the failure: $calibrated")
    }

    @Test
    fun `a resumed run recreates only the deleted files and equals the first run`() {
        createAlignFrames(AlignVariant.Plain)
        val normalizeConfig = normalizeVariants.getValue("neutralize and normalize")
        val alignConfig = alignConfig(AlignVariant.Plain)
        val processConfig = { config(4, calibrate = false, normalizeBackground = normalizeConfig, align = alignConfig) }
        run(parallelDir, processConfig())
        run(sequentialDir, config(1, calibrate = false, normalizeBackground = normalizeConfig, align = alignConfig))
        val normalizedDir = parallelDir.resolve("astro-process/normalized")
        val alignedDir = parallelDir.resolve("astro-process/aligned")
        fun modificationTimes(dir: File) = dir.listFiles { f -> f.extension == "tif" }!!.associate { it.name to it.lastModified() }

        // two aligned files are deleted: only those are recreated
        alignedDir.resolve("light1.tif").delete()
        alignedDir.resolve("light2.tif").delete()
        val normalizedBefore = modificationTimes(normalizedDir)
        val alignedBefore = modificationTimes(alignedDir)
        parallelDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)
        run(parallelDir, processConfig())
        assertEquals(normalizedBefore, modificationTimes(normalizedDir))
        val alignedAfter = modificationTimes(alignedDir)
        assertEquals(alignedBefore.keys + setOf("light1.tif", "light2.tif"), alignedAfter.keys)
        for ((name, modified) in alignedBefore) {
            assertEquals(modified, alignedAfter[name], name)
        }

        // a normalized file is deleted: only that one is normalized again (later stages follow the changed input)
        normalizedDir.resolve("light5.tif").delete()
        val normalizedBefore2 = modificationTimes(normalizedDir)
        parallelDir.resolve("astro-process/logs").deleteRecursively()
        Thread.sleep(1100)
        run(parallelDir, processConfig())
        val normalizedAfter2 = modificationTimes(normalizedDir)
        assertTrue(normalizedAfter2.containsKey("light5.tif"))
        for ((name, modified) in normalizedBefore2) {
            assertEquals(modified, normalizedAfter2[name], name)
        }

        assertDirectoriesIdentical("astro-process/normalized")
        assertDirectoriesIdentical("astro-process/aligned")
        assertDirectoriesIdentical("astro-process/stacked")
    }

    @Test
    fun `leftover tmp files of a killed run are deleted at the start of each stage and never stacked`() {
        createFrames(withCalibration = false)
        val normalizeConfig = normalizeVariants.getValue("neutralize and normalize")
        run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))
        val leftovers = stageDirectories(parallelDir).map { it.resolve("light9.tif.tmp").also { f -> f.writeText("partial") } } +
            parallelDir.resolve("astro-process/aligned/light9.transform.tmp").also { it.writeText("partial") }
        parallelDir.resolve("astro-process/logs").deleteRecursively()

        run(parallelDir, config(4, calibrate = false, normalizeBackground = normalizeConfig))

        for (leftover in leftovers) {
            assertFalse(leftover.exists(), "$leftover must be deleted")
        }
    }

    @Test
    fun `align reserves enough memory per frame for the boxed median of the auto stretch`() {
        createFrames(withCalibration = false)
        val process = AstroProcess(config(8, calibrate = false, align = alignConfig(AlignVariant.Plain)))
        process.workingDirectory = parallelDir
        // margin 256 MiB, the reference image (43200 bytes) and room for 2 frames of 24 copies (1036800 bytes each), not for 3
        process.maxMemoryProvider = { 256L * 1024 * 1024 + 43_200L + 2_200_000L }

        process.processAstro()

        val log = logText(parallelDir)
        assertTrue(log.contains("Processing frames with 2 threads (limited by memory, 8 wanted)"), log)
    }
}
