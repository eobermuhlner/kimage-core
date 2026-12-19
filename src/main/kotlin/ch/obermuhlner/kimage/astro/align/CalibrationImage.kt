package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.image.bayer.findBayerBadPixels
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.stack.stack
import ch.obermuhlner.kimage.core.matrix.values.values
import ch.obermuhlner.kimage.util.elapsed
import java.io.File

fun processCalibrationImages(
    calibrationName: String,
    baseDirectory: File,
    dirty: Boolean,
    calibrationImageDirectoryPath: String,
    searchParentDirectories: Boolean,
    debayer: Boolean,
    bayerPattern: BayerPattern = BayerPattern.RGGB,
    inputImageExtension: String = "fit",
    outputImageExtension: String = "tif",
    debayerImage: (Image) -> Image = { img ->
        val badPixels = img[Channel.Red].findBayerBadPixels()
        println("Found ${badPixels.size} bad pixels")
        img.debayer(bayerPattern, badpixelCoords = badPixels)
    },
): Pair<Image?, Boolean> {
    val imageDirectory = if (searchParentDirectories) {
        generateSequence(baseDirectory.absoluteFile) { it.parentFile }
            .map { it.resolve(calibrationImageDirectoryPath) }
            .find { it.exists() && it.isDirectory }
    } else {
        baseDirectory.resolve(calibrationImageDirectoryPath)
    }
    if (imageDirectory == null) return Pair(null, dirty)

    val debayerName = if (debayer) "debayer" else "bayer"
    val masterFileName = "master_${calibrationName}_${debayerName}.$outputImageExtension"
    val masterImageFile = imageDirectory.resolve(masterFileName)
    if (masterImageFile.isFile) {
        println("Loading calibration $calibrationName image: $masterImageFile")
        return Pair(ImageReader.read(masterImageFile), dirty)
    }

    val imageDirectoryFiles = imageDirectory.listFiles()
    if (imageDirectoryFiles == null || imageDirectoryFiles.isEmpty()) return Pair(null, dirty)

    val imageSuppliers =
        imageDirectoryFiles
        .filter { file -> file.extension == inputImageExtension }
        .map { file ->
            {
                elapsed("Debayer $file") {
                    val img = ImageReader.read(file)
                    if (debayer) debayerImage(img) else img
                }
            }
        }

    return elapsed("Stacking $masterImageFile") {
        val stackedImage = stack(imageSuppliers)

        ImageWriter.write(stackedImage, masterImageFile)

        Pair(stackedImage, true)
    }
}

/**
 * Builds the master flat used to divide light frames.
 *
 * The additive offset of the flat is removed first (the darkflat, which already contains the bias,
 * or otherwise the bias), then every channel is normalized to a mean of 1.
 * The input images are not modified.
 */
fun prepareMasterFlat(flat: Image, bias: Image?, darkflat: Image?): Image {
    val offset = darkflat ?: bias
    val result = MatrixImage(flat.width, flat.height, flat.channels) { channel, _, _ ->
        val m = flat[channel].copy()
        if (offset != null) {
            val o = offset[channel]
            m.applyEach { row, col, v -> v - o[row, col] }
        }
        val average = m.values().average()
        m.applyEach { v -> v / average }
        m
    }
    return result
}

/**
 * Calibrates a light frame: `(light - bias - (dark - bias) * darkScalingFactor) / flat`.
 *
 * The master dark is assumed to contain the bias, so only the dark current is scaled.
 * Without a bias the full dark is scaled.
 * The [flat] must already be normalized (see [prepareMasterFlat]); pixels where the flat
 * is zero or negative are left undivided.
 * The input images are not modified.
 */
fun calibrateLight(
    light: Image,
    bias: Image?,
    dark: Image?,
    flat: Image?,
    darkScalingFactor: Double = 1.0,
): Image {
    return MatrixImage(light.width, light.height, light.channels) { channel, _, _ ->
        val m = light[channel].copy()
        val b = bias?.get(channel)
        val d = dark?.get(channel)
        val f = flat?.get(channel)
        m.applyEach { row, col, v ->
            var value = v
            if (b != null) {
                value -= b[row, col]
            }
            if (d != null) {
                val darkCurrent = if (b != null) d[row, col] - b[row, col] else d[row, col]
                value -= darkCurrent * darkScalingFactor
            }
            if (f != null) {
                val flatValue = f[row, col]
                if (flatValue > 0.0) {
                    value /= flatValue
                }
            }
            value
        }
        m
    }
}
