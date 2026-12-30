package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.yaml.snakeyaml.Yaml
import java.io.File

class InputFramesTest {

    @TempDir
    lateinit var workDir: File

    private fun touch(vararg paths: String) {
        for (path in paths) {
            val file = workDir.resolve(path)
            file.parentFile.mkdirs()
            file.writeText("")
        }
    }

    private fun session(name: String, directory: String = name) = SessionConfig(name = name, directory = directory)

    private fun config(vararg sessions: SessionConfig, inputDirectory: String = ".") = ProcessConfig(
        format = FormatConfig(inputDirectory = inputDirectory),
        sessions = mutableListOf(*sessions),
    )

    private fun names(config: ProcessConfig) = findInputFrames(workDir, config).map { it.name }

    private fun message(vararg sessions: SessionConfig): String =
        assertThrows<IllegalStateException> { findInputFrames(workDir, config(*sessions)) }.message!!

    @Test
    fun `without sessions the frames keep their names`() {
        touch("b.fit", "a.fit", "c.fit.gz", "readme.txt", "night1/d.fit")

        val frames = findInputFrames(workDir, ProcessConfig())

        assertEquals(listOf("a", "b", "c"), frames.map { it.name })
        assertEquals(listOf(null, null, null), frames.map { it.session })
        assertEquals(listOf("a.fit", "b.fit", "c.fit.gz"), frames.map { it.file.name })
    }

    @Test
    fun `without sessions no frames are an empty list`() {
        assertEquals(emptyList<InputFrame>(), findInputFrames(workDir, ProcessConfig(format = FormatConfig(inputDirectory = "missing"))))
    }

    @Test
    fun `frames are in session order, then by name, and equal file names are kept apart`() {
        touch("one/light_0002.fit", "one/light_0001.fit", "two/light_0001.fit")

        val frames = findInputFrames(workDir, config(session("z", "one"), session("a", "two")))

        assertEquals(listOf("z_light_0001", "z_light_0002", "a_light_0001"), frames.map { it.name })
        assertEquals(listOf("z", "z", "a"), frames.map { it.session })
        assertEquals(listOf("one", "one", "two"), frames.map { it.file.parentFile.name })
    }

    @Test
    fun `the input directory is inside the session directory`() {
        touch("one/lights/a.fit", "one/stray.fit", "two/lights/b.fit")

        assertEquals(listOf("one_a", "two_b"), names(config(session("one"), session("two"), inputDirectory = "lights")))
    }

    @Test
    fun `relative, parent and absolute session directories work`() {
        touch("target/readme.txt", "target/one/a.fit", "two/b.fit", "three/c.fit")
        val config = config(session("one"), session("two", "../two"), session("three", workDir.resolve("three").absolutePath))

        val frames = findInputFrames(workDir.resolve("target"), config)

        assertEquals(listOf("one_a", "two_b", "three_c"), frames.map { it.name })
        assertTrue(frames.all { it.file.isFile })
    }

    @Test
    fun `an empty list of sessions is an error`() {
        assertTrue(message().contains("sessions"))
    }

    @Test
    fun `a missing directory names the session and the directory`() {
        touch("one/a.fit")

        val message = message(session("one"), session("two", "elsewhere"))

        assertTrue(message.contains("'two'") && message.contains(workDir.resolve("elsewhere").absolutePath), message)
        assertTrue(message(session("three", "")).contains("'three'"))
    }

    @Test
    fun `a directory without frames names the session and the directory`() {
        touch("one/a.fit", "two/b.txt")

        val message = message(session("one"), session("two"))

        assertTrue(message.contains("'two'") && message.contains(workDir.resolve("two").absolutePath) && message.contains("'fit'"), message)
    }

    @Test
    fun `names that are not valid in file names are errors`() {
        touch("one/a.fit")
        for (name in listOf("a/b", "a\\b", "a:b", "a*", "a?", "\"a", "<a", "a>", "a|b", "a\tb", " a", "a ")) {
            assertTrue(message(session(name, "one")).contains("'$name'"), name)
        }
        assertTrue(message(session("one"), session(" ", "one")).contains("number 2"))
    }

    @Test
    fun `duplicate names are errors, also if only the case differs`() {
        touch("one/a.fit", "two/b.fit")

        assertTrue(message(session("night", "one"), session("night", "two")).contains("'night'"))
        assertTrue(message(session("night", "one"), session("Night", "two")).contains("'Night'"))
    }

    @Test
    fun `prefixed names that are equal are an error`() {
        touch("one/b_c.fit", "two/c.fit")

        val message = message(session("a", "one"), session("a_b", "two"))

        assertTrue(message.contains("'a'") && message.contains("'a_b'") && message.contains("a_b_c"), message)
    }

    @Test
    fun `sessions are read from yaml and unset values come from the top level`() {
        val config = Yaml().loadAs(
            """
            calibrate:
              darkDirectory: "darks"
              blackLevel: 0.04
              pedestal: 0.02
            sessions:
              - name: 2026-12-01
                directory: 2026-12-01
              - name: "night2"
                directory: "../night2"
                calibrate:
                  flatDirectory: "none"
                  darkskip: true
                  vignette:
                    enabled: true
                    quadratic: -0.2
            """.trimIndent(),
            ProcessConfig::class.java,
        )

        val sessions = config.sessions!!
        assertEquals(listOf("2026-12-01", "night2"), sessions.map { it.name })
        assertEquals(config.calibrate, sessions[0].calibrate.applyTo(config.calibrate))
        assertEquals(
            config.calibrate.copy(flatDirectory = "none", darkskip = true, vignette = VignetteConfig(enabled = true, quadratic = -0.2)),
            sessions[1].calibrate.applyTo(config.calibrate),
        )
    }

    @Test
    fun `every calibration override is applied`() {
        val override = SessionCalibrateConfig(
            biasDirectory = "b", darkDirectory = "d", darkflatDirectory = "df", flatDirectory = "f",
            darkskip = true, darkScalingFactor = 0.5, blackLevel = 0.1, vignette = VignetteConfig(enabled = true),
        )
        val expected = CalibrateConfig(
            biasDirectory = "b", darkDirectory = "d", darkflatDirectory = "df", flatDirectory = "f",
            darkskip = true, darkScalingFactor = 0.5, blackLevel = 0.1, vignette = VignetteConfig(enabled = true),
        )
        assertEquals(expected, override.applyTo(CalibrateConfig()))
    }

    @Test
    fun `the reference frame is found by its name without extension, also if the name contains dots`() {
        touch("a/Light_60.0s_-10.3C_0001.fit", "b/Light_60.0s_-10.0C_0002.fit")
        val frames = findInputFrames(workDir, config(session("a"), session("b")))

        for (name in listOf("a_Light_60.0s_-10.3C_0001", "a_Light_60.0s_-10.3C_0001.fit", "Light_60.0s_-10.3C_0001", "Light_60.0s_-10.3C_0001.fit")) {
            assertEquals("a_Light_60.0s_-10.3C_0001", findReferenceFrame(frames, name).name, name)
        }
    }
}
