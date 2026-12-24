package com.nuvio.tv.livetv.mui

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideTodayTest {
    private val monday = LocalDate.of(2026, 12, 21)
    private val tuesday = monday.plusDays(1)

    @Test fun `midnight leaves the page alone`() {
        val shown = GuideToday(monday, "news")
        assertEquals(monday, shown.on(monday, null, "news"))
        assertEquals(monday, shown.on(tuesday, null, "news"))
        // Also after Back to today, which follows the date itself.
        assertEquals(monday, shown.on(tuesday, tuesday, "news"))
    }

    @Test fun `another group opens on the new day`() {
        val shown = GuideToday(monday, "news")
        assertEquals(monday, shown.on(tuesday, null, "news"))
        assertEquals(tuesday, shown.on(tuesday, null, "sports"))
        assertEquals(tuesday, shown.on(tuesday, null, "sports"))
    }

    @Test fun `another day or Back to now takes the new date over`() {
        val shown = GuideToday(monday, "news")
        assertEquals(tuesday, shown.on(tuesday, tuesday.plusDays(2), "news"))
        val back = GuideToday(monday, "news")
        assertEquals(monday, back.on(tuesday, null, "news"))
        back.follow(tuesday)
        assertEquals(tuesday, back.on(tuesday, null, "news"))
    }
}
