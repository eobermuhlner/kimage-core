package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.util.Log
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.image.bayer.findBayerBadPixels
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.imageExtension
import ch.obermuhlner.kimage.core.image.io.writeImageAtomically
import ch.obermuhlner.kimage.core.image.stack.stack
import ch.obermuhlner.kimage.core.matrix.values.values
import ch.obermuhlner.kimage.util.elapsed
import java.io.File

/** Directory with the calibration frames, `null` if it is not found in any parent directory. */
internal fun calibrationDirectory(baseDirectory: File, calibrationImageDirectoryPath: String, searchParentDirectories: Boolean): File? =
    if (searchParentDirectories) {
        generateSequence(baseDirectory.absoluteFile) { it.parentFile }
            .map { it.resolve(calibrationImageDirectoryPath) }
            .find { it.exists() && it.isDirectory }
    } else {
        baseDirectory.resolve(calibrationImageDirectoryPath)
    }

private fun masterFileName(calibrationName: String, debayer: Boolean, outputImageExtension: String): String =
    "master_${calibrationName}_${if (debayer) "debayer" else "bayer"}.$outputImageExtension"

/** The existing master frame that [processCalibrationImages] uses with the same arguments, `null` if there is none. */
fun findCalibrationMaster(
    calibrationName: String,
    baseDirectory: File,
    calibrationImageDirectoryPath: String,
    searchParentDirectories: Boolean,
    debayer: Boolean,
    outputImageExtension: String,
): File? =
    calibrationDirectory(baseDirectory, calibrationImageDirectoryPath, searchParentDirectories)
        ?.resolve(masterFileName(calibrationName, debayer, outputImageExtension))
        ?.takeIf { it.isFile }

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
        Log.info("Found ${badPixels.size} bad pixels")
        img.debayer(bayerPattern, badpixelCoords = badPixels)
    },
): Pair<Image?, Boolean> {
    val imageDirectory = calibrationDirectory(baseDirectory, calibrationImageDirectoryPath, searchParentDirectories)
        ?: return Pair(null, dirty)

    val masterImageFile = imageDirectory.resolve(masterFileName(calibrationName, debayer, outputImageExtension))
    if (masterImageFile.isFile) {
        Log.info("Loading calibration $calibrationName image: $masterImageFile")
        return Pair(ImageReader.read(masterImageFile), dirty)
    }

    val imageDirectoryFiles = imageDirectory.listFiles()
    if (imageDirectoryFiles == null || imageDirectoryFiles.isEmpty()) return Pair(null, dirty)

    val imageSuppliers =
        imageDirectoryFiles
        .filter { file -> file.imageExtension == inputImageExtension.lowercase() }
        .map { file ->
            {
                elapsed(if (debayer) "Reading and debayering $file" else "Reading $file") {
                    val img = ImageReader.read(file)
                    if (debayer) debayerImage(img) else img
                }
            }
        }

    return elapsed("Stacking $masterImageFile") {
        val stackedImage = stack(imageSuppliers)

        writeImageAtomically(stackedImage, masterImageFile)

        Pair(stackedImage, true)
    }
}

/**
 * Builds the master flat used to divide light frames.
 *
 * The additive offset of the flat is removed first (the darkflat, which already contains the bias,
 * or otherwise the bias or the [blackLevel]), then every channel is normalized to a mean of 1.
 * With [bayerMosaic] the four positions of the 2x2 Bayer cell are normalized separately,
 * so that the color of the flat light source does not change the colors of the light frames.
 * The input images are not modified.
 */
fun prepareMasterFlat(flat: Image, bias: Image?, darkflat: Image?, bayerMosaic: Boolean = false, blackLevel: Double? = null): Image {
    val offset = darkflat ?: bias
    val result = MatrixImage(flat.width, flat.height, flat.channels) { channel, _, _ ->
        val m = flat[channel].copy()
        if (offset != null) {
            val o = offset[channel]
            m.applyEach { row, col, v -> v - o[row, col] }
        } else if (blackLevel != null) {
            m.applyEach { v -> v - blackLevel }
        }
        if (bayerMosaic) {
            val sums = DoubleArray(4)
            val counts = IntArray(4)
            for (row in 0 until m.rows) {
                for (col in 0 until m.cols) {
                    val position = row % 2 * 2 + col % 2
                    sums[position] += m[row, col]
                    counts[position]++
                }
            }
            m.applyEach { row, col, v ->
                val position = row % 2 * 2 + col % 2
                v / (sums[position] / counts[position])
            }
        } else {
            val average = m.values().average()
            m.applyEach { v -> v / average }
        }
        m
    }
    return result
}

/**
 * Calibrates a light frame: `(light - bias - (dark - bias) * darkScalingFactor) / flat`.
 *
 * The master dark is assumed to contain the bias, so only the dark current is scaled.
 * Without a bias the full dark is scaled.
 * The [blackLevel] is the constant value of a bias and is only used without a [bias].
 * The [vignette] is divided like a flat.
 * The [pedestal] is added if a bias, black level or dark is subtracted, so that the noise of a faint background
 * does not become negative (and clipped when the image is saved).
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
    pedestal: Double = 0.0,
    blackLevel: Double? = null,
    vignette: RadialVignette? = null,
): Image {
    return MatrixImage(light.width, light.height, light.channels) { channel, _, _ ->
        val m = light[channel].copy()
        val b = bias?.get(channel)
        val d = dark?.get(channel)
        val f = flat?.get(channel)
        m.applyEach { row, col, v ->
            var value = v
            val biasValue = if (b != null) b[row, col] else blackLevel
            if (biasValue != null) {
                value -= biasValue
            }
            if (d != null) {
                val darkCurrent = if (biasValue != null) d[row, col] - biasValue else d[row, col]
                value -= darkCurrent * darkScalingFactor
            }
            if (f != null) {
                val flatValue = f[row, col]
                if (flatValue > 0.0) {
                    value /= flatValue
                }
            }
            if (vignette != null) {
                value /= vignette.factor(col, row, light.width, light.height)
            }
            if (biasValue != null || d != null) {
                value += pedestal
            }
            value
        }
        m
    }
}
