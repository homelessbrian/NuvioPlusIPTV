package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SteadyPlaybackCounterTest {
    private val second = 1_000_000_000L

    @Test
    fun `a step back is ignored and the hardware clock carries on`() {
        val counter = SteadyPlaybackCounter(48_000, 0L)
        assertTrue(counter.offer(48_000, second))
        assertFalse(counter.offer(47_000, second + second / 10))
        assertEquals(48_000, counter.frames)

        counter.offerHardware(52_800, second + second / 10, second + second / 10)
        assertEquals(52_800, counter.frames)
    }

    @Test
    fun `an old hardware reading does not count`() {
        val counter = SteadyPlaybackCounter(48_000, 0L)
        counter.offerHardware(48_000, second, 2 * second)
        assertEquals(0, counter.frames)
    }

    @Test
    fun `it starts again from zero`() {
        val counter = SteadyPlaybackCounter(48_000, 0L)
        counter.offer(48_000, second)
        counter.restart(2 * second)
        assertEquals(0, counter.frames)
        assertTrue(counter.offer(4_800, 2 * second + second / 10))
    }
}
