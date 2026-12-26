package com.nuvio.tv.livetv.thumbs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.CountDownLatch

class SeekThumbReadWithinTest {
    @Test fun `an answer in time is passed on, also when there is nothing to show`() {
        assertEquals("picture", readWithin(5_000) { "picture" }?.value)
        assertNull(readWithin<String>(5_000) { null }!!.value)
        assertNull(readWithin<String>(5_000) { error("the reader broke") }!!.value)
    }

    @Test fun `a reader that hangs is left behind`() {
        val stuck = CountDownLatch(1)
        try {
            assertNull(readWithin(100) { stuck.await(); "late" })
        } finally {
            stuck.countDown()
        }
    }
}
