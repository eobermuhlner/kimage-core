package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.util.Log
import ch.obermuhlner.kimage.astro.annotate.PixelTransform
import ch.obermuhlner.kimage.astro.annotate.WCSParser
import ch.obermuhlner.kimage.astro.annotate.transformPixels
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import java.io.File
import java.io.IOException

/**
 * Maps the pixels of an ASTAP solution of a TIFF image to the pixels of the image in kimage.
 *
 * ASTAP counts pixels from 1 and flips the rows of TIFF images (y points up), kimage counts pixels from 0
 * and the first row is at the top. The vertical offset was measured by solving the same frame as FITS and as TIFF.
 */
fun astapTiffPixelTransform(imageHeight: Int) = PixelTransform(1.0, 0.0, -1.0, 0.0, -1.0, imageHeight - 1.0)

/**
 * Plate solves an image with the external ASTAP command line solver.
 *
 * The image is written as TIFF to the [outputDirectory] and solved, so that the orientation of the solution is
 * always the same whatever the format of the input frames is. The solution is converted to the pixel
 * coordinates of the image (origin at the top left, pixels counted from 0, see [astapTiffPixelTransform]).
 * ASTAP writes its own, unconverted solution to [wcsFile].
 *
 * @param fieldOfView height of the image in degrees (ASTAP `-fov`), `null` to let ASTAP use its default
 */
class AstapPlateSolver(
    private val executable: String = "astap_cli",
    private val outputDirectory: File = File("astro-process"),
    private val fieldOfView: Double? = null,
    private val commandRunner: (List<String>) -> String = ::runCommand,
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

        val solveFile = outputDirectory.resolve("reference-solve.tif")
        val output = try {
            ImageWriter.write(image, solveFile)
            commandRunner(arguments(solveFile, searchRa, searchDec, searchRadius))
        } catch (e: IOException) {
            Log.info("WARNING: Failed to execute '$executable': ${e.message}")
            return null
        } finally {
            solveFile.delete()
        }
        Log.info(output)

        return if (wcsFile.exists()) {
            WCSParser.parse(wcsFile).transformPixels(astapTiffPixelTransform(image.height))
        } else {
            Log.info("WARNING: ASTAP did not solve $inputFile")
            null
        }
    }

}

private fun runCommand(arguments: List<String>): String {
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
