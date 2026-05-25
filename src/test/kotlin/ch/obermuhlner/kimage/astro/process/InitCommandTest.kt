package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class InitCommandTest {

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

    @Test
    fun `init osc-broadband writes config with broadband sentinel strings`() {
        val result = handleInitCommand(
            listOf("osc-broadband"), configFile, registry, defaultDetection()
        )
        assertEquals(0, result)
        assertTrue(configFile.exists())
        val content = configFile.readText()
        assertTrue(content.contains("# Convert Bayer pattern to RGB (disable if already RGB)"),
            "Expected broadband debayer sentinel comment in config")
        assertTrue(content.contains("bayerPattern: RGGB"),
            "Expected RGGB bayer pattern in config")
    }

    @Test
    fun `init mono-rgb writes config with debayer disabled`() {
        val result = handleInitCommand(
            listOf("mono-rgb"), configFile, registry, defaultDetection()
        )
        assertEquals(0, result)
        assertTrue(configFile.exists())
        val content = configFile.readText()
        assertTrue(content.contains("enabled: false"),
            "Expected debayer disabled in mono-rgb config")
    }

    @Test
    fun `init without force refuses when config already exists`() {
        configFile.writeText("existing config content")
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            emptyList(), configFile, registry, defaultDetection()
        ) { logs.add(it) }
        assertNotEquals(0, result)
        assertEquals("existing config content", configFile.readText(),
            "Existing config file should be unchanged")
        assertTrue(logs.any { "--force" in it },
            "Error message should mention --force: $logs")
    }

    @Test
    fun `init with force overwrites existing config`() {
        configFile.writeText("old config content")
        val result = handleInitCommand(
            listOf("--force"), configFile, registry, defaultDetection()
        )
        assertEquals(0, result)
        val content = configFile.readText()
        assertNotEquals("old config content", content,
            "Config file should have been overwritten")
        assertTrue(content.contains("inputImageExtension"),
            "New config should contain inputImageExtension")
    }

    @Test
    fun `init unknown workflow exits non-zero with --list hint`() {
        val logs = mutableListOf<String>()
        val result = handleInitCommand(
            listOf("no-such-workflow"), configFile, registry, defaultDetection()
        ) { logs.add(it) }
        assertNotEquals(0, result)
        assertTrue(logs.any { "--list" in it },
            "Error message should mention --list: $logs")
        assertFalse(configFile.exists(),
            "Config file should not be created on error")
    }
}
