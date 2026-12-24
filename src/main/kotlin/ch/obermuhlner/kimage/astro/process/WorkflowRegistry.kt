package ch.obermuhlner.kimage.astro.process

import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest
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
    "osc-narrowband-ha-oiii-sii-starnet",
    "osc-narrowband-ha-oiii-starnet",
    "osc-small-object",
    "starless",
)

/** Records the hashes of installed templates, to recognise copies the user has not edited. */
private const val INSTALLED_RECORD = ".installed"

internal fun workflowHash(text: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(text.replace("\r\n", "\n").toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

internal fun previousWorkflowVersions(): Map<String, Set<String>> =
    WorkflowRegistry::class.java.getResourceAsStream("/workflow-history.txt")
        ?.bufferedReader(Charsets.UTF_8)
        ?.readLines()
        .orEmpty()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .groupBy({ it.substringBefore(' ') }, { it.substringAfter(' ') })
        .mapValues { it.value.toSet() }

class WorkflowRegistry(
    val workflowsDir: Path = platformWorkflowsDir(),
    private val previousVersions: Map<String, Set<String>> = previousWorkflowVersions(),
) {

    private var seeded = false

    private fun ensureSeeded() {
        if (seeded) return
        seeded = true
        workflowsDir.createDirectories()
        val recordFile = workflowsDir.resolve(INSTALLED_RECORD)
        val record = if (recordFile.exists()) {
            recordFile.readLines().associate { it.substringBefore(' ') to it.substringAfter(' ') }.toMutableMap()
        } else {
            mutableMapOf()
        }
        var installed = 0
        for (name in BUNDLED_WORKFLOW_NAMES) {
            val target = workflowsDir.resolve("$name.yaml")
            val text = loadBundledWorkflow(name) ?: continue
            val bundledHash = workflowHash(text)
            val installedHash = if (target.exists()) workflowHash(target.readText(Charsets.UTF_8)) else null

            val unedited = installedHash != null &&
                    (installedHash == record[name] || installedHash in previousVersions[name].orEmpty())
            if (installedHash == null || (installedHash != bundledHash && unedited)) {
                target.writeText(text, Charsets.UTF_8)
                record[name] = bundledHash
                if (installedHash == null) installed++ else println("Updated workflow template $target")
            } else if (installedHash == bundledHash) {
                record[name] = bundledHash
            } else if (record["$name/kept"] != bundledHash) {
                // mention once per new version
                record["$name/kept"] = bundledHash
                println("Kept your edited workflow template $target (delete it to get the current version)")
            }
        }
        recordFile.writeText(record.entries.joinToString("") { "${it.key} ${it.value}\n" })
        if (installed > 0) {
            println("Installed $installed workflow templates to $workflowsDir")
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
