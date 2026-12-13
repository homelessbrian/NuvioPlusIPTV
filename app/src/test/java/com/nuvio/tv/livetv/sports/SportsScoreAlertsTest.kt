package com.nuvio.tv.livetv.sports

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsScoreAlertsTest {
    private val league = requireNotNull(SportsCatalog.league("soccer/eng.1"))
    private val home = TeamInfo(league.id, "home", "Home", "Home", "HOM", null, null, null, null)
    private val away = TeamInfo(league.id, "away", "Away", "Away", "AWA", null, null, null, null)

    @After fun clearAlerts() {
        while (true) SportsLive.done(SportsLive.alerts.value ?: break)
    }

    @Test fun aFollowedTeamOnEitherSideMutesTheCurrentGamePopup() {
        val settings = SportsSettings(goalPopups = true, hideScores = false)
        val game = event("on-screen")
        for (team in listOf(home, away)) {
            val follows = SportsFollows(teams = listOf(FollowedTeam(league.id, team.id, team.name, team.abbr, null, null)))
            assertFalse(SportsPlaybackPolicy.showGoalPopup(settings, follows, game))
        }
        assertTrue(SportsPlaybackPolicy.showGoalPopup(settings, SportsFollows(), game))
        assertFalse(SportsPlaybackPolicy.showGoalPopup(settings.copy(hideScores = true), SportsFollows(), game))
        assertFalse(SportsPlaybackPolicy.showGoalPopup(settings.copy(goalPopups = false), SportsFollows(), game))
    }

    @Test fun tuningIntoAGameRemovesItsVisibleAndQueuedAlerts() {
        val current = event("on-screen")
        val other = SportsAlert(event("other"), home, league)
        SportsLive.alert(SportsAlert(current, home, league))
        SportsLive.alert(SportsAlert(current, away, league, final = true))
        SportsLive.alert(other)

        SportsLive.watchGame(current.id).use {
            assertSame(other, SportsLive.alerts.value)
            SportsLive.alert(SportsAlert(current, home, league))
            SportsLive.done(other)
            assertNull(SportsLive.alerts.value)
        }

        val afterLeaving = SportsAlert(current, home, league)
        SportsLive.alert(afterLeaving)
        assertSame(afterLeaving, SportsLive.alerts.value)
    }

    @Test fun closingAnOldPlayerKeepsTheCurrentPlayersAlertSuppression() {
        val current = event("on-screen")
        val oldPlayer = SportsLive.watchGame(current.id)
        SportsLive.watchGame(current.id).use {
            oldPlayer.close()
            SportsLive.alert(SportsAlert(current, home, league))
            assertNull(SportsLive.alerts.value)
        }
    }

    private fun event(id: String) = SportsEvent(
        id, league.id, 1_800_000_000_000L, true, GameState.LIVE, "Home vs Away", null, null,
        away = Side(away, "0", record = null, winner = false, home = false),
        home = Side(home, "1", record = null, winner = false, home = true)
    )
}
