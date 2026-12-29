package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class RecordingDayAndTimeTest {
    private val zone = TimeZone.getTimeZone("America/New_York")

    private fun at(year: Int, month: Int, day: Int, hour: Int): Long = Calendar.getInstance(zone).apply {
        clear(); set(year, month - 1, day, hour, 0, 0)
    }.timeInMillis

    @Test fun `tomorrow and yesterday hold across New Year`() {
        assertEquals(1L, dayOffset(at(2027, 1, 1, 20), now = at(2026, 12, 31, 9), zone = zone))
        assertEquals(-1L, dayOffset(at(2026, 12, 31, 23), now = at(2027, 1, 1, 0), zone = zone))
        assertEquals(3L, dayOffset(at(2027, 1, 2, 1), now = at(2026, 12, 30, 22), zone = zone))
        // After a leap year the old count was off by one more.
        assertEquals(1L, dayOffset(at(2029, 1, 1, 8), now = at(2028, 12, 31, 8), zone = zone))
    }

    @Test fun `days inside a year and across a clock change count as before`() {
        assertEquals(0L, dayOffset(at(2026, 6, 10, 23), now = at(2026, 6, 10, 0), zone = zone))
        assertEquals(1L, dayOffset(at(2026, 6, 11, 0), now = at(2026, 6, 10, 23), zone = zone))
        assertEquals(-6L, dayOffset(at(2026, 6, 4, 12), now = at(2026, 6, 10, 12), zone = zone))
        // Clocks go forward on 8 March 2026 and back on 1 November 2026 in New York.
        assertEquals(1L, dayOffset(at(2026, 3, 8, 12), now = at(2026, 3, 7, 23), zone = zone))
        assertEquals(2L, dayOffset(at(2026, 11, 2, 1), now = at(2026, 10, 31, 23), zone = zone))
    }

    @Test fun `the start time box takes back the time it opens with in each language`() {
        fun today(hour: Int, minute: Int): Date = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.time
        for (tag in listOf("en-US", "es", "nl", "tr", "ar", "ja", "zh", "de", "fr", "he", "pt-BR", "ko")) {
            val locale = Locale.forLanguageTag(tag)
            val format = SimpleDateFormat("h:mm a", locale)
            assertEquals(tag, 20 * 60 + 30, parseTime(format.format(today(20, 30)), locale))
            assertEquals(tag, 5, parseTime(format.format(today(0, 5)), locale))
            assertEquals(tag, 12 * 60, parseTime(format.format(today(12, 0)), locale))
        }
    }

    @Test fun `typed times still work`() {
        assertEquals(20 * 60 + 30, parseTime("8:30 PM", Locale.US))
        assertEquals(20 * 60 + 30, parseTime("8.30pm", Locale.US))
        assertEquals(20 * 60 + 30, parseTime("20:30", Locale.forLanguageTag("es")))
        assertEquals(20 * 60 + 30, parseTime("2030", Locale.forLanguageTag("tr")))
        assertEquals(20 * 60, parseTime("8pm", Locale.forLanguageTag("nl")))
        assertEquals(0, parseTime("12:00 am", Locale.US))
        assertNull(parseTime("25:00", Locale.US))
        assertNull(parseTime("8:75 pm", Locale.US))
        assertNull(parseTime("soon", Locale.US))
    }
}
