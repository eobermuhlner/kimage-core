package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

/** `init` without a workflow name behaves like `init --list`: it lists the workflows and writes nothing. */
class InitWithoutWorkflowTest {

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

    private fun detection() = SmartInitDetection(
        inputExtension = "fit",
        inputDirectory = ".",
        debayerEnabled = true,
        bayerPattern = "RGGB",
        biasDirectory = "bias",
        darkDirectory = "dark",
        flatDirectory = "flat",
        darkflatDirectory = "darkflat",
        targetName = null,
        lightFileCount = 10,
    )

    private fun runInit(args: List<String>, logs: MutableList<String>): Int =
        handleInitCommand(args, configFile, registry, detection(), log = { logs.add(it) })

    @Test
    fun `init without arguments lists workflows and exits successfully`() {
        val logs = mutableListOf<String>()
        val result = runInit(emptyList(), logs)

        assertEquals(0, result)
        val output = logs.joinToString("\n")
        listOf(
            "mono-rgb", "osc-broadband", "osc-narrowband-ha-oiii",
            "osc-narrowband-ha-oiii-sii", "osc-narrowband-ha-oiii-sii-starnet", "osc-narrowband-ha-oiii-starnet", "osc-small-object", "starless"
        ).forEach { name -> assertTrue(output.contains(name), "Expected '$name' in output:\n$output") }
        assertTrue(output.contains(workflowsDir.toString()), "Expected templates directory in output:\n$output")
    }

    @Test
    fun `init without arguments does not write a config file`() {
        runInit(emptyList(), mutableListOf())
        assertFalse(configFile.exists())
    }

    @Test
    fun `init without arguments does not touch an existing config file`() {
        configFile.writeText("original")
        val logs = mutableListOf<String>()
        val result = runInit(emptyList(), logs)

        assertEquals(0, result)
        assertEquals("original", configFile.readText())
        assertFalse(logs.joinToString("\n").contains("already exists"))
    }

    @Test
    fun `init with only --force does not write a config file`() {
        configFile.writeText("original")
        val result = runInit(listOf("--force"), mutableListOf())

        assertEquals(0, result)
        assertEquals("original", configFile.readText())
    }

    @Test
    fun `init without arguments explains how to create the config`() {
        val logs = mutableListOf<String>()
        runInit(emptyList(), logs)

        val output = logs.joinToString("\n")
        assertTrue(output.contains("init <workflow-name>"), "Expected usage hint in output:\n$output")
        assertTrue(output.contains("--force"), "Expected --force hint in output:\n$output")
    }

    @Test
    fun `init with a workflow name still writes the config`() {
        val result = runInit(listOf("osc-broadband"), mutableListOf())

        assertEquals(0, result)
        assertTrue(configFile.exists())
    }
}
