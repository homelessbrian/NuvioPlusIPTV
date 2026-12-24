package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GuideOverlapTest {
    private val mb = 1024L * 1024

    private fun room(
        lowRamTier: Boolean = false, lowMemory: Boolean = false, available: Long = 900 * mb,
        heapUsed: Long = 100 * mb, playing: Boolean = false, cores: Int = 4,
    ) = GuideOverlap.hasRoom(lowRamTier, lowMemory, available, 200 * mb, heapUsed, 500 * mb, playing, cores)

    private fun shows(n: Int) = List(n) { EpgProgram(startMs = it.toLong(), stopMs = it + 1L, title = "Show $it") }

    @Test fun `a roomy idle device may overlap`() = assertTrue(room())

    @Test fun `anything short of room keeps one at a time`() {
        assertFalse(room(lowRamTier = true))
        assertFalse(room(lowMemory = true))
        assertFalse(room(available = 583 * mb))
        assertFalse(room(heapUsed = 300 * mb))
        assertFalse(room(playing = true))
        assertFalse(room(cores = 2))
    }

    @Test fun `overlapped batches arrive in order on the calling thread`() {
        val seen = ArrayList<String>()
        val caller = Thread.currentThread()
        var reader: Thread? = null
        val out = GuideOverlap.run(true, { emit ->
            reader = Thread.currentThread()
            repeat(200) { emit("c$it", shows(7)) }
            "done"
        }, { id, list ->
            assertSame(caller, Thread.currentThread())
            assertEquals(7, list.size)
            seen += id
        }, maxWaiting = 20)
        assertEquals("done", out.value)
        assertEquals(List(200) { "c$it" }, seen)
        assertNotEquals(caller, reader)
    }

    @Test fun `a run longer than the queue still passes`() {
        var count = 0
        GuideOverlap.run(true, { emit -> emit("a", shows(50)); emit("b", shows(50)) },
            { _, list -> count += list.size }, maxWaiting = 10)
        assertEquals(100, count)
    }

    @Test fun `one at a time stays on the calling thread`() {
        val caller = Thread.currentThread()
        GuideOverlap.run(false, { emit -> assertSame(caller, Thread.currentThread()); emit("a", shows(1)) },
            { _, _ -> assertSame(caller, Thread.currentThread()) })
    }

    @Test(timeout = 10_000) fun `a failed store stops the reader and reaches the caller`() {
        val full = IllegalStateException("disk full")
        var reader: Thread? = null
        try {
            GuideOverlap.run(true, { emit ->
                reader = Thread.currentThread()
                repeat(1_000) { emit("c$it", shows(5)) }
            }, { _, _ -> throw full }, maxWaiting = 10)
            fail("expected the store failure")
        } catch (e: IllegalStateException) {
            assertSame(full, e)
        }
        assertFalse(reader!!.isAlive)
    }

    @Test fun `a failed read reaches the caller after what was read is stored`() {
        val broken = IllegalArgumentException("bad file")
        var stored = 0
        try {
            GuideOverlap.run(true, { emit -> emit("a", shows(3)); throw broken }, { _, list -> stored += list.size })
            fail("expected the read failure")
        } catch (e: IllegalArgumentException) {
            assertSame(broken, e)
        }
        assertEquals(3, stored)
    }
}
