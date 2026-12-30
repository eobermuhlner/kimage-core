package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.File

class SmartInitFilenameTokensTest {

    @TempDir
    lateinit var directory: File

    private fun config(vararg fileNames: String, workflow: String = "osc-narrowband-ha-oiii"): ProcessConfig {
        fileNames.forEach { directory.resolve(it).writeText("") }
        val text = generateSmartConfigText(detectSmartInitConfig(directory), WorkflowRegistry.loadFromClasspath(workflow))
        return Yaml().loadAs(text, ProcessConfig::class.java)
    }

    private val baseNames = listOf("targetType", "targetName", "exposureTime", "binLevel", "camera", "iso", "dateTime", "temperature", "sequenceNumber")

    @Test
    fun `ASIAIR file names enable the filename tokens`() {
        val config = config("Light_NGC246_120.0s_Bin1_533MC_gain100_20241027-213647_-10.3C_0001.fit")

        assertEquals(true, config.format.filenameTokens.enabled)
        assertEquals(baseNames, config.format.filenameTokens.names)
        assertEquals("{targetName}_{date}_{stackedCount}x{exposureTime}_{iso}_{calibration}_{branchName}", config.output.outputName)
    }

    @Test
    fun `ASIAIR file names with rotation have a rotation token`() {
        val config = config(
            "Light_M 42_180.0s_Bin1_533MC_gain100_20261217-002810_144deg_-10.0C_0001.fit",
            "Light_M 42_180.0s_Bin1_533MC_gain100_20261217-003112_143deg_-10.0C_0002.fit",
        )

        assertEquals(true, config.format.filenameTokens.enabled)
        assertEquals(baseNames.toMutableList().apply { add(7, "rotation") }, config.format.filenameTokens.names)
    }

    @Test
    fun `other file names get an output name that needs no tokens`() {
        for (workflow in listOf("osc-narrowband-ha-oiii", "osc-broadband")) {
            val config = config("IMG_0001.fit", workflow = workflow)

            assertFalse(config.format.filenameTokens.enabled)
            val outputName = config.output.outputName
            for (token in baseNames) assertFalse(outputName.contains("{$token}"), outputName)
            assertEquals(true, outputName.startsWith("{firstInput}_{date}_{stackedCount}x_{calibration}"), outputName)
        }
    }
    @Test
    fun `every bundled workflow puts the date after the target name`() {
        for (workflow in listOf("mono-rgb", "osc-broadband", "osc-narrowband-ha-oiii", "osc-narrowband-ha-oiii-starnet", "osc-narrowband-ha-oiii-sii", "osc-narrowband-ha-oiii-sii-starnet", "osc-small-object", "starless")) {
            val outputName = config("Light_NGC246_120.0s_Bin1_533MC_gain100_20241027-213647_-10.3C_0001.fit", workflow = workflow).output.outputName
            assertEquals(true, outputName.startsWith("{targetName}_{date}_{stackedCount}x"), "$workflow: $outputName")
        }
    }
}
