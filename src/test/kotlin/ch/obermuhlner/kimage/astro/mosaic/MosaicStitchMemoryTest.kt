package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.align.Resampling
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.TimeUnit

/** Stitches a canvas in a JVM with a small heap: possible only if the memory is bounded by the band and one panel. */
object MosaicStitchHeapMain {
    private const val panelWidth = 2000
    private const val panelHeight = 1600

    @JvmStatic
    fun main(args: Array<String>) {
        val scale = 0.0005
        fun wcs(ra: Double) = TanWcs(ra, 10.0, (panelWidth - 1) / 2.0, (panelHeight - 1) / 2.0, -scale, 0.0, 0.0, -scale)
        // two panels side by side that overlap by 500 pixels
        val panels = listOf(
            StitchPanel("a", panelWidth, panelHeight, wcs(10.0 + 0.0)) { image(1.0f) },
            StitchPanel("b", panelWidth, panelHeight, wcs(10.0 - 1500 * scale)) { image(3.0f) },
        )
        // the size check assumes 3 channels and a copy for the enhance stage, this test has one channel and stitches only
        val mosaic = stitchPanels(panels, Resampling.Bilinear, 1.0, availableMemory = Long.MAX_VALUE)
        val data = mosaic.image[Channel.Gray]
        val ok = mosaic.image.width > 3000 && data[800, 100] > 0.5 && data[800, mosaic.image.width - 100] > 0.5
        println("canvas ${mosaic.image.width} x ${mosaic.image.height} ok=$ok")
        if (!ok) System.exit(2)
    }

    private fun image(value: Float) = MatrixImage(panelWidth, panelHeight, Channel.Gray to FloatMatrix(panelHeight, panelWidth) { _, _ -> value })
}

class MosaicStitchMemoryTest {

    @Test
    fun `a mosaic is stitched with a small heap`() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val process = ProcessBuilder(
            java, "-Xmx90m", "-cp", System.getProperty("java.class.path"),
            "ch.obermuhlner.kimage.astro.mosaic.MosaicStitchHeapMain",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor(5, TimeUnit.MINUTES)
        assertEquals(0, process.exitValue(), output)
    }
}
