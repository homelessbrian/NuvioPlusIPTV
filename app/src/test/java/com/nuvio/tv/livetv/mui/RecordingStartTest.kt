package com.nuvio.tv.livetv.mui

import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingStartTest {
    private val usual = TimeZone.getDefault()

    @After fun restore() = TimeZone.setDefault(usual)

    @Test fun `the day is counted by the calendar when the clocks change`() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        // Saturday 11:30 PM; the clocks go forward that night, so 24 hours on is already Monday.
        val now = Calendar.getInstance().apply { clear(); set(2026, Calendar.MARCH, 7, 23, 30) }.timeInMillis
        val start = Calendar.getInstance().apply { timeInMillis = recordingStartMs(now, 1, 20 * 60) }
        assertEquals(8, start.get(Calendar.DAY_OF_MONTH))
        assertEquals(20, start.get(Calendar.HOUR_OF_DAY))
    }
}
