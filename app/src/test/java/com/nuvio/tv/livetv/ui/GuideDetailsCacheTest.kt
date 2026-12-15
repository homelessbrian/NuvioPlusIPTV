package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.EpgProgram
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class GuideDetailsCacheTest {
    private val show = EpgProgram(7_200_000L, 9_000_000L, "Evening news")
    private val first = GuideDetailsVersion(1, 0)

    @Test fun sameSlotSameTitleGetsNewDescriptionAfterRefresh() = runTest {
        var reads = 0
        val cache = GuideDetailsCache { _, _ -> show.copy(description = "Revision ${++reads}") }
        val original = cache.get("a", show, first)
        assertEquals("Revision 1", original.description)
        assertSame(original, cache.get("a", show, first))
        assertEquals("Revision 2", cache.get("a", show, first.copy(generation = 2)).description)
        assertEquals(2, reads)
    }

    @Test fun oldPrefetchFinishingAfterRefreshCannotPoisonTheNewSlot() = runTest {
        val pending = CompletableDeferred<EpgProgram>()
        var reads = 0
        val cache = GuideDetailsCache { _, _ -> if (++reads == 1) pending.await() else show.copy(description = "New") }
        val old = async(start = CoroutineStart.UNDISPATCHED) { cache.get("a", show, first) }
        val next = first.copy(generation = 2)
        val current = cache.get("a", show, next)
        pending.complete(show.copy(description = "Old"))
        assertEquals("Old", old.await().description)
        assertEquals("New", current.description)
        assertSame(current, cache.get("a", show, next))
        assertEquals(2, reads)
    }

    @Test fun aTimeOffsetChangeReadsTheCorrectSourceSlotAndKeepsDisplayTime() = runTest {
        val cache = GuideDetailsCache { _, start -> show.copy(description = start.toString()) }
        assertEquals("7200000", cache.get("a", show, first).description)
        val shifted = cache.get("a", show, first.copy(offsetMinutes = 60))
        assertEquals("3600000", shifted.description)
        assertEquals(show.startMs, shifted.startMs)
    }
}
