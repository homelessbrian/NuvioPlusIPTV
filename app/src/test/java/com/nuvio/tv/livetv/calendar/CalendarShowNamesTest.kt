package com.nuvio.tv.livetv.calendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Calendar's title and episode comparisons give the same answers with their patterns made once. */
class CalendarShowNamesTest {
    @Test
    fun `a guide title with extras is the same show`() {
        assertTrue(CalendarRepository.sameShow("Survivor S49E05", "Survivor"))
        assertTrue(CalendarRepository.sameShow("Survivor 49x05 Finale Night", "Survivor"))
        assertTrue(CalendarRepository.sameShow("New: Survivor", "Survivor"))
        assertTrue(CalendarRepository.sameShow("Survivor (2025)", "Survivor"))
        assertTrue(CalendarRepository.sameShow("Survivor [HD]", "Survivor"))
        assertTrue(CalendarRepository.sameShow("Survivor - Season Finale", "Survivor"))
        assertTrue(CalendarRepository.sameShow("Survivor: Island of Fire", "Survivor"))
        assertTrue(CalendarRepository.sameShow("The Voice", "Voice"))
    }

    @Test
    fun `another show is not the same show`() {
        assertFalse(CalendarRepository.sameShow("Chicago Fire", "Chicago Med"))
        assertFalse(CalendarRepository.sameShow("", "Survivor"))
    }

    @Test
    fun `a show name too short to compare never matches`() {
        assertFalse(CalendarRepository.sameShow("X", "X"))
        assertFalse(CalendarRepository.sameShow("Survivor", ""))
    }

    @Test
    fun `a name worked out once gives the same answer as the two titles`() {
        val titles = listOf("Survivor S49E05", "New: Survivor", "Chicago Fire", "Survivor Australia", "The Survivor (2025)", "")
        for (show in listOf("Survivor", "The Survivor", "Chicago Fire", "X", "")) {
            val name = CalendarRepository.showName(show)
            for (title in titles) {
                assertEquals("$title / $show", CalendarRepository.sameShow(title, show), CalendarRepository.sameShowName(title, name))
            }
        }
    }

    @Test
    fun `episode fields are read as before`() {
        assertEquals("s28e5", CalendarRepository.epKey("S28E05"))
        assertEquals("s28e5", CalendarRepository.epKey("s28 e5"))
        assertEquals("s29e5", CalendarRepository.epKey("28.4."))
        assertEquals("s28e5", CalendarRepository.epKey("28x5"))
        assertNull(CalendarRepository.epKey(null))
        assertNull(CalendarRepository.epKey("  "))
    }

    @Test
    fun `years ids and search words are read as before`() {
        assertEquals(2019, CalendarRepository.yearOf("Aired 2019-05-01"))
        assertNull(CalendarRepository.yearOf("Season 3"))
        assertNull(CalendarRepository.yearOf(null))
        assertTrue(CalendarRepository.idLike("tt1234567"))
        assertTrue(CalendarRepository.idLike("tmdb:5"))
        assertTrue(CalendarRepository.idLike(" "))
        assertFalse(CalendarRepository.idLike("Lost"))
        assertFalse(CalendarRepository.idLike("tt1234567 Lost"))
        assertEquals("Survivor", CalendarRepository.searchWord("Survivor (US): Island of Fire"))
        assertEquals("americanhorrorstory", CalendarRepository.guideName("American Horror Story: Delicate"))
    }
}
