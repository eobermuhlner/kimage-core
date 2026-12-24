package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.nio.file.Path
import kotlin.io.path.*

class WorkflowRegistryTest {

    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `list on empty temp dir seeds exactly 8 files and returns 8 WorkflowEntry values with non-empty descriptions`() {
        val registry = WorkflowRegistry(tempDir)
        val entries = registry.list()
        assertEquals(8, entries.size, "Should seed and return 8 entries")
        assertTrue(entries.all { it.description.isNotEmpty() }, "All entries should have non-empty descriptions")
        assertEquals(8, tempDir.listDirectoryEntries("*.yaml").size, "Should have created 8 yaml files")
    }

    @Test
    fun `seeding is idempotent - existing files are not overwritten`() {
        val registry1 = WorkflowRegistry(tempDir)
        registry1.list()

        val oscBroadband = tempDir.resolve("osc-broadband.yaml")
        val original = oscBroadband.readText()
        oscBroadband.writeText(original + "\n# custom user comment")

        val registry2 = WorkflowRegistry(tempDir)
        val entries = registry2.list()

        assertEquals(8, entries.size, "Should still return 8 entries")
        assertTrue(
            tempDir.resolve("osc-broadband.yaml").readText().endsWith("# custom user comment"),
            "Custom comment should be preserved"
        )
    }

    @Test
    fun `load osc-broadband returns text containing all required sentinel strings`() {
        val registry = WorkflowRegistry(tempDir)
        val text = registry.load("osc-broadband")
        assertTrue(text.contains("enabled: true               # Convert Bayer pattern to RGB (disable if already RGB)"))
        assertTrue(text.contains("bayerPattern: RGGB"))
        assertTrue(text.contains("inputImageExtension: fit"))
        assertTrue(text.contains("# Enhancement Pipeline"))
    }

    @Test
    fun `load mono-rgb returns text with debayer disabled and sentinel comment intact`() {
        val registry = WorkflowRegistry(tempDir)
        val text = registry.load("mono-rgb")
        assertTrue(text.contains("enabled: false"), "mono-rgb should have enabled: false in debayer section")
        assertTrue(
            text.contains("# Convert Bayer pattern to RGB (disable if already RGB)"),
            "Sentinel comment should be intact"
        )
        assertFalse(
            text.contains("enabled: true               # Convert Bayer pattern to RGB"),
            "mono-rgb should not have enabled: true in debayer section"
        )
    }

    @Test
    fun `all 8 bundled templates parse without exception via SnakeYAML`() {
        val yaml = Yaml()
        val names = listOf(
            "mono-rgb",
            "osc-broadband",
            "osc-narrowband-ha-oiii",
            "osc-narrowband-ha-oiii-sii",
            "osc-narrowband-ha-oiii-sii-starnet",
            "osc-narrowband-ha-oiii-starnet",
            "osc-small-object",
            "starless",
        )
        for (name in names) {
            val text = WorkflowRegistry.loadFromClasspath(name)
            val config = yaml.loadAs(text, ProcessConfig::class.java)
            assertNotNull(config, "Template $name should parse to non-null ProcessConfig")
        }
    }

    @Test
    fun `load unknown workflow throws WorkflowNotFoundException with list hint`() {
        val registry = WorkflowRegistry(tempDir)
        val ex = assertThrows<WorkflowNotFoundException> { registry.load("unknown") }
        assertTrue(ex.message!!.contains("--list"), "Exception message should contain --list hint")
    }

    @Test
    fun `user-created custom yaml with description line appears in list results`() {
        val registry1 = WorkflowRegistry(tempDir)
        registry1.list()

        tempDir.resolve("custom.yaml").writeText("description: My custom workflow\nquick: false\n")

        val registry2 = WorkflowRegistry(tempDir)
        val entries = registry2.list()
        val custom = entries.find { it.name == "custom" }
        assertNotNull(custom, "User-created workflow should appear in list")
        assertEquals("My custom workflow", custom!!.description)
    }

    @Test
    fun `list results are sorted alphabetically`() {
        val registry = WorkflowRegistry(tempDir)
        val names = registry.list().map { it.name }
        assertEquals(
            listOf("mono-rgb", "osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-sii", "osc-narrowband-ha-oiii-sii-starnet", "osc-narrowband-ha-oiii-starnet", "osc-small-object", "starless"),
            names
        )
    }

    @Test
    fun `loadFromClasspath returns same text as load after seeding`() {
        val registry = WorkflowRegistry(tempDir)
        val fromDisk = registry.load("osc-broadband")
        val fromClasspath = WorkflowRegistry.loadFromClasspath("osc-broadband")
        assertEquals(fromClasspath, fromDisk)
    }

    @Test
    fun `workflows with branches write a separate output file for every branch`() {
        val workflows = listOf("mono-rgb", "osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-sii", "osc-narrowband-ha-oiii-sii-starnet", "osc-narrowband-ha-oiii-starnet", "osc-small-object", "starless")
        val withBranches = workflows
            .associateWith { Yaml().loadAs(WorkflowRegistry.loadFromClasspath(it), ProcessConfig::class.java) }
            .filterValues { !it.enhance.branches.isNullOrEmpty() }

        assertTrue("osc-broadband" in withBranches)
        for ((name, config) in withBranches) {
            assertTrue("{branchName}" in config.output.outputName, "$name: ${config.output.outputName}")
            val branchNames = config.enhance.branches!!.map { it.name }
            assertTrue(branchNames.size == branchNames.distinct().size, "$name: $branchNames")
        }
    }
}
