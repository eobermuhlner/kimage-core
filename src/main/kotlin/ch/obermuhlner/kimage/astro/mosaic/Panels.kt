package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.process.MosaicConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.SessionConfig
import ch.obermuhlner.kimage.astro.process.findInputFrames
import ch.obermuhlner.kimage.core.image.io.imageExtension
import java.io.File

/**
 * One panel of a mosaic: the frames of the same sky field, stacked on their own.
 *
 * Currently a panel has exactly one session, the structure allows several nights per panel later.
 */
data class Panel(val name: String, val sessions: List<SessionConfig>)

/** The directory with the calibrated, aligned and stacked frames of the [panel]. */
fun panelDirectory(workingDirectory: File, panel: Panel): File =
    workingDirectory.resolve("astro-process/panels/${panel.name}")

/**
 * The panels of the mosaic: `mosaic.panels` if set, otherwise every subdirectory of `format.inputDirectory`
 * that has light frames (sorted by name, `astro-process` is never a panel).
 *
 * @throws IllegalStateException if there are no panels, a panel has no frames or the names are not valid
 */
fun findPanels(workingDirectory: File, config: ProcessConfig): List<Panel> {
    val explicit = config.mosaic.panels
    val sessions: List<SessionConfig> = if (explicit != null) {
        check(explicit.isNotEmpty()) { "mosaic.panels is empty: add at least one panel, or remove it to use the subdirectories of format.inputDirectory" }
        explicit.map { SessionConfig(name = it.name, directory = it.directory, calibrate = it.calibrate) }
    } else {
        val lights = workingDirectory.resolve(config.format.inputDirectory).absoluteFile.normalize()
        val extension = config.format.inputImageExtension.lowercase()
        lights.listFiles().orEmpty()
            .filter { it.isDirectory && it.name != "astro-process" && !it.name.startsWith(".") }
            .filter { directory -> directory.listFiles().orEmpty().any { it.isFile && it.imageExtension == extension } }
            .sortedBy { it.name }
            .map { SessionConfig(name = it.name, directory = it.path) }
            .also {
                check(it.isNotEmpty()) {
                    "mosaic.enabled is true, but there is no subdirectory with *.${config.format.inputImageExtension} frames in $lights. " +
                        "Put the frames of every panel into its own subdirectory, or list them in mosaic.panels."
                }
            }
    }

    // validates names, directories and frames of the panels in the same way as for sessions
    findInputFrames(workingDirectory, config.copy(sessions = sessions.toMutableList(), format = config.format.copy(inputDirectory = ".")))
    return sessions.map { Panel(it.name, listOf(it)) }
}

/** Fails early with a message naming the key if the mosaic settings do not make sense. */
fun requireMosaicConfig(config: ProcessConfig) {
    val mosaic: MosaicConfig = config.mosaic
    require(mosaic.outputScale > 0.0 && mosaic.outputScale <= 1.0) {
        "mosaic.outputScale must be greater than 0 and at most 1, but is ${mosaic.outputScale}"
    }
    if (!mosaic.enabled) return
    require(config.sessions == null) {
        "mosaic.enabled cannot be combined with sessions: use mosaic.panels to list the panels, or remove sessions"
    }
    require(!config.stack.perFrame) { "mosaic.enabled cannot be combined with stack.perFrame: a mosaic needs stacked panels" }
}

/** The configuration that calibrates, aligns and stacks one [panel] in its own directories, see [panelDirectory]. */
fun panelConfig(config: ProcessConfig, panel: Panel): ProcessConfig {
    val base = "astro-process/panels/${panel.name}"
    return config.copy(
        // the panels are kept as FITS, with the WCS that the stitching needs
        format = config.format.copy(inputDirectory = ".", outputImageExtension = "fits"),
        sessions = panel.sessions.toMutableList(),
        calibrate = config.calibrate.copy(calibratedOutputDirectory = "$base/calibrated"),
        normalizeBackground = config.normalizeBackground.copy(outputDirectory = "$base/normalized"),
        // a reference file names a frame of one panel, every panel chooses its own reference
        align = config.align.copy(alignedOutputDirectory = "$base/aligned", referenceFile = null),
        stack = config.stack.copy(stackedOutputDirectory = "$base/stacked"),
        enhance = config.enhance.copy(enhancedOutputDirectory = "$base/enhanced"),
        mosaic = MosaicConfig(),
    )
}
