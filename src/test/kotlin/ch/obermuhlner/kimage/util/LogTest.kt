package ch.obermuhlner.kimage.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.time.LocalDateTime

class LogTest {

    @TempDir
    lateinit var directory: File

    private val fixedTime = LocalDateTime.of(2026, 1, 2, 3, 4, 5, 678_000_000)

    private fun <T> captureConsole(block: () -> T): Pair<T, String> {
        val output = ByteArrayOutputStream()
        val originalOut = System.out
        System.setOut(PrintStream(output, true))
        try {
            return block() to output.toString()
        } finally {
            System.setOut(originalOut)
        }
    }

    private fun logFile(): File = directory.resolve("logs").listFiles()!!.single()

    @Test
    fun `log file is created with timestamp in name in missing directory`() {
        Log.withFile(directory.resolve("logs"), { fixedTime }) {
            Log.info("hello")
        }

        assertEquals("kimage-astro-process_20260102-030405.log", logFile().name)
    }

    @Test
    fun `file lines have a timestamp and the console lines do not`() {
        val (_, console) = captureConsole {
            Log.withFile(directory.resolve("logs"), { fixedTime }) {
                Log.info("hello")
            }
        }

        assertEquals(listOf("2026-01-02 03:04:05.678 hello"), logFile().readLines())
        assertEquals("hello", console.trim())
    }

    @Test
    fun `every line of a multi line message has a timestamp`() {
        captureConsole {
            Log.withFile(directory.resolve("logs"), { fixedTime }) {
                Log.info("first\nsecond")
                Log.info()
            }
        }

        assertEquals(
            listOf("2026-01-02 03:04:05.678 first", "2026-01-02 03:04:05.678 second", "2026-01-02 03:04:05.678"),
            logFile().readLines().map { it.trimEnd() },
        )
    }

    @Test
    fun `warn and error are marked`() {
        captureConsole {
            Log.withFile(directory.resolve("logs"), { fixedTime }) {
                Log.warn("careful")
                Log.error("broken", IllegalStateException("boom"))
            }
        }

        val lines = logFile().readLines()
        assertEquals("2026-01-02 03:04:05.678 WARNING: careful", lines[0])
        assertEquals("2026-01-02 03:04:05.678 ERROR: broken", lines[1])
        assertTrue(lines.any { it.contains("IllegalStateException: boom") }, lines.toString())
    }

    @Test
    fun `nothing is written to the file after withFile returns`() {
        captureConsole {
            Log.withFile(directory.resolve("logs"), { fixedTime }) {
                Log.info("inside")
            }
            Log.info("outside")
        }

        assertEquals(listOf("2026-01-02 03:04:05.678 inside"), logFile().readLines())
        assertNull(Log.currentFile)
    }

    @Test
    fun `exception in block is logged and rethrown`() {
        captureConsole {
            assertThrows<IllegalArgumentException> {
                Log.withFile(directory.resolve("logs"), { fixedTime }) {
                    throw IllegalArgumentException("bad config")
                }
            }
        }

        val text = logFile().readText()
        assertTrue(text.contains("ERROR"), text)
        assertTrue(text.contains("IllegalArgumentException: bad config"), text)
        assertNull(Log.currentFile)
    }

    @Test
    fun `nested withFile keeps writing to the outer file`() {
        captureConsole {
            Log.withFile(directory.resolve("logs"), { fixedTime }) {
                Log.withFile(directory.resolve("other"), { fixedTime }) {
                    Log.info("inner")
                }
                Log.info("outer")
            }
        }

        assertEquals(2, logFile().readLines().size)
        assertTrue(!directory.resolve("other").exists())
    }
}
