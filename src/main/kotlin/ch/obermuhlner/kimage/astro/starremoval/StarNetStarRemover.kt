package ch.obermuhlner.kimage.astro.starremoval

import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.values.onEach
import java.io.File
import java.nio.file.Files

data class CommandResult(val exitCode: Int, val output: String)

/** Runs an external command, abstracted so that tests do not need the real program. */
fun interface CommandRunner {
    fun run(command: List<String>, workingDirectory: File?): CommandResult
}

object ProcessCommandRunner : CommandRunner {
    override fun run(command: List<String>, workingDirectory: File?): CommandResult {
        val process = ProcessBuilder(command)
            .directory(workingDirectory)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        return CommandResult(process.waitFor(), output)
    }
}

/**
 * Removes the stars from an image with the external StarNet++ command line program.
 *
 * StarNet++ reads and writes 16 bit TIFF files and works best on stretched (non-linear) images.
 * It loads its network weights from its working directory, so it is always started in the directory of its executable.
 *
 * @param executable path of the StarNet++ executable, or its name to find it on the `PATH`
 * @param stride tile stride passed to StarNet++ (a smaller stride is slower but avoids tile seams)
 */
class StarNetStarRemover(
    private val executable: String = DEFAULT_EXECUTABLE,
    private val stride: Int = 256,
    private val runner: CommandRunner = ProcessCommandRunner,
    private val pathEntries: List<File> = systemPath(),
) {

    /**
     * Returns [image] without its stars.
     *
     * StarNet++ works on stretched images and removes too much from linear ones (dark rings in the star cores).
     * With [stretchBackground] a linear image is stretched with a midtone transfer function so that its median
     * becomes [stretchBackground] before StarNet++ sees it, and the stretch is undone on the starless result, so
     * that the result is linear again. An image that is already brighter is not stretched.
     */
    fun removeStars(image: Image, stretchBackground: Double? = null): Image {
        if (stretchBackground != null) {
            val median = medianOf(image)
            if (median < stretchBackground) {
                val midtones = MidtoneStretch.midtonesFor(median, stretchBackground)
                val stretched = image.onEach { MidtoneStretch.mtf(it, midtones) }
                return removeStars(stretched, null).onEach { MidtoneStretch.mtf(it, 1.0 - midtones) }
            }
        }
        return runStarNet(image)
    }

    private fun medianOf(image: Image): Double {
        val step = maxOf(1, image.width * image.height / 500_000)
        val samples = ArrayList<Double>()
        for (channel in image.channels) {
            var index = 0
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    if (index++ % step == 0) samples += image.getPixel(x, y, channel)
                }
            }
        }
        samples.sort()
        return samples[samples.size / 2]
    }

    private fun runStarNet(image: Image): Image {
        val program = resolveExecutable()

        val tempDirectory = Files.createTempDirectory("starnet").toFile()
        try {
            val inputFile = tempDirectory.resolve("input.tif")
            val outputFile = tempDirectory.resolve("starless.tif")
            ImageWriter.write(image, inputFile)

            val command = listOf(program.absolutePath, inputFile.absolutePath, outputFile.absolutePath, stride.toString())
            val result = runner.run(command, program.absoluteFile.parentFile)
            check(result.exitCode == 0) { "StarNet++ '${program.absolutePath}' failed with exit code ${result.exitCode}:\n${result.output}" }
            check(outputFile.exists()) { "StarNet++ '${program.absolutePath}' did not write the starless image:\n${result.output}" }

            return ImageReader.read(outputFile)
        } finally {
            tempDirectory.deleteRecursively()
        }
    }

    /** Fails with a helpful message if the StarNet++ executable cannot be found. */
    fun requireAvailable() {
        resolveExecutable()
    }

    private fun resolveExecutable(): File {
        val explicit = File(executable)
        if (explicit.isAbsolute || executable.contains('/') || executable.contains('\\')) {
            if (explicit.isFile) return explicit
        } else {
            for (entry in pathEntries) {
                for (name in listOf(executable, "$executable.exe")) {
                    val candidate = entry.resolve(name)
                    if (candidate.isFile) return candidate
                }
            }
        }
        error(
            "StarNet++ executable '$executable' not found" +
                (if (explicit.isAbsolute) "." else " on the PATH.") +
                " Install StarNet++ and add it to the PATH, or set extractStars.starnetExecutable to its full path."
        )
    }

    companion object {
        const val DEFAULT_EXECUTABLE = "starnet++"

        fun systemPath(): List<File> =
            (System.getenv("PATH") ?: "").split(File.pathSeparator).filter { it.isNotBlank() }.map { File(it) }
    }
}
