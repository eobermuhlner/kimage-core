package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.WildcardType

/**
 * Detects changed configuration keys, types, enum values and defaults that were not declared as a new version.
 *
 * The snapshot starts with the version it was written for. It is rewritten when the version changes (or if it is
 * missing) and must be committed together with the change.
 */
class ConfigSchemaTest {

    private val snapshot = File("src/test/resources/config-schema.txt")

    @Test
    fun `configuration changes need a new version in the version history`() {
        val header = "version ${currentVersion()}"
        val current = listOf(header) + describeSchema(ProcessConfig::class.java)
        val recorded = if (snapshot.exists()) snapshot.readLines() else emptyList()
        if (recorded.firstOrNull() != header) {
            snapshot.parentFile.mkdirs()
            snapshot.writeText(current.joinToString("\n", postfix = "\n"))
            return
        }
        if (recorded != current) {
            fail<Unit>(
                "The configuration changed without a new version.\n" +
                        (recorded - current.toSet()).joinToString("") { "- $it\n" } +
                        (current - recorded.toSet()).joinToString("") { "+ $it\n" } +
                        "Add a new version to src/main/resources/version-history.yaml (see 'Versioning' in CLAUDE.md).\n" +
                        "Only if this version is new and not committed yet: delete $snapshot and run the test again."
            )
        }
    }

    @Test
    fun `the schema contains nested keys with their defaults`() {
        val schema = describeSchema(ProcessConfig::class.java)
        for (line in listOf(
            "ProcessConfig.quick: boolean = false",
            "SigmoidConfig.midpoint: double = 0.5",
            "MarkerConfig.size: int = 100",
            "enum MergeMethod: Hdr, Screen, Add",
        )) {
            assertTrue(line in schema, "$line missing in\n${schema.joinToString("\n")}")
        }
    }

    private fun describeSchema(root: Class<*>): List<String> {
        val seen = mutableSetOf<Class<*>>()
        val lines = mutableListOf<String>()

        fun visit(type: Type) {
            when (type) {
                is ParameterizedType -> type.actualTypeArguments.forEach { visit(it) }
                is WildcardType -> type.upperBounds.forEach { visit(it) }
                is Class<*> -> {
                    if (!type.name.startsWith("ch.obermuhlner.") || !seen.add(type)) return
                    if (type.isEnum) {
                        lines.add("enum ${type.simpleName}: ${type.enumConstants.joinToString { (it as Enum<*>).name }}")
                        return
                    }
                    val defaults = type.getDeclaredConstructor().newInstance()
                    for (field in type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }) {
                        field.isAccessible = true
                        val typeName = field.genericType.typeName.replace(Regex("""\b(\w+\.)+"""), "")
                        val default = "${field.get(defaults)}".replace("\n", "\\n")
                        lines.add("${type.simpleName}.${field.name}: $typeName = $default")
                        visit(field.genericType)
                    }
                }
            }
        }
        visit(root)
        return lines.sorted()
    }
}
