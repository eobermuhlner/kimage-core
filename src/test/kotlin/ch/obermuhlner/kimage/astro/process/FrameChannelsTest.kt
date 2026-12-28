package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FrameChannelsTest {
    @Test
    fun `a mosaic frame that is debayered counts three channels`() {
        assertEquals(3, channelsInFlight(readChannels = 1, debayerEnabled = true))
    }

    @Test
    fun `a mosaic frame that is not debayered keeps its channels`() {
        assertEquals(1, channelsInFlight(readChannels = 1, debayerEnabled = false))
    }

    @Test
    fun `a colour frame keeps its channels even with debayer enabled`() {
        assertEquals(3, channelsInFlight(readChannels = 3, debayerEnabled = true))
        assertEquals(4, channelsInFlight(readChannels = 4, debayerEnabled = true))
    }
}
