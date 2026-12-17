package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.*
import org.junit.Test

class PlaybackMemoryTest {
    @Test fun constrainedTierAndRealPressureAreIndependent() {
        val gib = 1L shl 30
        assertTrue(PlaybackMemory.constrained(true, false, 4 * gib, gib, 100))
        assertTrue(PlaybackMemory.constrained(false, false, 1669L shl 20, gib, 100))
        assertTrue(PlaybackMemory.constrained(false, true, 0, 0, 0))
        assertTrue(PlaybackMemory.constrained(false, false, 8 * gib, 100, 100))
        assertFalse(PlaybackMemory.constrained(false, false, 8 * gib, gib, 100))
        assertFalse(PlaybackMemory.constrained(false, false, 0, 0, 0))
    }

    @Test fun largeProjectionUnlinksBothOwnersAndRejectsLateWorkAcrossCycles() {
        val pairs = GuideNowNext()
        val ranges = GuideRangeCache(64, 6000)
        val keys = List(8229) { "source-${it % 5}/$it" }
        val shows = keys.associateWith { listOf(EpgProgram(0, 10, it), EpgProgram(10, 20, it)) }
        repeat(5) {
            pairs.record(keys, shows, 0)
            val stale = pairs.request(keys, 5)
            ranges.record(keys.take(40), 0, 20)
            val projection = pairs.programs()
            assertEquals(8229, projection.size)
            pairs.clear()
            val retained = ranges.releaseForPlayback(projection, emptyMap())
            assertTrue(retained.isEmpty())
            assertTrue(ranges.channels().isEmpty())
            val restored = pairs.request(keys.take(40), 10)
            pairs.record(stale, shows)
            assertTrue(pairs.programs().isEmpty())
            pairs.record(restored, shows.mapValues { it.value.drop(1) })
            assertEquals(40, pairs.programs().size)
            assertEquals(8189, pairs.due(keys, 11).size)
            assertEquals(keys, pairs.due(keys, 20))
        }
    }

    @Test fun pinsRetainOnlyOverlappingShowsWithoutClaimingCompleteCoverage() {
        val ranges = GuideRangeCache()
        val shows = listOf(EpgProgram(0, 10, "past"), EpgProgram(10, 20, "now"), EpgProgram(20, 30, "next"))
        ranges.record(listOf("a", "b"), 0, 30)
        val kept = ranges.releaseForPlayback(mapOf("a" to shows, "b" to shows),
            mapOf("a" to listOf(GuideRangeCache.Window(10, 20))))
        assertEquals(mapOf("a" to listOf(shows[1])), kept)
        assertFalse(ranges.covers("a", 0, 30))
        assertFalse(ranges.covers("b", 0, 30))
    }
}
