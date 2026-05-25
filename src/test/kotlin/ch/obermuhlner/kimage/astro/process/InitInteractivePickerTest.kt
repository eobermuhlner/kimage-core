package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.BufferedReader
import java.io.File
import java.io.StringReader
import java.nio.file.Path

class InitInteractivePickerTest {

    @TempDir
    lateinit var configDir: Path

    @TempDir
    lateinit var workflowsDir: Path

    private lateinit var configFile: File
    private lateinit var registry: WorkflowRegistry

    @BeforeEach
    fun setUp() {
        configFile = configDir.resolve("kimage-astro-process.yaml").toFile()
        registry = WorkflowRegistry(workflowsDir)
    }

    private fun defaultDetection() = SmartInitDetection(
        inputExtension = "fit",
        inputDirectory = ".",
        debayerEnabled = true,
        bayerPattern = "RGGB",
        biasDirectory = "bias",
        darkDirectory = "dark",
        flatDirectory = "flat",
        darkflatDirectory = "darkflat",
        sigmoidMidpoint = 0.01,
        targetName = null,
        lightFileCount = 10,
    )

    private fun readerOf(input: String) = BufferedReader(StringReader(input))

    @Test
    fun `blank stdin selects first workflow mono-rgb`() {
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("\n")
        )
        assertEquals(0, result, "Expected exit code 0, logs: $logs")
        assertTrue(configFile.exists(), "Config file should be created")
        val content = configFile.readText()
        assertTrue(content.contains("enabled: false"),
            "Expected debayer disabled (mono-rgb) in config, got:\n$content")
    }

    @Test
    fun `selecting 2 chooses osc-broadband`() {
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("2\n")
        )
        assertEquals(0, result, "Expected exit code 0, logs: $logs")
        assertTrue(configFile.exists(), "Config file should be created")
        val content = configFile.readText()
        assertTrue(content.contains("# Convert Bayer pattern to RGB (disable if already RGB)"),
            "Expected broadband sentinel string in config")
    }

    @Test
    fun `out-of-range input exits non-zero`() {
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("99\n")
        )
        assertNotEquals(0, result, "Expected non-zero exit for out-of-range input")
        assertFalse(configFile.exists(), "Config file should not be created on error")
    }

    @Test
    fun `non-numeric input exits non-zero`() {
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("abc\n")
        )
        assertNotEquals(0, result, "Expected non-zero exit for non-numeric input")
        assertFalse(configFile.exists(), "Config file should not be created on error")
    }

    @Test
    fun `picker output contains Select workflow prompt`() {
        val logs = mutableListOf<String>()
        handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("1\n")
        )
        val output = logs.joinToString("\n")
        assertTrue(output.contains("Select workflow [1]:"),
            "Expected 'Select workflow [1]:' prompt in output, got:\n$output")
    }

    @Test
    fun `picker output contains all 6 workflow names`() {
        val logs = mutableListOf<String>()
        handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("1\n")
        )
        val output = logs.joinToString("\n")
        listOf(
            "mono-rgb", "osc-broadband", "osc-narrowband-ha-oiii",
            "osc-narrowband-ha-oiii-sii", "osc-small-object", "starless"
        ).forEach { name ->
            assertTrue(output.contains(name), "Expected '$name' in picker output")
        }
    }

    @Test
    fun `selecting entry 1 explicitly produces same result as mono-rgb`() {
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            emptyList(), configFile, registry, defaultDetection(),
            log = { logs.add(it) },
            reader = readerOf("1\n")
        )
        assertEquals(0, result)
        val content = configFile.readText()
        assertTrue(content.contains("enabled: false"),
            "Expected debayer disabled (mono-rgb) when selecting 1")
    }
}
