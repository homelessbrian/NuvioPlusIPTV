package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsReplayPrefetchTest {
    @Test fun abandonedHighlightDoesNotStartARequest() = runTest {
        val lookups = mutableListOf<String>()
        val prefetch = SportsReplayPrefetch(this, 600)
        prefetch.schedule("left") { lookups += "left" }
        advanceTimeBy(599)
        prefetch.cancelPending("left")
        advanceTimeBy(1_000)
        assertTrue(lookups.isEmpty())
    }

    @Test fun lateBlurAndDuplicateFocusDoNotRestartTheNewGame() = runTest {
        val lookups = mutableListOf<String>()
        val prefetch = SportsReplayPrefetch(this, 600)
        prefetch.schedule("earlier") { lookups += "earlier" }
        advanceTimeBy(100)
        prefetch.schedule("settled") { lookups += "settled" }
        advanceTimeBy(500)
        prefetch.cancelPending("earlier")
        prefetch.schedule("settled") { lookups += "duplicate" }
        advanceTimeBy(100)
        runCurrent()
        assertEquals(listOf("settled"), lookups)
    }

    @Test fun openingBeforeDwellLeavesTheRequestToTheForeground() = runTest {
        val lookups = mutableListOf<String>()
        val prefetch = SportsReplayPrefetch(this, 600)
        prefetch.schedule("game") { lookups += "prefetch" }
        advanceTimeBy(100)
        assertNull(prefetch.takeForOpen("game"))
        advanceTimeBy(1_000)
        assertTrue(lookups.isEmpty())
    }

    @Test fun openingAStartedLookupKeepsItsResults() = runTest {
        val finished = CompletableDeferred<Unit>()
        val prefetch = SportsReplayPrefetch(this, 600)
        prefetch.schedule("game") { finished.await() }
        advanceTimeBy(600)
        runCurrent()
        prefetch.cancelPending("game")
        val request = prefetch.takeForOpen("game")
        assertNotNull(request)
        assertTrue(checkNotNull(request).isActive)
        finished.complete(Unit)
        request.join()
        assertTrue(request.isCompleted)
    }
}
