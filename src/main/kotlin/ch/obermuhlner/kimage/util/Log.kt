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

    private fun write(message: String) {
        synchronized(lock) {
            System.out.println(message)
            val fileWriter = writer ?: return
            val timestamp = clock().format(lineFormat)
            for (line in message.lines()) {
                fileWriter.println("$timestamp $line".trimEnd())
            }
        }
    }
}
