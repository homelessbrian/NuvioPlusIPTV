package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsSwitchesTest {
    private val start = 1_800_000_000_000L

    private fun ev(id: String, startMs: Long = start, state: GameState = GameState.PRE) = SportsEvent(
        id, "basketball/nba", startMs, true, state, "g", null, null, null, null
    )

    @Test
    fun aLaterReminderDoesNotReplaceAnEarlierSwitch() {
        var pending = SportsSwitches.add(emptyList(), ev("eight") to "a")
        pending = SportsSwitches.add(pending, ev("tenPast", start + 10 * 60_000L) to "b")
        assertEquals(listOf("eight", "tenPast"), pending.map { it.first.id })
        pending = SportsSwitches.add(pending, ev("alsoEight") to "c")
        assertEquals(listOf("tenPast", "alsoEight"), pending.map { it.first.id })
    }

    @Test
    fun postponedFinishedAndLongStartedGamesAreLeftAlone() {
        assertTrue(SportsSwitches.stillOn(ev("a"), start - 60_000L))
        assertTrue(SportsSwitches.stillOn(ev("a", state = GameState.LIVE), start + 60_000L))
        assertFalse(SportsSwitches.stillOn(ev("a", state = GameState.OFF), start - 60_000L))
        assertFalse(SportsSwitches.stillOn(ev("a", state = GameState.POST), start))
        assertFalse(SportsSwitches.stillOn(ev("a"), start + 30 * 60_000L))
    }
}
