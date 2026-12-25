package com.nuvio.tv.livetv.player

import org.junit.Assert.*
import org.junit.Test

class Mpeg2HistoryTest {
    private val history = Mpeg2History(42, 1000L, 8)

    @Test fun matchesOnlyNearSubsequentExitOfSameProcess() {
        assertTrue(history.matches(42, 1000L))
        assertTrue(history.matches(42, 121000L))
        assertFalse(history.matches(42, 121001L))
        assertFalse(history.matches(42, 999L))
        assertFalse(history.matches(43, 1001L))
        assertFalse(Mpeg2History(-1, 0, -1).matches(-1, 1001L))
    }

    @Test fun bootCountChangesAreNotTreatedAsCrashEvidence() {
        assertEquals("same boot", history.bootNote(8))
        assertEquals("device rebooted since snapshot", history.bootNote(9))
        assertEquals("boot count unknown", history.bootNote(-1))
        assertEquals("boot count unknown", history.bootNote(7))
        assertEquals("boot count unknown", history.copy(boot = -1).bootNote(9))
    }

    @Test fun preservesPriorAttemptAcrossAutomaticPlaybackOnRestart() {
        val saved = mapOf("session" to "a", "last" to "first", "lastPid" to 42,
            "lastTime" to 1000L, "lastBoot" to 8)
        val prior = "MPEG-2 prior run: first · same boot"
        assertEquals(listOf(prior), mpeg2ReportLines(saved, "b") { it.bootNote(8) })
        val resumed = mapOf("session" to "b", "last" to "second", "previous" to "first",
            "previousPid" to 42, "previousTime" to 1000L, "previousBoot" to 8)
        assertEquals(listOf("MPEG-2 current: second", prior), mpeg2ReportLines(resumed, "b") {
            assertEquals(history, it)
            it.bootNote(8)
        })
    }

    @Test fun noExitLookupForEmptyOrCurrentOnlyReports() {
        assertTrue(mpeg2ReportLines(emptyMap<String, Any>(), "a") { error("unexpected lookup") }.isEmpty())
        val saved = mapOf("session" to "a", "last" to "first")
        assertEquals(listOf("MPEG-2 current: first"), mpeg2ReportLines(saved, "a") { error("unexpected lookup") })
    }
}
