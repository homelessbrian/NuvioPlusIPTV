package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsAlertAgeTest {
    private val now = 1_800_000_000_000L

    @Test
    fun aCopyFromTheLastFewChecksIsRecent() {
        assertTrue(SportsAlertAge.recent(now - 15_000L, now))
        assertTrue(SportsAlertAge.recent(now - SportsAlertAge.RECENT_MS, now))
    }

    @Test
    fun aCopySavedBeforeTheAppWasClosedOrLeftIsNot() {
        // Saved last night, read again this morning.
        assertFalse(SportsAlertAge.recent(now - 9 * 3_600_000L, now))
        assertFalse(SportsAlertAge.recent(now - SportsAlertAge.RECENT_MS - 1, now))
        // Never checked.
        assertFalse(SportsAlertAge.recent(0L, now))
    }

    @Test
    fun delayedAlertsStayQuietUntilTheOldChangeHasPassedThrough() {
        assertEquals(now + 60_000L, SportsAlertAge.quietUntil(now, 0L))
        assertEquals(now + 90_000L + 60_000L, SportsAlertAge.quietUntil(now, 90_000L))
    }
}
