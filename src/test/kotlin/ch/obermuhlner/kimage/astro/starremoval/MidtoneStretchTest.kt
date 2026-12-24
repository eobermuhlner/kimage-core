package ch.obermuhlner.kimage.astro.starremoval

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MidtoneStretchTest {

    @Test
    fun `mtf keeps black and white and maps the midtones to one half`() {
        for (m in listOf(0.05, 0.3, 0.5, 0.8)) {
            assertEquals(0.0, MidtoneStretch.mtf(0.0, m), 1e-12)
            assertEquals(1.0, MidtoneStretch.mtf(1.0, m), 1e-12)
            assertEquals(0.5, MidtoneStretch.mtf(m, m), 1e-12)
        }
    }

    @Test
    fun `mtf with midtones 0_5 is the identity`() {
        for (x in listOf(0.0, 0.1, 0.5, 0.9, 1.0)) {
            assertEquals(x, MidtoneStretch.mtf(x, 0.5), 1e-12)
        }
    }

    @Test
    fun `mtf is inverted by the complementary midtones`() {
        val m = 0.07
        for (x in listOf(0.0, 0.001, 0.02, 0.3, 0.77, 1.0)) {
            val stretched = MidtoneStretch.mtf(x, m)
            assertEquals(x, MidtoneStretch.mtf(stretched, 1.0 - m), 1e-12)
        }
    }

    @Test
    fun `midtonesFor maps the given value to the target`() {
        for ((x, target) in listOf(0.01 to 0.25, 0.1 to 0.25, 0.002 to 0.4)) {
            val m = MidtoneStretch.midtonesFor(x, target)
            assertEquals(target, MidtoneStretch.mtf(x, m), 1e-9, "x=$x target=$target")
        }
    }

    @Test
    fun `midtonesFor does not fail for a black median`() {
        val m = MidtoneStretch.midtonesFor(0.0, 0.25)
        assertEquals(true, m > 0.0 && m < 0.5, "m=$m")
    }
}
