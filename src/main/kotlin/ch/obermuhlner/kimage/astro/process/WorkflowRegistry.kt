package ch.obermuhlner.kimage.astro.process

import java.nio.file.Path
import java.nio.file.Paths
import kotlin.io.path.*

data class WorkflowEntry(val name: String, val description: String)

class WorkflowNotFoundException(name: String) : Exception(
    "Workflow '$name' not found. Use 'init --list' to see available workflows."
)

fun platformWorkflowsDir(): Path {
    val os = System.getProperty("os.name", "").lowercase()
    return if (os.contains("win")) {
        val appData = System.getenv("APPDATA") ?: "${System.getProperty("user.home")}/AppData/Roaming"
        Paths.get(appData, "kimage-astro-process", "workflows")
    } else {
        val configHome = System.getenv("XDG_CONFIG_HOME") ?: "${System.getProperty("user.home")}/.config"
        Paths.get(configHome, "kimage-astro-process", "workflows")
    }
}

private val BUNDLED_WORKFLOW_NAMES = listOf(
    "mono-rgb",
    "osc-broadband",
    "osc-narrowband-ha-oiii",
    "osc-narrowband-ha-oiii-sii",
    "osc-small-object",
    "starless",
)

class WorkflowRegistry(val workflowsDir: Path = platformWorkflowsDir()) {

    private var seeded = false

    private fun ensureSeeded() {
        if (seeded) return
        seeded = true
        workflowsDir.createDirectories()
        var count = 0
        for (name in BUNDLED_WORKFLOW_NAMES) {
            val target = workflowsDir.resolve("$name.yaml")
            if (!target.exists()) {
                val text = loadBundledWorkflow(name) ?: continue
                target.writeText(text, Charsets.UTF_8)
                count++
            }
        }
        if (count > 0) {
            println("Installed $count workflow templates to $workflowsDir")
        }
    }

    fun list(): List<WorkflowEntry> {
        ensureSeeded()
        return workflowsDir.listDirectoryEntries("*.yaml")
            .sortedBy { it.nameWithoutExtension }
            .mapNotNull { path ->
                val name = path.nameWithoutExtension
                val description = extractDescription(path.readText(Charsets.UTF_8)) ?: return@mapNotNull null
                WorkflowEntry(name, description)
            }
    }

    fun load(name: String): String {
        ensureSeeded()
        val file = workflowsDir.resolve("$name.yaml")
        if (!file.exists()) throw WorkflowNotFoundException(name)
        return file.readText(Charsets.UTF_8)
    }

    companion object {
        fun loadFromClasspath(name: String): String =
            loadBundledWorkflow(name) ?: throw WorkflowNotFoundException(name)
    }
}

internal fun loadBundledWorkflow(name: String): String? =
    WorkflowRegistry::class.java
        .getResourceAsStream("/workflows/$name.yaml")
        ?.bufferedReader(Charsets.UTF_8)
        ?.readText()

private fun extractDescription(text: String): String? {
    val regex = Regex("""^description:\s*(.+)$""")
    for (line in text.lines()) {
        val match = regex.matchEntire(line.trim()) ?: continue
        val value = match.groupValues[1].trim()
            .removeSurrounding("\"")
            .removeSurrounding("'")
        return value.ifEmpty { null }
    }
    return null
}
