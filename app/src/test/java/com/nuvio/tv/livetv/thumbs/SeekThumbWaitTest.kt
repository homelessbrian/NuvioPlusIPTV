package com.nuvio.tv.livetv.thumbs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbWaitTest {
    @Test
    fun aSlowFirstPictureIsSaidAndNotedOnce() {
        val wait = SeekThumbWait()
        assertEquals(SeekThumbs.MSG_MAKING, wait.message)
        assertTrue(wait.slow())
        assertEquals(SeekThumbs.MSG_SLOW, wait.message)
        assertFalse(wait.slow())
        assertEquals(SeekThumbs.MSG_SLOW, wait.message)
    }

    @Test
    fun aPictureThatArrivesLatePutsThingsBack() {
        val wait = SeekThumbWait()
        wait.slow()
        wait.picture()
        assertEquals(SeekThumbs.MSG_MAKING, wait.message)
    }

    @Test
    fun blackPicturesStillLeaveJustTheTime() {
        val wait = SeekThumbWait()
        wait.nothingInSight()
        assertFalse(wait.slow())
        assertEquals(SeekThumbs.MSG_NONE, wait.message)

        val later = SeekThumbWait()
        later.slow()
        later.nothingInSight()
        assertEquals(SeekThumbs.MSG_NONE, later.message)
    }
}
