package com.nuvio.tv.livetv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.launch
import org.junit.Test

class RoomyBoxTest {
    private fun mb(value: Long) = value shl 20

    @Test fun `a 4 GB box with a 384 MB app limit is roomy`() {
        assertTrue(RoomyBox.isRoomy(false, mb(3715), mb(384)))
    }

    @Test fun `a box sold with 3 GB is roomy`() {
        assertTrue(RoomyBox.isRoomy(false, mb(2850), mb(384)))
    }

    @Test fun `a 2 GB stick is not`() {
        assertFalse(RoomyBox.isRoomy(false, mb(1945), mb(384)))
    }

    @Test fun `Android's own low-memory mark wins`() {
        assertFalse(RoomyBox.isRoomy(true, mb(3715), mb(384)))
    }

    @Test fun `an app limit under 384 MB is not roomy`() {
        assertFalse(RoomyBox.isRoomy(false, mb(3715), mb(256)))
    }

    @Test fun `unknown memory is not roomy`() {
        assertFalse(RoomyBox.isRoomy(false, 0L, mb(384)))
    }

    @Test
    fun picturesDownloadAFewMoreAtOnceOnlyOnceHomeHasSettled() {
        assertEquals(32 to 16, RoomyBox.imageDownloads(lowTier = false, roomy = false, videoPlaying = false, homeSettled = false))
        assertEquals(2 to 2, RoomyBox.imageDownloads(lowTier = true, roomy = true, videoPlaying = false, homeSettled = false))
        assertEquals(6 to 6, RoomyBox.imageDownloads(lowTier = true, roomy = true, videoPlaying = false, homeSettled = true))
        assertEquals(2 to 2, RoomyBox.imageDownloads(lowTier = true, roomy = true, videoPlaying = true, homeSettled = true))
        assertEquals(2 to 2, RoomyBox.imageDownloads(lowTier = true, roomy = false, videoPlaying = false, homeSettled = true))
    }

    @Test
    fun theLimitMovesAsHomeSettlesAndVideoStarts() {
        val dispatcher = okhttp3.Dispatcher().apply { maxRequests = 2; maxRequestsPerHost = 2 }
        var settled = false
        var playing = false
        fun pace() = RoomyBox.paceImageDownloads(dispatcher, lowTier = true, roomy = true, videoPlaying = { playing }, homeSettled = { settled })
        pace()
        assertEquals(2, dispatcher.maxRequests)
        settled = true
        pace()
        assertEquals(6, dispatcher.maxRequests)
        assertEquals(6, dispatcher.maxRequestsPerHost)
        playing = true
        pace()
        assertEquals(2, dispatcher.maxRequests)
        assertEquals(2, dispatcher.maxRequestsPerHost)
    }

    @Test
    fun aLargeBoxKeepsItsOwnLimit() {
        val dispatcher = okhttp3.Dispatcher().apply { maxRequests = 32; maxRequestsPerHost = 16 }
        RoomyBox.paceImageDownloads(dispatcher, lowTier = false, roomy = true, videoPlaying = { false }, homeSettled = { true })
        assertEquals(32, dispatcher.maxRequests)
    }

    @Test
    fun aRoomyBoxGoesBackToTheSmallLimitsWhileVideoPlays() {
        assertFalse(RoomyBox.oneLeagueAtATime(smallMemory = true, roomy = true, videoPlaying = false))
        assertTrue(RoomyBox.oneLeagueAtATime(smallMemory = true, roomy = true, videoPlaying = true))
        assertTrue(RoomyBox.oneLeagueAtATime(smallMemory = true, roomy = false, videoPlaying = false))
        assertFalse(RoomyBox.oneLeagueAtATime(smallMemory = false, roomy = false, videoPlaying = true))
    }

    @Test
    fun moreAddonsAreAskedAtOnceOnARoomyBoxWhileNothingPlays() {
        assertEquals(6, RoomyBox.addonsAtOnce(roomy = true, videoPlaying = false))
        assertEquals(2, RoomyBox.addonsAtOnce(roomy = true, videoPlaying = true))
        assertEquals(2, RoomyBox.addonsAtOnce(roomy = false, videoPlaying = false))
        assertTrue(RoomyBox.addonSlots(lowTier = false) == null)
    }

    @Test
    fun addonSlotsFollowTheLimitAsItChanges() = kotlinx.coroutines.test.runTest {
        var limit = 2
        val slots = PacedSlots { limit }
        var started = 0
        val jobs = List(8) { launch { slots.acquire(); started++ } }
        testScheduler.runCurrent()
        assertEquals(2, started)
        limit = 6
        slots.release()
        testScheduler.runCurrent()
        assertEquals(7, started)
        limit = 2
        repeat(4) { slots.release() }
        testScheduler.runCurrent()
        assertEquals(7, started)
        repeat(1) { slots.release() }
        testScheduler.runCurrent()
        assertEquals(8, started)
        jobs.forEach { it.cancel() }
    }
}
