package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.Standing
import org.junit.Assert.assertEquals
import org.junit.Test

class MuiCardFaceTest {
    private fun event(title: String, subtitle: String? = null, bouts: List<String> = emptyList(), state: GameState = GameState.PRE) =
        SportsEvent("e", "mma/ufc", 0, true, state, title, subtitle, null, null, null, standings = bouts.map { Standing("", it, null) })

    @Test
    fun aDesignNobodyPickedIsSplit() {
        for (saved in listOf(null, "", "gradient", "ghost", "studio", "split")) assertEquals(CardStyle.SPLIT, CardStyle.of(saved))
        for (style in CardStyle.offered) assertEquals(style, CardStyle.of(style.id))
    }

    @Test
    fun aFightCardNamesTheFighters() {
        assertEquals("Silva vs. Reyes" to "UFC 330", fightWords(event("UFC 330: Silva vs. Reyes"), false))
        assertEquals("A. Silva v B. Reyes" to "Fight Night", fightWords(event("Fight Night", bouts = listOf("A. Silva v B. Reyes")), false))
        assertEquals("Boxing" to null, fightWords(event("Boxing", "Main card"), false))
    }

    @Test
    fun hiddenScoresDoNotTellWhoWonTheFight() {
        val done = event("Fight Night", bouts = listOf("Reyes def. Silva"), state = GameState.POST)
        val other = event("Fight Night", bouts = listOf("Silva def. Reyes"), state = GameState.POST)
        assertEquals(fightWords(done, true), fightWords(other, true))
        assertEquals("Reyes def. Silva", fightWords(done, false).first)
    }

    @Test
    fun aCardHasRoomForOneName() {
        assertEquals("Larson", surname("Kyle Larson"))
        assertEquals("Truex", surname("Martin Truex Jr."))
        assertEquals("JS", initialsOf("J. Sinner"))
    }
}
