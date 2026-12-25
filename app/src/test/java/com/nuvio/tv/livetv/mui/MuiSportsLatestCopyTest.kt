package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class MuiSportsLatestCopyTest {
    private fun ev(state: GameState) = SportsEvent("a", "basketball/nba", 0L, true, state, "g", null, null, null, null)

    @Test
    fun anOpenGameFollowsTheLists() {
        val opened = ev(GameState.PRE)
        val live = ev(GameState.LIVE)
        assertEquals(live, latestCopy(opened, listOf(live), emptyList()))
        assertEquals(live, latestCopy(opened, emptyList(), listOf(live)))
        assertEquals(opened, latestCopy(opened, emptyList(), emptyList()))
    }
}
