package ch.obermuhlner.kimage.astro.platesolve

import ch.obermuhlner.kimage.astro.annotate.PixelTransform
import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.astro.annotate.transformPixels
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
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

    // Two ASTAP solutions of the same frame (3008 x 3008 pixels, Markarians Chain): from the original FITS file
    // and from a TIFF written by kimage. ASTAP counts pixels from 1 and flips the rows of TIFF images (y up),
    // but reads FITS rows in file order, which is the order that kimage uses.
    private val fitsSolution = mapOf(
        "CRPIX1" to "1504.5", "CRPIX2" to "1504.5", "CRVAL1" to "187.0018640996", "CRVAL2" to "13.21774883804",
        "CD1_1" to "5.083455620265E-004", "CD1_2" to "2.900587583767E-004",
        "CD2_1" to "-2.901629011981E-004", "CD2_2" to "5.083672090134E-004",
        "CDELT1" to "5.853287278647E-004", "CDELT2" to "5.852959102122E-004",
        "CROTA1" to "-29.71766117529", "CROTA2" to "-29.70775677626",
    )
    private val tiffSolution = mapOf(
        "CRPIX1" to "1504.5", "CRPIX2" to "1504.5", "CRVAL1" to "187.0015636038", "CRVAL2" to "13.21720394511",
        "CD1_1" to "5.083519060706E-004", "CD1_2" to "-2.900707579328E-004",
        "CD2_1" to "-2.901481619336E-004", "CD2_2" to "-5.084105594919E-004",
        "CDELT1" to "5.853287278647E-004", "CDELT2" to "5.852959102122E-004",
        "CROTA1" to "150.2", "CROTA2" to "150.3",
    )

    @Test
    fun `solution of a TIFF is converted to the pixel frame of the image`() {
        val fromTiff = WCSConverter(tiffSolution.transformPixels(astapTiffPixelTransform(3008)))
        // FITS: x = x_astap - 1, y = y_astap - 1
        val fromFits = WCSConverter(fitsSolution.transformPixels(PixelTransform(1.0, 0.0, -1.0, 0.0, 1.0, -1.0)))

        for ((x, y) in listOf(100.0 to 100.0, 1503.5 to 1503.5, 2800.0 to 300.0, 500.0 to 2900.0)) {
            val (ra, dec) = fromFits.convertXYToRADecTan(x, y)
            val (tx, ty) = fromTiff.convertRADecToXYOrNull(ra, dec)!!
            assertEquals(x, tx, 0.5, "x of $x,$y")
            assertEquals(y, ty, 0.5, "y of $x,$y")
        }
    }

    @Test
    fun `ASTAP is given a TIFF of the image and the solution is converted to the pixel frame`() {
        val image = MatrixImage(30, 20, listOf(Channel.Red, Channel.Green, Channel.Blue)) { _, rows, cols -> FloatMatrix(rows, cols) }
        var solvedFile: File? = null
        var solvedFileExisted = false
        val runner = { arguments: List<String> ->
            solvedFile = File(arguments[arguments.indexOf("-f") + 1])
            solvedFileExisted = solvedFile!!.exists()
            tempDir.resolve("reference.wcs").writeText(
                tiffSolution.entries.joinToString("\n") { "${it.key.padEnd(8)}= ${if (it.key == "CRPIX2") "5.5" else it.value}" } + "\n"
            )
            ""
        }
        val solver = AstapPlateSolver("astap_cli", tempDir, null, runner)

        val result = solver.solve(image, tempDir.resolve("light.fit"), null, null)!!

        assertEquals("tif", solvedFile!!.extension)
        assertTrue(solvedFileExisted, "the TIFF must exist when ASTAP runs")
        assertTrue(solvedFile!!.absolutePath != tempDir.resolve("light.fit").absolutePath)
        assertEquals(1503.5, result.getValue("CRPIX1").toDouble(), 1e-9)
        assertEquals((20 - 1) - 5.5, result.getValue("CRPIX2").toDouble(), 1e-9)
    }
}
