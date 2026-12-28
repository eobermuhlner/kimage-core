package ch.obermuhlner.kimage.util

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Simple logger that writes to the console and, while inside [withFile], to a timestamped log file.
 *
 * The console shows the plain message, the log file prefixes every line with a timestamp.
 */
object Log {
    private val fileNameFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private val lineFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    private val lock = Any()
    private var writer: PrintWriter? = null
    private var clock: () -> LocalDateTime = LocalDateTime::now

    /** The log file currently written to, or `null` if only the console is used. */
    var currentFile: File? = null
        private set

    fun info(message: String = "") = write(message)

    fun warn(message: String) = write("WARNING: $message")

    fun error(message: String, throwable: Throwable? = null) {
        write("ERROR: $message")
        if (throwable != null) {
            write(StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString().trimEnd())
        }
    }

    /**
     * Runs [block] while logging also to a new file `kimage-astro-process_yyyyMMdd-HHmmss.log` in [directory].
     *
     * An exception thrown by [block] is logged and rethrown.
     * If a log file is already open, [block] just continues to use it.
     */
    fun <T> withFile(directory: File, clock: () -> LocalDateTime = LocalDateTime::now, block: () -> T): T {
        synchronized(lock) {
            if (currentFile != null) return block()

            directory.mkdirs()
            val file = directory.resolve("kimage-astro-process_${clock().format(fileNameFormat)}.log")
            this.clock = clock
            writer = PrintWriter(file.writer(Charsets.UTF_8).buffered(), true)
            currentFile = file
        }
        try {
            return block()
        } catch (e: Throwable) {
            error(e.message ?: e.javaClass.name, e)
            throw e
        } finally {
            synchronized(lock) {
                writer?.close()
                writer = null
                currentFile = null
                this.clock = LocalDateTime::now
            }
        }
    }

    /** Lines of the current thread collected by [buffered], with the time they were logged. */
    private val buffer = ThreadLocal<MutableList<Pair<LocalDateTime, String>>?>()

    /**
     * Runs [block] and writes all lines logged by the current thread as one uninterrupted block,
     * starting with the marker line `--- <frameName> ---`, when the block ends (also by exception).
     *
     * Lines of other threads never appear inside the block.
     * The timestamp of every line is taken when it is logged.
     * With [enabled] `false` the lines are written immediately and without marker.
     * A nested call joins the buffer of the outer call.
     */
    fun <T> buffered(frameName: String, enabled: Boolean = true, block: () -> T): T {
        if (!enabled || buffer.get() != null) return block()

        val lines = mutableListOf<Pair<LocalDateTime, String>>()
        buffer.set(lines)
        try {
            return block()
        } finally {
            buffer.remove()
            val marker = (lines.firstOrNull()?.first ?: currentTime()) to "--- $frameName ---"
            if (lines.isNotEmpty()) {
                synchronized(lock) {
                    for ((time, message) in listOf(marker) + lines) {
                        output(time, message)
                    }
                }
            }
        }
    }

    private fun write(message: String) {
        val lines = buffer.get()
        if (lines != null) {
            lines.add(currentTime() to message)
            return
        }
        synchronized(lock) {
            output(clock(), message)
        }
    }

    private fun currentTime(): LocalDateTime = synchronized(lock) { clock() }

    /** Must be called holding [lock]. */
    private fun output(time: LocalDateTime, message: String) {
        System.out.println(message)
        val fileWriter = writer ?: return
        val timestamp = time.format(lineFormat)
        for (line in message.lines()) {
            fileWriter.println("$timestamp $line".trimEnd())
        }
    }
}
