package com.nuvio.tv.livetv.thumbs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbRetryTest {
    @Test fun `a piece left while the video played is asked again once paused`() {
        assertFalse(seekThumbWanted(3, playing = true, made = 0, waiting = 1))
        assertTrue(seekThumbWanted(3, playing = false, made = 0, waiting = 1))
        assertFalse(seekThumbWanted(2, playing = false, made = 0, waiting = 1))
        assertFalse(seekThumbWanted(1, playing = false, made = 1, waiting = 0))
    }

    @Test fun `a video with no picture at all stops being read while it plays`() {
        assertTrue(seekThumbWanted(0, playing = true, made = 0, waiting = 7))
        assertFalse(seekThumbWanted(0, playing = true, made = 0, waiting = 8))
        assertTrue(seekThumbWanted(0, playing = true, made = 1, waiting = 8))
        assertTrue(seekThumbWanted(0, playing = false, made = 0, waiting = 8))
    }
}
