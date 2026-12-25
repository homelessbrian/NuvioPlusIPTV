package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.sports.SportsPageQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where the highlight goes when the Sports item that had it is taken off the page. */
class SportsLostHighlightTest {
    // ---- the game page's Full table button

    @Test
    fun `the short table shows two teams above yours and two below, seven rows at least`() {
        assertEquals(6..13, shownTableRows(20, listOf(8, 11), full = false))
        assertEquals(0..6, shownTableRows(20, listOf(0, 1), full = false))
        assertEquals(0..19, shownTableRows(20, listOf(8, 11), full = true))
        assertEquals(0..19, shownTableRows(20, emptyList(), full = false))
    }

    @Test
    fun `opening the full table goes to the first row that was hidden below`() {
        // Rows 6..14 shown with the button under them, the button being item 15 of the page: row 0 becomes item 6.
        val reveal = fullTableReveal(buttonIndex = 15, groups = listOf(20 to 6..14), group = 0)
        assertEquals(TableReveal(group = 0, row = 15, itemIndex = 21), reveal)
    }

    @Test
    fun `a table cut only at the top goes to its last row`() {
        val reveal = fullTableReveal(buttonIndex = 15, groups = listOf(20 to 13..19), group = 0)
        assertEquals(TableReveal(group = 0, row = 19, itemIndex = 27), reveal)
    }

    @Test
    fun `groups above that open too push the row down`() {
        // The first group hides 3 of its 10 rows, and its own button goes.
        val alone = fullTableReveal(buttonIndex = 30, groups = listOf(10 to 0..9, 10 to 0..6), group = 1)
        val pushed = fullTableReveal(buttonIndex = 30, groups = listOf(10 to 0..6, 10 to 0..6), group = 1)
        assertEquals(alone.itemIndex + 3 - 1, pushed.itemIndex)
    }

    // ---- Pick Your Teams, Following

    private val following = FollowingKeys(
        teams = listOf("t1", "t2", "t3", "t4", "t5"),
        leagues = listOf("l1"),
        words = listOf("w1", "w2"),
    )

    @Test
    fun `unfollowing goes to the next one, or the one before at the end`() {
        assertEquals("t3", following.after("t2"))
        assertEquals("t4", following.after("t5"))
        assertEquals("w1", following.after("w2"))
    }

    @Test
    fun `the last of a kind goes on to the next kind, else back to the one before`() {
        assertEquals("w1", following.after("l1"))
        assertEquals("t5", following.copy(words = emptyList()).after("l1"))
        assertEquals("l1", FollowingKeys(listOf("t1"), listOf("l1"), emptyList()).after("t1"))
        assertNull(FollowingKeys(emptyList(), listOf("l1"), emptyList()).after("l1"))
    }

    @Test
    fun `its place in the list counts the headings and rows of four`() {
        assertEquals(1, following.itemIndexOf("t4", columns = 4))
        assertEquals(2, following.itemIndexOf("t5", columns = 4))
        assertEquals(4, following.itemIndexOf("l1", columns = 4))
        assertEquals(6, following.itemIndexOf("w2", columns = 4))
        assertEquals(1, following.copy(teams = emptyList()).itemIndexOf("l1", columns = 4))
        assertEquals(-1, following.itemIndexOf("gone", columns = 4))
    }

    // ---- All Events rows

    @Test
    fun `another day or league starts its rows afresh`() {
        val today = SportsPageQuery(0, "ALL", "FOOTBALL", null, null)
        val key = sectionRowKey("Upcoming", today)
        assertEquals(key, sectionRowKey("Upcoming", today.copy()))
        assertNotEquals(key, sectionRowKey("Finished", today))
        assertNotEquals(key, sectionRowKey("Upcoming", today.copy(day = 1)))
        assertNotEquals(key, sectionRowKey("Upcoming", today.copy(allSportPick = "HOCKEY")))
        assertNotEquals(key, sectionRowKey("Upcoming", today.copy(leaguePick = "soccer/eng.1")))
    }

    // ---- the UFC page

    @Test
    fun `the events row comes after what is on the page above it`() {
        assertEquals(4, ufcEventsIndex(hasHero = true, hasTrailers = true))
        assertEquals(1, ufcEventsIndex(hasHero = false, hasTrailers = false))
    }
}
