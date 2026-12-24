package com.nuvio.tv.youtube

import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeVolumeTest {
    @Test fun `quieter choices only lower the player`() {
        assertEquals(1f, nuTubePlayerVolume(0), 0.001f)
        assertEquals(0.501f, nuTubePlayerVolume(-6), 0.001f)
        assertEquals(0, nuTubeBoostMillibels(-6))
    }

    @Test fun `louder choices add gain on top of full volume`() {
        assertEquals(1f, nuTubePlayerVolume(6), 0.001f)
        assertEquals(300, nuTubeBoostMillibels(3))
        assertEquals(600, nuTubeBoostMillibels(6))
    }
}
