package ch.obermuhlner.kimage.astro.starremoval

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StarNetStarRemoverTest {

    @TempDir
    lateinit var dir: File

    private fun testImage(): Image = MatrixImage(
        FloatMatrix(8, 10) { row, col -> (row * 10 + col) / 100f },
        FloatMatrix(8, 10) { row, col -> (row + col) / 20f },
        FloatMatrix(8, 10) { _, _ -> 0.5f },
    )

    private fun fakeExecutable(): File = dir.resolve("bin").also { it.mkdirs() }.resolve("starnet++.exe").also { it.writeText("fake") }

    /** Pretends to be StarNet: the starless image is the input halved. */
    private class FakeStarNet(val exitCode: Int = 0, val writeOutput: Boolean = true) : CommandRunner {
        var command: List<String> = emptyList()
        var workingDirectory: File? = null

        override fun run(command: List<String>, workingDirectory: File?): CommandResult {
            this.command = command
            this.workingDirectory = workingDirectory
            if (writeOutput) {
                val input = ImageReader.read(File(command[1]))
                val starless = MatrixImage(input.width, input.height, *input.channels.map { it to input[it].copy().also { m -> m.applyEach { v -> v * 0.5 } } }.toTypedArray())
                ImageWriter.write(starless, File(command[2]))
            }
            return CommandResult(exitCode, "fake starnet output")
        }
    }

    @Test
    fun `removeStars calls starnet with input output and stride and returns the starless image`() {
        val exe = fakeExecutable()
        val runner = FakeStarNet()
        val remover = StarNetStarRemover(exe.absolutePath, 128, runner)
        val image = testImage()

        val starless = remover.removeStars(image)

        assertEquals(exe.absolutePath, runner.command[0])
        assertTrue(runner.command[1].endsWith(".tif"))
        assertTrue(runner.command[2].endsWith(".tif"))
        assertEquals("128", runner.command[3])
        assertEquals(image.width, starless.width)
        assertEquals(image.height, starless.height)
        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    assertEquals(image.getPixel(x, y, channel) * 0.5, starless.getPixel(x, y, channel), 0.001, "$channel $x,$y")
                }
            }
        }
    }

    @Test
    fun `removeStars runs starnet in the directory of the executable because it loads its weights from there`() {
        val exe = fakeExecutable()
        val runner = FakeStarNet()

        StarNetStarRemover(exe.absolutePath, 256, runner).removeStars(testImage())

        assertEquals(exe.parentFile.absoluteFile, runner.workingDirectory?.absoluteFile)
    }

    @Test
    fun `removeStars finds starnet on the path by default`() {
        val exe = fakeExecutable()
        val runner = FakeStarNet()

        StarNetStarRemover(runner = runner, pathEntries = listOf(dir.resolve("other"), exe.parentFile)).removeStars(testImage())

        assertEquals(exe.absolutePath, File(runner.command[0]).absolutePath)
    }

    @Test
    fun `removeStars fails with a helpful message if starnet is not on the path`() {
        val remover = StarNetStarRemover(runner = FakeStarNet(), pathEntries = listOf(dir))

        val e = assertThrows<IllegalStateException> { remover.removeStars(testImage()) }

        assertTrue(e.message!!.contains("starnet++"), e.message)
        assertTrue(e.message!!.contains("PATH"), e.message)
        assertTrue(e.message!!.contains("starnetExecutable"), e.message)
    }

    @Test
    fun `removeStars fails if starnet exits with an error and shows its output`() {
        val remover = StarNetStarRemover(fakeExecutable().absolutePath, 256, FakeStarNet(exitCode = 3, writeOutput = false))

        val e = assertThrows<IllegalStateException> { remover.removeStars(testImage()) }

        assertTrue(e.message!!.contains("3"), e.message)
        assertTrue(e.message!!.contains("fake starnet output"), e.message)
    }

    @Test
    fun `removeStars fails if starnet does not write the starless image`() {
        val remover = StarNetStarRemover(fakeExecutable().absolutePath, 256, FakeStarNet(writeOutput = false))

        val e = assertThrows<IllegalStateException> { remover.removeStars(testImage()) }

        assertTrue(e.message!!.contains("fake starnet output"), e.message)
    }

    /** Reports what it received and returns the input unchanged, as if there were no stars. */
    private class RecordingStarNet : CommandRunner {
        var receivedMedian = Double.NaN

        override fun run(command: List<String>, workingDirectory: File?): CommandResult {
            val input = ImageReader.read(File(command[1]))
            val values = input.channels.flatMap { channel ->
                (0 until input.height).flatMap { y -> (0 until input.width).map { x -> input.getPixel(x, y, channel) } }
            }.sorted()
            receivedMedian = values[values.size / 2]
            ImageWriter.write(input, File(command[2]))
            return CommandResult(0, "")
        }
    }

    private fun darkImage(): Image = MatrixImage(
        FloatMatrix(20, 20) { row, col -> 0.01f + (row * 20 + col) / 40000f },
        FloatMatrix(20, 20) { row, col -> 0.012f + (row * 20 + col) / 30000f },
        FloatMatrix(20, 20) { row, col -> 0.02f + (row * 20 + col) / 20000f },
    )

    @Test
    fun `removeStars with a stretch gives starnet a stretched image and returns a linear starless image`() {
        val runner = RecordingStarNet()
        val remover = StarNetStarRemover(fakeExecutable().absolutePath, 256, runner)
        val image = darkImage()

        val starless = remover.removeStars(image, stretchBackground = 0.25)

        assertEquals(0.25, runner.receivedMedian, 0.01)
        for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
            for (y in 0 until image.height) {
                for (x in 0 until image.width) {
                    assertEquals(image.getPixel(x, y, channel), starless.getPixel(x, y, channel), 0.0005, "$channel $x,$y")
                }
            }
        }
    }

    @Test
    fun `removeStars without a stretch gives starnet the image unchanged`() {
        val runner = RecordingStarNet()
        val remover = StarNetStarRemover(fakeExecutable().absolutePath, 256, runner)

        remover.removeStars(darkImage())

        assertEquals(0.0225, runner.receivedMedian, 0.01)
    }

    @Test
    fun `removeStars does not stretch an image that is already brighter than the target`() {
        val runner = RecordingStarNet()
        val remover = StarNetStarRemover(fakeExecutable().absolutePath, 256, runner)
        val bright = MatrixImage(FloatMatrix(10, 10) { _, _ -> 0.6f }, FloatMatrix(10, 10) { _, _ -> 0.6f }, FloatMatrix(10, 10) { _, _ -> 0.6f })

        remover.removeStars(bright, stretchBackground = 0.25)

        assertEquals(0.6, runner.receivedMedian, 0.001)
    }

    @Test
    fun `removeStars deletes its temporary files`() {
        val runner = FakeStarNet()

        StarNetStarRemover(fakeExecutable().absolutePath, 256, runner).removeStars(testImage())

        assertFalse(File(runner.command[1]).exists())
        assertFalse(File(runner.command[2]).exists())
    }
}
