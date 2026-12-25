package com.nuvio.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestDetectorTest {
    @Test
    fun `only a press after a rest wakes the graphics chip`() {
        val rest = RestDetector(350)
        assertTrue("the very first press", rest.press(1_000))
        assertFalse("held or quick presses keep it awake", rest.press(1_050))
        assertFalse(rest.press(1_399))
        assertTrue(rest.press(1_749))
    }
}
