package com.nuvio.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BurstDetectorTest {
    @Test
    fun `single presses are not a burst, held and quick ones are`() {
        val keys = BurstDetector()
        assertFalse(keys.press(horizontal = true, time = 1_000, repeat = 0))
        assertTrue(keys.press(horizontal = true, time = 1_100, repeat = 0))
        assertFalse(keys.press(horizontal = false, time = 1_150, repeat = 0))
        assertFalse(keys.press(horizontal = false, time = 1_600, repeat = 0))
        assertTrue(keys.press(horizontal = false, time = 2_500, repeat = 1))
    }
}
