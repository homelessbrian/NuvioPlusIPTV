package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hide Scores: a status or a video's own name must not say how the game went. */
class SportsHideScoresTest {
    private fun event(league: String, state: GameState, status: String?, code: String? = null) =
        SportsEvent("e", league, 0L, true, state, "Game", null, status, null, null, statusCode = code)

    @Test
    fun aCricketStatusSaysTheResult() {
        assertTrue(statusTellsScore(event("cricket/8048", GameState.POST, "Australia won by 5 wickets")))
        assertTrue(statusTellsScore(event("cricket/8048", GameState.LIVE, "India need 45 runs")))
    }

    @Test
    fun extraTimeAndPenaltiesSayTheGameWasLevel() {
        for (status in listOf("Final/OT", "Final/10", "FT-Pens", "AET", "F/OT")) {
            assertTrue(status, statusTellsScore(event("football/nfl", GameState.POST, status)))
        }
    }

    @Test
    fun aClockAndPlainEndingsCanStay() {
        assertFalse(statusTellsScore(event("football/nfl", GameState.LIVE, "3rd · 4:12")))
        assertFalse(statusTellsScore(event("football/nfl", GameState.POST, "Final", code = "final")))
        assertFalse(statusTellsScore(event("cricket/8048", GameState.POST, "Final", code = "final")))
        assertFalse(statusTellsScore(event("football/nfl", GameState.POST, "Abandoned")))
        assertFalse(statusTellsScore(event("cricket/8048", GameState.LIVE, null)))
    }

    @Test
    fun aGameThatWasCalledOffKeepsItsStatus() {
        assertFalse(statusTellsScore(event("cricket/8048", GameState.OFF, "Cancelled")))
    }

    @Test
    fun aVideosNameIsHeldBackUnlessItComesBeforeTheGame() {
        assertTrue(SportsHighlights.nameHidden(SportsHighlights.ClipKind.HIGHLIGHTS, hideScores = true))
        assertTrue(SportsHighlights.nameHidden(SportsHighlights.ClipKind.RECAP, hideScores = true))
        assertTrue(SportsHighlights.nameHidden(SportsHighlights.ClipKind.PRESSER, hideScores = true))
        assertFalse(SportsHighlights.nameHidden(SportsHighlights.ClipKind.PROMO, hideScores = true))
        assertFalse(SportsHighlights.nameHidden(SportsHighlights.ClipKind.HIGHLIGHTS, hideScores = false))
    }
}
