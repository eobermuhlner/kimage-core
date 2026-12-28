package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.Resampling
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AlignResamplingConfigTest {

    @Test
    fun `AlignConfig resampling defaults to Lanczos3`() {
        assertEquals(Resampling.Lanczos3, AlignConfig().resampling)
    }

    @Test
    fun `AlignConfig resampling can be set`() {
        assertEquals(Resampling.Bilinear, AlignConfig(resampling = Resampling.Bilinear).resampling)
    }
}
