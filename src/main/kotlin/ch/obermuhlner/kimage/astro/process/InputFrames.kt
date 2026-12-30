package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.io.imageExtension
import ch.obermuhlner.kimage.core.image.io.imageNameWithoutExtension
import java.io.File
import java.util.Locale

/**
 * A light frame.
 *
 * @param file the original file
 * @param session the name of its session, `null` without `sessions`
 * @param name the unique name of all files of the frame in the pipeline: `<session>_<original name>`, or the original name without `sessions`
 */
data class InputFrame(val file: File, val session: String?, val name: String)

/**
 * The light frames of all `sessions` in the order of the configuration, the frames of a session sorted by file name.
 *
 * Without `sessions` these are the frames in `format.inputDirectory` (an empty list if there are none).
 *
 * @throws IllegalStateException if the `sessions` are not valid or a session has no frames
 */
fun findInputFrames(workingDirectory: File, config: ProcessConfig): List<InputFrame> {
    val sessions = config.sessions
        ?: return listFrames(workingDirectory.resolve(config.format.inputDirectory), config.format).map { InputFrame(it, null, it.imageNameWithoutExtension) }

    check(sessions.isNotEmpty()) { "sessions is empty: add at least one session, or remove it to use the frames in format.inputDirectory" }
    requireSessionNames(sessions.map { it.name })

    val frames = sessions.flatMap { session ->
        check(session.directory.isNotBlank()) { "Session '${session.name}' has no directory" }
        val directory = sessionDirectory(workingDirectory, session)
        check(directory.isDirectory) { "The directory of session '${session.name}' does not exist: $directory" }
        val inputDirectory = directory.resolve(config.format.inputDirectory).normalize()
        val files = listFrames(inputDirectory, config.format)
        check(files.isNotEmpty()) {
            "No input files of session '${session.name}' found with extension '${config.format.inputImageExtension}' in $inputDirectory. " +
                "Check the directory of the session, format.inputImageExtension and format.inputDirectory."
        }
        files.map { InputFrame(it, session.name, "${session.name}_${it.imageNameWithoutExtension}") }
    }

    // session "a" with the frame "b_c" and session "a_b" with the frame "c"
    for (sameName in frames.groupBy { it.name.lowercase(Locale.ROOT) }.values) {
        val other = sameName.firstOrNull { it.session != sameName[0].session } ?: continue
        error("Sessions '${sameName[0].session}' and '${other.session}' both have a frame with the prefixed name '${other.name}', rename one of the sessions")
    }
    return frames
}

/**
 * The frame named by `align.referenceFile`: the unique name of a frame, or its original name if only one session has it.
 * The extension is optional.
 *
 * @throws IllegalArgumentException if there is no such frame or it is ambiguous
 */
internal fun findReferenceFrame(frames: List<InputFrame>, referenceFile: String): InputFrame {
    // a name without extension can contain dots ("Light_60.0s_-10.3C_0001"), so it is also searched as it is
    val wanted = setOf(File(referenceFile).name, File(referenceFile).imageNameWithoutExtension)
    frames.firstOrNull { it.name in wanted }?.let { return it }

    // the same image can exist with and without .gz
    val candidates = frames.filter { it.file.imageNameWithoutExtension in wanted }.distinctBy { it.name }
    require(candidates.isNotEmpty()) { "Reference file '$referenceFile' not found, available frames: ${frames.joinToString { it.name }}" }
    require(candidates.size == 1) {
        "Reference file '$referenceFile' is ambiguous, set align.referenceFile to one of: ${candidates.joinToString { it.name }}"
    }
    return candidates[0]
}

/** The directory of the [session], also the first directory where its calibration frames are searched. */
internal fun sessionDirectory(workingDirectory: File, session: SessionConfig): File =
    workingDirectory.resolve(session.directory).absoluteFile.normalize()

private fun listFrames(directory: File, format: FormatConfig): List<File> =
    directory.listFiles().orEmpty()
        .filter { it.isFile && it.imageExtension == format.inputImageExtension.lowercase() }
        .sorted()

private const val INVALID_NAME_CHARACTERS = "<>:\"/\\|?*"

private fun requireSessionNames(names: List<String>) {
    val used = mutableSetOf<String>()
    names.forEachIndexed { index, name ->
        check(name.isNotBlank()) { "Session number ${index + 1} has no name" }
        check(name == name.trim() && name.none { it in INVALID_NAME_CHARACTERS || it.isISOControl() }) {
            "The session name '$name' is not valid: it is part of file names and must not contain $INVALID_NAME_CHARACTERS or start or end with a space"
        }
        // file names that only differ in case are the same file on Windows and macOS
        check(used.add(name.lowercase(Locale.ROOT))) { "The session name '$name' is used more than once, every session needs its own name" }
    }
}
