package com.nuvio.tv.livetv.sports

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SportsClockTest {
    private val minute = 60_000L
    private val hour = 60 * minute
    // Mid-morning, so a few hours either way stays on the same day in any time zone.
    private val noon = Calendar.getInstance().apply {
        clear(); set(2026, Calendar.JUNE, 10, 10, 0, 0)
    }.timeInMillis
    private val game = SportsEvent("g", "nfl", noon + 5 * minute, true, GameState.PRE, "Game", null, null, null, null)

    private fun stamp(now: Long, event: SportsEvent = game) =
        SportsClock.pageStamp(listOf(event), listOf(event), emptyMap(), now)

    @Test fun `minutes between limits change nothing`() {
        assertEquals(stamp(noon), stamp(noon + 4 * minute))
    }

    @Test fun `passing the start time is a change`() {
        assertNotEquals(stamp(noon + 4 * minute), stamp(noon + 6 * minute))
    }

    @Test fun `a new day is a change`() {
        assertNotEquals(stamp(noon), stamp(noon + 24 * hour))
    }

    @Test fun `context cards change at kick-off and at the end only`() {
        val card = game.copy(endMs = noon + 65 * minute)
        fun at(now: Long) = SportsClock.contextStamp(listOf(card), now)
        assertEquals(at(noon), at(noon + 4 * minute))
        assertNotEquals(at(noon + 4 * minute), at(noon + 5 * minute))
        assertEquals(at(noon + 5 * minute), at(noon + 64 * minute))
        assertNotEquals(at(noon + 64 * minute), at(noon + 65 * minute))
    }
}
