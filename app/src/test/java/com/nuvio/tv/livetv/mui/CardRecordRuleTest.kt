package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.TeamInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** When a card and the banner over them show the teams' records. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CardRecordRuleTest {

    private fun records(leagueId: String, state: GameState, hideScores: Boolean = false): List<String?> {
        fun side(name: String, record: String, home: Boolean) = Side(
            TeamInfo(leagueId, name, name, name, "", null, null, null, null), if (state == GameState.PRE) null else "1", record, false, home,
        )
        val sides = listOf(side("Penguins", "15-21-3", false), side("Senators", "24-11-5", true))
        val ev = SportsEvent("e", leagueId, 0, true, state, "game", null, null, sides[0], sides[1])
        return faceFacts(RuntimeEnvironment.getApplication(), ev, SportsCatalog.league(leagueId), sides, hideScores).names.map { it.record }
    }

    private val both = listOf("15-21-3", "24-11-5")
    private val none = listOf<String?>(null, null)

    @Test
    fun beforeAndDuringAGameTheRecordsShow() {
        assertEquals(both, records("hockey/nhl", GameState.PRE))
        assertEquals(both, records("hockey/nhl", GameState.LIVE))
        assertEquals(both, records("hockey/nhl", GameState.LIVE, hideScores = true))
    }

    @Test
    fun afterAGameOnlyFootballShowsThem() {
        assertEquals(none, records("hockey/nhl", GameState.POST))
        assertEquals(both, records("football/nfl", GameState.POST))
        assertEquals(none, records("football/nfl", GameState.LIVE, hideScores = true))
    }
}
