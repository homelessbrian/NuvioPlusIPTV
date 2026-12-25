package com.nuvio.tv.livetv.calendar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarHomeCardKeyTest {
    @Test
    fun removingACardOnOneProfileLeavesItOnAnother() {
        val removed = CalendarHomeFeed.cardKey(1, "tt1", 2, 3)
        assertTrue(removed in CalendarHomeFeed.cardKeys(1, "tt1", 2, 3))
        assertFalse(removed in CalendarHomeFeed.cardKeys(2, "tt1", 2, 3))
    }

    @Test
    fun cardsRemovedBeforeProfilesWereKeptStayRemoved() {
        assertTrue("tt1|2|3" in CalendarHomeFeed.cardKeys(2, "tt1", 2, 3))
        assertTrue("tt9|null|null" in CalendarHomeFeed.cardKeys(2, "tt9", null, null))
    }
}
