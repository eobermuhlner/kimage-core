package ch.obermuhlner.kimage.astro.process

import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.nodes.MappingNode
import org.yaml.snakeyaml.nodes.ScalarNode
import java.io.File
import java.io.StringReader

data class SemanticVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<SemanticVersion> {
    override fun compareTo(other: SemanticVersion): Int =
        compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val PATTERN = Regex("""(\d{1,9})(?:\.(\d{1,9}))?(?:\.(\d{1,9}))?""")

        /** Parses `major[.minor[.patch]]`, returns `null` if [text] is not a version. */
        fun parse(text: String): SemanticVersion? {
            val (major, minor, patch) = PATTERN.matchEntire(text.trim())?.destructured ?: return null
            return SemanticVersion(major.toInt(), minor.ifEmpty { "0" }.toInt(), patch.ifEmpty { "0" }.toInt())
        }
    }
}

/** The [changes] of a [version], each telling the user what to do if a configuration is affected. */
data class VersionHistoryEntry(val version: SemanticVersion, val changes: List<String>)

class IncompatibleConfigException(message: String) : IllegalStateException(message)

internal fun parseVersionHistory(text: String): List<VersionHistoryEntry> =
    Yaml().load<List<Map<String, Any>>>(text).map { entry ->
        val version = entry["version"].toString()
        VersionHistoryEntry(
            SemanticVersion.parse(version) ?: error("Invalid version '$version' in the version history"),
            (entry["changes"] as List<*>).map { it.toString() },
        )
    }

private val bundledVersionHistory: List<VersionHistoryEntry> by lazy {
    parseVersionHistory(
        WorkflowRegistry::class.java.getResourceAsStream("/version-history.yaml")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
    )
}

/** All versions, the newest first. */
fun versionHistory(): List<VersionHistoryEntry> = bundledVersionHistory

/** The version of this program, which is also the version of the configuration it reads. */
fun currentVersion(): SemanticVersion = versionHistory().first().version

/** The version of configurations written before versions were checked. */
private val UNVERSIONED = SemanticVersion(1, 0, 0)

/**
 * Checks that the configuration [text] can be used by this program.
 *
 * Reads only the version, so that an old configuration is explained instead of failing with an unknown key.
 *
 * @throws IncompatibleConfigException if the major version is older or the configuration is newer than this program
 */
fun checkConfigVersion(text: String, name: String, history: List<VersionHistoryEntry> = versionHistory()) {
    val current = history.first().version
    // the scalar text is used because YAML would read 2.10 as the number 2.1
    val versionNode = (Yaml().compose(StringReader(text)) as? MappingNode)?.value
        ?.firstOrNull { (it.keyNode as? ScalarNode)?.value == "version" }
        ?.valueNode
    val version = if (versionNode == null) {
        UNVERSIONED
    } else {
        val versionText = (versionNode as? ScalarNode)?.value.orEmpty()
        SemanticVersion.parse(versionText) ?: throw IncompatibleConfigException(
            "$name has an invalid version '$versionText', expected a version like \"$current\"."
        )
    }

    if (version.major == current.major && version.minor <= current.minor) return

    if (version > current) {
        throw IncompatibleConfigException(
            "$name is for version $version, but this is kimage-astro-process $current. Upgrade kimage-astro-process to use it."
        )
    }

    val found = if (versionNode == null) "has no version (treated as $version)" else "is for version $version"
    val changes = history.filter { it.version > version }.joinToString("\n\n") { entry ->
        "${entry.version}\n" + entry.changes.joinToString("\n") { "  - ${it.trim()}" }
    }
    throw IncompatibleConfigException(
        "$name $found, which is not compatible with kimage-astro-process $current.\n\n" +
                "Changes since then:\n\n$changes\n\n" +
                "Review these changes, adapt $name if needed and then set\n\n  version: \"$current\""
    )
}

/** Loads a configuration after checking its version. */
fun loadProcessConfig(configFile: File): ProcessConfig {
    val text = configFile.readText(Charsets.UTF_8)
    checkConfigVersion(text, configFile.name)
    return Yaml().loadAs(text, ProcessConfig::class.java)
}
