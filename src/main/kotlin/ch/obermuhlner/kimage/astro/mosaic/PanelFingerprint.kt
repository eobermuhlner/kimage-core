package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.calibrationDirectory
import ch.obermuhlner.kimage.astro.process.AnnotateConfig
import ch.obermuhlner.kimage.astro.process.EnhanceConfig
import ch.obermuhlner.kimage.astro.process.MosaicConfig
import ch.obermuhlner.kimage.astro.process.OutputFormatConfig
import ch.obermuhlner.kimage.astro.process.PerformanceConfig
import ch.obermuhlner.kimage.astro.process.ProcessConfig
import ch.obermuhlner.kimage.astro.process.currentVersion
import ch.obermuhlner.kimage.astro.process.sessionDirectory
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.security.MessageDigest

/** Written next to a panel after it was processed, see [panelFingerprint]. */
const val PANEL_STAMP_FILE = "panel-settings.txt"

/**
 * Everything that the stacked result of a panel depends on: the program version, the settings of the stages up to the stack,
 * and the names, sizes and modification times of the light frames and of the calibration frames.
 *
 * The panel is not processed again by a mosaic run while its stamp file contains the same fingerprint,
 * the settings of the stitching, `enhance`, `annotate` and `output` are not part of it.
 *
 * @param panelConfig the configuration of the panel as made by [panelConfig]
 */
fun panelFingerprint(panelConfig: ProcessConfig, workingDirectory: File): String {
    val relevant = panelConfig.copy(
        description = null,
        version = null,
        enhance = EnhanceConfig(),
        annotate = AnnotateConfig(),
        output = OutputFormatConfig(),
        sources = null,
        performance = PerformanceConfig(),
        mosaic = MosaicConfig(),
    )
    val text = buildString {
        appendLine("version ${currentVersion()}")
        appendLine(Yaml().dumpAsMap(relevant))
        for (session in panelConfig.sessions.orEmpty()) {
            val directory = sessionDirectory(workingDirectory, session)
            val calibrate = session.calibrate.applyTo(panelConfig.calibrate)
            val calibrationDirectories = listOf(calibrate.biasDirectory, calibrate.darkDirectory, calibrate.flatDirectory, calibrate.darkflatDirectory)
                .mapNotNull { calibrationDirectory(directory, it, calibrate.searchParentDirectories) }
            for (frameDirectory in listOf(directory) + calibrationDirectories) {
                appendLine("directory ${frameDirectory.absoluteFile.normalize().path}")
                for (file in frameDirectory.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }) {
                    appendLine("${file.name} ${file.length()} ${file.lastModified()}")
                }
            }
        }
    }
    return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
