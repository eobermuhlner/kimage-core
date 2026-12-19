package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AstapPlateSolverTest {

    @TempDir
    lateinit var tempDir: File

    private fun valueOf(arguments: List<String>, flag: String): String? {
        val index = arguments.indexOf(flag)
        return if (index >= 0) arguments[index + 1] else null
    }

    @Test
    fun `search position is passed as RA in hours and south pole distance in degrees`() {
        val solver = AstapPlateSolver("astap_cli", tempDir)
        val arguments = solver.arguments(File("light.fit"), 83.82, -5.39, null)

        assertEquals("astap_cli", arguments.first())
        assertEquals(83.82 / 15.0, valueOf(arguments, "-ra")!!.toDouble(), 1e-9)
        assertEquals(-5.39 + 90.0, valueOf(arguments, "-spd")!!.toDouble(), 1e-9)
    }

    @Test
    fun `search radius and field of view are passed if known`() {
        val solver = AstapPlateSolver("astap_cli", tempDir, fieldOfView = 1.5)
        val arguments = solver.arguments(File("light.fit"), 83.82, -5.39, 10.0)

        assertEquals(10.0, valueOf(arguments, "-r")!!.toDouble(), 1e-9)
        assertEquals(1.5, valueOf(arguments, "-fov")!!.toDouble(), 1e-9)
    }

    @Test
    fun `no search position is passed without target coordinates`() {
        val solver = AstapPlateSolver("astap_cli", tempDir)
        val arguments = solver.arguments(File("light.fit"), null, null, null)

        assertNull(valueOf(arguments, "-ra"))
        assertNull(valueOf(arguments, "-spd"))
        assertNull(valueOf(arguments, "-fov"))
    }

    @Test
    fun `input file and output are absolute paths in the output directory`() {
        val solver = AstapPlateSolver("astap_cli", tempDir)
        val arguments = solver.arguments(File("light.fit"), null, null, null)

        assertEquals(File("light.fit").absolutePath, valueOf(arguments, "-f"))
        assertEquals(tempDir.resolve("reference").absolutePath, valueOf(arguments, "-o"))
        assertEquals(tempDir.resolve("reference.wcs"), solver.wcsFile)
    }

    @Test
    fun `failed solve does not return a stale WCS from a previous run`() {
        val solver = AstapPlateSolver("kimage-test-nonexistent-astap-executable", tempDir)
        solver.wcsFile.writeText("CRVAL1  = 10.0\nCRVAL2  = 20.0\n")
        val image = MatrixImage(4, 4, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols -> FloatMatrix(rows, cols) }

        val result = solver.solve(image, tempDir.resolve("light.fit"), 83.82, -5.39)

        assertNull(result)
        assertFalse(solver.wcsFile.exists())
    }
}
