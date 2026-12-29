package com.nuvio.tv.livetv.sports

import org.junit.After
import org.junit.Assert.assertEquals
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

    @Test fun watchingMutesBothTeamsAndFinalRegardlessOfFollowsOrPopupSwitch() {
        val game = event("watched")
        for (enabled in listOf(true, false)) {
            SportsLive.watchGame(game.id, goalPopups = enabled).use {
                SportsLive.alert(SportsAlert(game, home, league))
                SportsLive.alert(SportsAlert(game, away, league))
                SportsLive.alert(SportsAlert(game, home, league, final = true))
                assertNull(SportsLive.alerts.value)
            }
        }
    }

    @Test fun selectedGameSurvivesMissingCardAndBackupButNotAnUnrelatedChannel() {
        val selected = SportsWatchLaunch.SingleSelection("primary", "game")
        val backup = selected.copy(channelKey = "backup")
        assertEquals("game", SportsPlaybackPolicy.watchedEventId("primary", null, selected))
        assertEquals("game", SportsPlaybackPolicy.watchedEventId("backup", null, backup))
        assertNull(SportsPlaybackPolicy.watchedEventId("other", null, backup))
        assertNull(SportsPlaybackPolicy.watchedEventId(null, "game", selected))
        assertEquals("next", SportsPlaybackPolicy.watchedEventId("primary", "next", selected))
        assertEquals("guide", SportsPlaybackPolicy.watchedEventId("guide-channel", "guide", null))
    }

    @Test fun guideCardCanDisappearBeforeFinalScoreArrives() {
        val lastGame = SportsPlaybackPolicy.watchedEventId("channel", "game", null)
        val watched = SportsPlaybackPolicy.watchedEventId("channel", null, null, lastGame)
        SportsLive.watchGame(watched).use {
            SportsLive.alert(SportsAlert(event("game"), home, league, final = true))
            assertNull(SportsLive.alerts.value)
        }
        assertEquals("next", SportsPlaybackPolicy.watchedEventId("channel", "next", null, lastGame))
        assertNull(SportsPlaybackPolicy.watchedEventId(null, null, null, lastGame))
    }

    @Test fun switchOnlyControlsOtherScoreChangesDuringLiveTv() {
        val score = SportsAlert(event("other"), home, league)
        val final = SportsAlert(event("other"), home, league, final = true)
        SportsLive.watchGame("watched", goalPopups = true).use {
            SportsLive.alert(score)
            assertSame(score, SportsLive.alerts.value)
            SportsLive.alert(score.copy(team = away))
            SportsLive.alert(final)
        }
        SportsLive.watchGame("watched", goalPopups = false).use {
            assertSame(final, SportsLive.alerts.value)
            SportsLive.done(final)
            SportsLive.alert(score)
            assertNull(SportsLive.alerts.value)
        }
        SportsLive.alert(score)
        assertSame(score, SportsLive.alerts.value)
    }

    @Test fun switchingGamesRestoresAlertsForTheOneYouLeft() {
        val first = SportsAlert(event("first"), home, league)
        val second = SportsAlert(event("second"), away, league)
        val oldPlayer = SportsLive.watchGame(first.event.id)
        SportsLive.alert(second)
        SportsLive.watchGame(second.event.id).use {
            oldPlayer.close()
            assertNull(SportsLive.alerts.value)
            SportsLive.alert(second)
            SportsLive.alert(first)
            assertSame(first, SportsLive.alerts.value)
        }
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

    @Test fun followingEveryGameOfALeagueCoversBothTeamsAfterAReload() {
        // Follow every game pins the league; an old "leagues" entry is turned into a pin when read.
        for (saved in listOf(SportsFollows(pins = listOf(league.id)), SportsFollows(leagues = setOf(league.id)))) {
            val follows = SportsFollows.fromJson(saved.toJson())
            assertTrue(follows.alertsFor(league.id, home.id, leagues = true))
            assertTrue(follows.alertsFor(league.id, away.id, leagues = true))
            assertFalse(follows.alertsFor("football/nfl", home.id, leagues = true))
        }
        assertFalse(SportsFollows().alertsFor(league.id, home.id, leagues = true))
    }

    @Test fun aFollowedLeagueIsQuietUntilItsAlertsAreTurnedOn() {
        val epl = SportsCatalog.league("soccer/eng.1")!!
        val follows = SportsFollows(pins = listOf(epl.id), teams = listOf(FollowedTeam(epl.id, "1", "Team", "TM", null, null)))
        assertTrue(follows.alertsFor(epl.id, "1", leagues = false))
        assertTrue(follows.everyScoreAlertsFor(epl, "1", leagues = false))
        assertFalse(follows.alertsFor(epl.id, "2", leagues = false))
        assertFalse(follows.everyScoreAlertsFor(epl, "2", leagues = false))
        assertTrue(follows.everyScoreAlertsFor(epl, "2", leagues = true))
        assertFalse(SportsSettings().leagueAlerts)
        assertFalse(SportsSettings.fromJson("{\"scoringAlerts\":true}").leagueAlerts)
        assertTrue(SportsSettings.fromJson(SportsSettings(leagueAlerts = true).toJson()).leagueAlerts)
    }

    @Test fun aBasketballLeagueFollowedWholeOnlySendsFinalScores() {
        val nba = SportsCatalog.league("basketball/nba")!!
        val nfl = SportsCatalog.league("football/nfl")!!
        val whole = SportsFollows(pins = listOf(nba.id, nfl.id))
        assertTrue(whole.alertsFor(nba.id, "1", leagues = true))
        assertFalse(whole.everyScoreAlertsFor(nba, "1", leagues = true))
        assertTrue(whole.everyScoreAlertsFor(nfl, "1", leagues = true))
        val team = whole.copy(teams = listOf(FollowedTeam(nba.id, "1", "Team", "TM", null, null)))
        assertTrue(team.everyScoreAlertsFor(nba, "1", leagues = true))
        assertFalse(team.everyScoreAlertsFor(nba, "2", leagues = true))
    }

    @Test fun onlyHighScoringSportsAreFinalScoresOnly() {
        assertEquals(
            setOf(Sport.BASKETBALL, Sport.HANDBALL, Sport.NETBALL, Sport.AUSSIE_RULES),
            Sport.entries.filter { it.leagueAlertsFinalOnly }.toSet()
        )
    }

    private fun event(id: String) = SportsEvent(
        id, league.id, 1_800_000_000_000L, true, GameState.LIVE, "Home vs Away", null, null,
        away = Side(away, "0", record = null, winner = false, home = false),
        home = Side(home, "1", record = null, winner = false, home = true)
    )
}
