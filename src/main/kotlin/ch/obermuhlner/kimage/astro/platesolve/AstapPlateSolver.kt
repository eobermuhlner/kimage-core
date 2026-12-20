package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.util.Log
import ch.obermuhlner.kimage.astro.annotate.WCSParser
import ch.obermuhlner.kimage.core.image.Image
import java.io.File
import java.io.IOException

/**
 * Plate solves an image with the external ASTAP command line solver.
 *
 * The solution is written by ASTAP to [wcsFile] in [outputDirectory].
 *
 * @param fieldOfView height of the image in degrees (ASTAP `-fov`), `null` to let ASTAP use its default
 */
class AstapPlateSolver(
    private val executable: String = "astap_cli",
    private val outputDirectory: File = File("astro-process"),
    private val fieldOfView: Double? = null,
) : PlateSolver {

    private val outputBaseFile: File get() = outputDirectory.resolve("reference")

    /** The WCS file that ASTAP writes. */
    val wcsFile: File get() = outputDirectory.resolve("reference.wcs")

    /**
     * Builds the ASTAP command line.
     *
     * ASTAP expects the search position as RA in hours (`-ra`) and as south pole distance in degrees (`-spd` = dec + 90).
     */
    fun arguments(inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): List<String> {
        val args = mutableListOf(executable, "-f", inputFile.absolutePath, "-o", outputBaseFile.absolutePath)
        if (searchRa != null && searchDec != null) {
            args += listOf("-ra", (searchRa / 15.0).toString())
            args += listOf("-spd", (searchDec + 90.0).toString())
        }
        if (searchRadius != null) {
            args += listOf("-r", searchRadius.toString())
        }
        if (fieldOfView != null) {
            args += listOf("-fov", fieldOfView.toString())
        }
        return args
    }

    override fun solve(image: Image, inputFile: File, searchRa: Double?, searchDec: Double?, searchRadius: Double?): Map<String, String>? {
        outputDirectory.mkdirs()
        // never return the solution of a previous run if this one fails
        wcsFile.delete()

        val output = try {
            executeCommand(arguments(inputFile, searchRa, searchDec, searchRadius))
        } catch (e: IOException) {
            Log.info("WARNING: Failed to execute '$executable': ${e.message}")
            return null
        }
        Log.info(output)

        return if (wcsFile.exists()) {
            WCSParser.parse(wcsFile)
        } else {
            Log.info("WARNING: ASTAP did not solve $inputFile")
            null
        }
    }

    private fun executeCommand(arguments: List<String>): String {
        val process = ProcessBuilder(arguments)
            .redirectErrorStream(true)
            .start()

        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            Log.info("WARNING: Command '${arguments[0]}' exited with code $exitCode")
        }

        return output
    }
}
