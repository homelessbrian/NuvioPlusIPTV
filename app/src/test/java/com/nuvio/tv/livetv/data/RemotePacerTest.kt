package com.nuvio.tv.livetv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RemotePacerTest {
    private var now = 1_000L
    private var browsing = true
    private val rests = ArrayList<Long>()
    private val pacer = BackgroundWork.RemotePacer({ browsing }, { now }, { rests += it; now += it })

    @Test
    fun `rests only after a stretch of work while someone is browsing`() {
        pacer.step()
        now += BackgroundWork.RemotePacer.WORK_MS - 1
        pacer.step()
        assertEquals(0, rests.size)
        now += 1
        pacer.step()
        assertEquals(listOf(BackgroundWork.RemotePacer.REST_MS), rests)
        // The rest itself is not counted as work.
        pacer.step()
        assertEquals(1, rests.size)
    }

    @Test
    fun `never rests when the remote is down`() {
        browsing = false
        repeat(10) { pacer.step(); now += 100 }
        assertEquals(0, rests.size)
    }
}
