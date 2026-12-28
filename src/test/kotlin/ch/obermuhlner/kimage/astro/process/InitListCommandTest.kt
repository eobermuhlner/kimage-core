package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class InitListCommandTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `handleInitListCommand contains all 8 workflow names`() {
        val registry = WorkflowRegistry(tempDir)
        val lines = mutableListOf<String>()
        handleInitListCommand(registry) { lines.add(it) }

        val output = lines.joinToString("\n")
        listOf(
            "mono-rgb",
            "osc-broadband",
            "osc-narrowband-ha-oiii",
            "osc-narrowband-ha-oiii-sii",
            "osc-narrowband-ha-oiii-sii-starnet",
            "osc-narrowband-ha-oiii-starnet",
            "osc-small-object",
            "starless",
        ).forEach { name ->
            assertTrue(output.contains(name), "Expected '$name' in output")
        }
    }

    @Test
    fun `handleInitListCommand contains non-empty descriptions for each workflow`() {
        val registry = WorkflowRegistry(tempDir)
        val lines = mutableListOf<String>()
        handleInitListCommand(registry) { lines.add(it) }

        val workflowNames = listOf(
            "mono-rgb",
            "osc-broadband",
            "osc-narrowband-ha-oiii",
            "osc-narrowband-ha-oiii-sii",
            "osc-narrowband-ha-oiii-sii-starnet",
            "osc-narrowband-ha-oiii-starnet",
            "osc-small-object",
            "starless",
        )
        for (name in workflowNames) {
            val line = lines.firstOrNull { it.contains(name) }
            assertNotNull(line, "Expected line with '$name'")
            val withoutName = line!!.replace(name, "").trim()
            assertTrue(withoutName.isNotBlank(), "Expected non-empty description for '$name', got: '$line'")
        }
    }

    @Test
    fun `handleInitListCommand includes workflows directory path`() {
        val registry = WorkflowRegistry(tempDir)
        val lines = mutableListOf<String>()
        handleInitListCommand(registry) { lines.add(it) }

        val output = lines.joinToString("\n")
        assertTrue(
            output.contains(tempDir.toString()),
            "Expected workflows directory path '$tempDir' in output"
        )
    }

    @Test
    fun `handleInitListCommand lists workflows in alphabetical order`() {
        val registry = WorkflowRegistry(tempDir)
        val lines = mutableListOf<String>()
        handleInitListCommand(registry) { lines.add(it) }

        val orderedNames = listOf(
            "mono-rgb",
            "osc-broadband",
            "osc-narrowband-ha-oiii",
            "osc-narrowband-ha-oiii-sii",
            "osc-narrowband-ha-oiii-sii-starnet",
            "osc-narrowband-ha-oiii-starnet",
            "osc-small-object",
            "starless",
        )
        val workflowLines = lines.filter { line -> orderedNames.any { line.contains(it) } }
        assertEquals(orderedNames.size, workflowLines.size)
        for (i in orderedNames.indices) {
            assertTrue(workflowLines[i].contains(orderedNames[i]),
                "Expected '${orderedNames[i]}' at position $i, got: '${workflowLines[i]}'")
        }
    }
}
