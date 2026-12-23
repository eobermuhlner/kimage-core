package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Installed templates follow new bundled versions unless the user edited them. */
class WorkflowUpdateTest {

    @TempDir
    lateinit var directory: Path

    private val name = "mono-rgb"
    private val bundled = WorkflowRegistry.loadFromClasspath(name)
    private val old = "description: old version\nquick: false\n"
    private val previous = mapOf(name to setOf(workflowHash(old)))

    private fun installed() = directory.resolve("$name.yaml")

    @Test
    fun `an unedited previous version is updated, also with windows line endings`() {
        installed().writeText(old.replace("\n", "\r\n"))

        assertEquals(bundled, WorkflowRegistry(directory, previous).load(name))
    }

    @Test
    fun `an edited template is kept`() {
        installed().writeText(old + "# my change\n")

        assertEquals(old + "# my change\n", WorkflowRegistry(directory, previous).load(name))
    }

    @Test
    fun `a template installed by this version is updated by a later one`() {
        WorkflowRegistry(directory, emptyMap()).load(name)
        // simulate that an older text was installed and recorded
        installed().writeText(old)
        val record = directory.resolve(".installed")
        record.writeText(record.readText().replace("$name ${workflowHash(bundled)}", "$name ${workflowHash(old)}"))

        assertEquals(bundled, WorkflowRegistry(directory, emptyMap()).load(name))
    }

    @Test
    fun `the released previous versions are known`() {
        val versions = previousWorkflowVersions()
        for (workflow in listOf("mono-rgb", "osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-sii", "osc-small-object", "starless")) {
            assertTrue(versions[workflow].orEmpty().size >= 2, workflow)
        }
    }

    @Test
    fun `the osc workflows with local white balance are known previous versions`() {
        val versions = previousWorkflowVersions()
        assertTrue("b75c5c60aa1f0ec4a54eff7346292bc3887777a9b65e7574f451bc433c5d666b" in versions["osc-broadband"].orEmpty())
        assertTrue("3e81ccabf4f836dda5be8031991df26ea9b19aed827452ce42d2a21f95b37fc9" in versions["osc-small-object"].orEmpty())
    }
}
