package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.test.assertEquals

class GuideOverlapTest {
    private val mb = 1024L * 1024

    private fun room(
        lowRamDevice: Boolean = false, lowMemory: Boolean = false, total: Long = 3800 * mb, available: Long = 1200 * mb,
        heapUsed: Long = 40 * mb, heapMax: Long = 512 * mb, playing: Boolean = false, cores: Int = 4,
    ) = GuideOverlap.hasRoom(lowRamDevice, lowMemory, total, available, 200 * mb, heapUsed, heapMax, playing, cores)

    private fun shows(n: Int) = List(n) { EpgProgram(startMs = it.toLong(), stopMs = it + 1L, title = "Show $it") }

    @Test fun aSecondReaderGivesWayToTheScreenWithoutBeingStarved() {
        assertEquals(4, GuideOverlap.helperPriority(0))
        assertEquals(9, GuideOverlap.helperPriority(7))
        assertEquals(10, GuideOverlap.helperPriority(10))
        assertEquals(2, GuideOverlap.helperPriority(-2))
    }

    @Test fun `a box with a 384 MB app limit and plenty free may overlap`() =
        assertTrue(room(heapMax = 384 * mb, cores = 8))

    @Test fun `a 2 GB box with a 512 MB app limit may overlap`() =
        assertTrue(room(total = 1900 * mb, available = 900 * mb, heapUsed = 29 * mb))

    @Test fun `a 1 GB box keeps one at a time even when it looks free`() {
        assertFalse(room(total = 950 * mb, available = 700 * mb, heapMax = 512 * mb))
        assertFalse(room(total = 950 * mb, available = 400 * mb, heapMax = 256 * mb))
    }

    @Test fun `anything short of room keeps one at a time`() {
        assertFalse(room(lowRamDevice = true))
        assertFalse(room(lowMemory = true))
        assertFalse(room(available = 583 * mb))
        assertFalse(room(heapUsed = 193 * mb, heapMax = 384 * mb))
        assertFalse(room(heapMax = 192 * mb))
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

    @Test(timeout = 10_000) fun `once a channel plays the reader waits for each batch to be stored`() {
        val stored = java.util.concurrent.atomic.AtomicInteger()
        GuideOverlap.run(true, { emit ->
            repeat(50) {
                emit("c$it", shows(3))
                assertEquals(it + 1, stored.get())
            }
        }, { _, _ -> Thread.sleep(1); stored.incrementAndGet() }, mayReadAhead = { false })
        assertEquals(50, stored.get())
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
