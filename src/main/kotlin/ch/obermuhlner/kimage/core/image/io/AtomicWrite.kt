package ch.obermuhlner.kimage.core.image.io

import ch.obermuhlner.kimage.core.image.Image
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Suffix of the temporary files; it never matches an image extension. */
const val TEMPORARY_FILE_SUFFIX = ".tmp"

/**
 * Writes [file] through a temporary file in the same directory and renames it when [write] has finished.
 *
 * A failure (or a killed process) never leaves a partial file under the final name.
 * [write] receives the temporary file, whose name does not carry the image extension.
 */
fun writeAtomically(file: File, write: (temporary: File) -> Unit) {
    val temporary = file.resolveSibling(file.name + TEMPORARY_FILE_SUFFIX)
    try {
        write(temporary)
        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        temporary.delete()
    }
}

/** Writes the image atomically in the format given by the extension of [file]. */
fun writeImageAtomically(image: Image, file: File) {
    val format = ImageWriter.formatOf(file)
    writeAtomically(file) { temporary -> ImageWriter.write(image, temporary, format) }
}

/** Deletes leftover temporary files (of a killed run) in [directory]. */
fun deleteTemporaryFiles(directory: File) {
    directory.listFiles { f -> f.isFile && f.name.endsWith(TEMPORARY_FILE_SUFFIX) }?.forEach { it.delete() }
}
