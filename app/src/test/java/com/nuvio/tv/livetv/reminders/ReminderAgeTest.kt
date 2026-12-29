package com.nuvio.tv.livetv.reminders

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderAgeTest {
    private val now = 1_800_000_000_000L

    @Test
    fun aReminderOnScreenIsLeftToItsOwnTwoMinutes() {
        assertFalse(ReminderAge.expired(now, now))
        assertFalse(ReminderAge.expired(now - ReminderAge.SHOW_MS, now))
    }

    @Test
    fun oneThatCameDueWhileTheAppWasLeftIsDroppedInsteadOfShownHoursLater() {
        assertTrue(ReminderAge.expired(now - 3 * 3_600_000L, now))
        assertTrue(ReminderAge.expired(now - ReminderAge.SHOW_MS - 31_000L, now))
    }

    @Test
    fun nothingDueNeverExpires() {
        assertFalse(ReminderAge.expired(0L, now))
    }
}
