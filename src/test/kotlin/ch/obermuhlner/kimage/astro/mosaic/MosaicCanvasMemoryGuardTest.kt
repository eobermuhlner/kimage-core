package ch.obermuhlner.kimage.astro.mosaic

import ch.obermuhlner.kimage.astro.process.BranchConfig
import ch.obermuhlner.kimage.astro.process.EnhanceConfig
import ch.obermuhlner.kimage.astro.process.EnhanceStepConfig
import ch.obermuhlner.kimage.astro.process.SigmoidConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** The size check of the canvas counts the copies of the image that the enhance steps hold, not only the stitched result. */
class MosaicCanvasMemoryGuardTest {

    private val canvas = MosaicCanvas(10000, 12000, TanWcs(150.0, 30.0, 5000.0, 6000.0, -0.001, 0.0, 0.0, -0.001), 3.6, emptyMap())
    private val gigabyte = 1024L * 1024 * 1024

    private fun exposure() = EnhanceStepConfig(sigmoid = SigmoidConfig(), addToHighDynamicRange = true)

    @Test
    fun `a canvas that fits with two copies is refused with more copies`() {
        // 120 Mpixel: 25 bytes per pixel with two copies (3 GB), 97 bytes with eight copies (11.6 GB)
        checkCanvasFits(canvas, 8 * gigabyte)

        val e = assertThrows<IllegalArgumentException> { checkCanvasFits(canvas, 8 * gigabyte, copies = 8) }
        assertTrue("mosaic.outputScale" in e.message!!, e.message)
        assertTrue("8 copies" in e.message!!, e.message)
    }

    @Test
    fun `the high dynamic range exposures of the enhance steps are copies of the image`() {
        val none = EnhanceConfig(steps = mutableListOf(EnhanceStepConfig(sigmoid = SigmoidConfig())))
        val six = EnhanceConfig(steps = MutableList(6) { exposure() })
        val nested = EnhanceConfig(
            steps = mutableListOf(exposure()),
            branches = mutableListOf(BranchConfig("a", steps = MutableList(3) { exposure() }), BranchConfig("b", steps = MutableList(5) { exposure() })),
        )

        assertEquals(2, imageCopiesOfEnhance(none))
        assertEquals(2 + 6, imageCopiesOfEnhance(six))
        // the branches run one after the other: the largest one counts, plus the exposures of the common steps
        assertEquals(2 + 1 + 5, imageCopiesOfEnhance(nested))
    }

    @Test
    fun `the mask and the exposures of a high dynamic range chain are counted together`() {
        val chain = EnhanceConfig(steps = MutableList(8) { exposure() })
        val copies = imageCopiesOfEnhance(chain)

        assertEquals(10, copies)
        // 120 Mpixel: 10 copies need about 15 GB, the mask and the fill about 2.4 GB more
        val e = assertThrows<IllegalArgumentException> { checkCanvasFits(canvas, 18 * gigabyte, copies = copies) }
        assertTrue("mosaic.outputScale" in e.message!!, e.message)
        checkCanvasFits(canvas, 24 * gigabyte, copies = copies)
    }

    @Test
    fun `the mask and the fill of the enhance stage are counted`() {
        // 120 Mpixel with two copies: 3 GB for the images, the mask and the fill need about 20 bytes per pixel more
        checkCanvasFits(canvas, 8 * gigabyte)
        val e = assertThrows<IllegalArgumentException> { checkCanvasFits(canvas, 5 * gigabyte) }
        assertTrue("mosaic.outputScale" in e.message!!, e.message)
    }
}
