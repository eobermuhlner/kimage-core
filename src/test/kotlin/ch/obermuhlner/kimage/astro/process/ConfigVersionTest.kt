package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class ConfigVersionTest {

    @TempDir
    lateinit var directory: Path

    private val history = parseVersionHistory(
        """
        - version: "3.1.0"
          changes: ["added step blur"]
        - version: "3.0.0"
          changes: ["renamed foo to bar", "removed baz"]
        - version: "2.10.0"
          changes: ["added foo"]
        - version: "2.0.0"
          changes: ["changed default of x"]
        - version: "1.0.0"
          changes: ["first version"]
        """.trimIndent()
    )

    private fun check(text: String) = checkConfigVersion(text, "test.yaml", history)

    private fun failure(text: String): String =
        assertThrows(IncompatibleConfigException::class.java) { check(text) }.message!!

    @Test
    fun `versions are compared numerically`() {
        assertTrue(SemanticVersion.parse("2.10.0")!! > SemanticVersion.parse("2.9.5")!!)
        assertEquals(SemanticVersion(2, 0, 0), SemanticVersion.parse("2"))
        assertEquals(SemanticVersion(2, 1, 0), SemanticVersion.parse("2.1"))
        assertEquals(null, SemanticVersion.parse("2.x"))
        assertEquals(null, SemanticVersion.parse("99999999999"))
    }

    @Test
    fun `the same major version is accepted if it is not newer`() {
        check("version: \"3.1.0\"")
        check("version: 3.0.0")
        check("version: 3")
        check("version: 3.1.7")
    }

    @Test
    fun `an older major version fails and lists only the changes since then`() {
        val message = failure("version: 2.10")

        assertTrue("test.yaml" in message, message)
        assertTrue("2.10.0" in message, message)
        assertTrue("renamed foo to bar" in message, message)
        assertTrue("removed baz" in message, message)
        assertTrue("added step blur" in message, message)
        assertFalse("added foo" in message, message)
        assertFalse("changed default of x" in message, message)
        assertTrue("version: \"3.1.0\"" in message, message)
    }

    @Test
    fun `a config without version is treated as 1_0_0`() {
        for (text in listOf("quick: true", "")) {
            val message = failure(text)
            assertTrue("no version" in message, message)
            assertTrue("changed default of x" in message, message)
            assertFalse("first version" in message, message)
        }
    }

    @Test
    fun `a newer config asks to upgrade the tool`() {
        for (version in listOf("3.2.0", "4.0.0")) {
            val message = failure("version: $version")
            assertTrue(version in message, message)
            assertTrue("Upgrade" in message, message)
        }
    }

    @Test
    fun `an invalid version fails`() {
        for (version in listOf("abc", "[1, 2]", "")) {
            assertTrue("invalid version" in failure("version: $version"), version)
        }
    }

    @Test
    fun `the version is checked before unknown keys of an old config are reported`() {
        val file = directory.resolve("old.yaml").toFile()
        file.writeText("version: 1\nkeyThatWasRemoved: true\n")

        assertThrows(IncompatibleConfigException::class.java) { loadProcessConfig(file) }
        assertThrows(IncompatibleConfigException::class.java) { loadArchiveConfig(file) }
    }

    @Test
    fun `a config of the current version is loaded`() {
        val file = directory.resolve("current.yaml").toFile()
        file.writeText("version: \"${currentVersion()}\"\nquick: true\n")

        val config = loadProcessConfig(file)

        assertTrue(config.quick)
        assertEquals(currentVersion().toString(), config.version)
    }

    @Test
    fun `init refuses an outdated workflow template`() {
        val workflows = directory.resolve("workflows")
        val registry = WorkflowRegistry(workflows)
        registry.list()
        workflows.resolve("mine.yaml").toFile().writeText("description: mine\nversion: 1\n")
        val configFile = directory.resolve("config.yaml").toFile()
        val logs = mutableListOf<String>()

        val exitCode = handleInitCommand(listOf("mine"), configFile, registry) { logs.add(it) }

        assertEquals(1, exitCode)
        assertFalse(configFile.exists())
        assertTrue(logs.any { "mine.yaml" in it && "2.0.0" in it }, logs.toString())
    }

    @Test
    fun `the bundled workflows are compatible with this version`() {
        val names = File("src/main/resources/workflows").listFiles()!!.map { it.nameWithoutExtension }
        assertTrue(names.isNotEmpty())
        for (name in names) {
            checkConfigVersion(WorkflowRegistry.loadFromClasspath(name), name)
        }
    }

    @Test
    fun `the version history is ordered from new to old and describes every version`() {
        val entries = versionHistory()
        assertEquals(entries.map { it.version }.distinct().sortedDescending(), entries.map { it.version })
        for (entry in entries) {
            assertTrue(entry.changes.isNotEmpty() && entry.changes.none { it.isBlank() }, entry.version.toString())
        }
    }
}
