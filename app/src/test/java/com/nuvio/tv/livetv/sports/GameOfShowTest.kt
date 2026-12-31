package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameOfShowTest {
    private val start = 1_800_000_000_000L
    private val min = 60_000L

    private fun team(name: String, city: String, league: String = "basketball/nba") =
        Side(TeamInfo(league, name, name, "$city $name", name.take(3).uppercase(), city, null, null, null), null, null, winner = false, home = false)

    private fun game(id: String, away: Side, home: Side, at: Long = start, league: String = "basketball/nba", state: GameState = GameState.PRE) =
        SportsEvent(id, league, at, hasTime = true, state = state, title = "", subtitle = null, status = null, away = away, home = home)

    private val heat = game("heat", team("Heat", "Miami"), team("Mavericks", "Dallas"))
    private val bulls = game("bulls", team("Bulls", "Chicago"), team("Knicks", "New York"))
    private val stars = game("stars", team("Panthers", "Florida", "hockey/nhl"), team("Stars", "Dallas", "hockey/nhl"), league = "hockey/nhl")

    private fun show(title: String, about: String? = null, from: Long = start, minutes: Long = 150) =
        EpgProgram(from, from + minutes * min, title, description = about)

    private fun on(channel: String, score: Int = 90) = ChannelMatch(
        LiveChannel(channel, "s", "s", channel, null, null, null, "g", "g", 1, ""), score, MatchReason.ChannelName, null, null, false
    )

    private fun find(p: EpgProgram, channel: String = "nbc", matches: Map<String, List<ChannelMatch>> = emptyMap(), live: Map<String, SportsEvent> = emptyMap(), now: Long = start) =
        GameOfShow.find(channel, p, listOf(heat, bulls, stars), matches, live, now)?.id

    @Test fun `the description names the teams`() =
        assertEquals("heat", find(show("NBA Basketball", "The Mavericks host the Heat in an interconference game.")))

    @Test fun `cities are enough when the listing names the league`() =
        assertEquals("heat", find(show("NBA Basketball: Miami at Dallas")))

    @Test fun `a city alone says nothing without the league`() = assertNull(find(show("Basketball: Miami at Dallas")))

    @Test fun `the channel found for a game counts when the title could be it`() {
        val matches = mapOf("bulls" to listOf(on("nbc")))
        assertEquals("bulls", find(show("NBA Basketball"), matches = matches))
        assertNull(find(show("The Voice"), matches = matches))
        assertNull(find(show("NBA Basketball"), matches = mapOf("bulls" to listOf(on("nbc", score = 50)))))
    }

    @Test fun `the teams named win over the channels other game`() =
        assertEquals("heat", find(show("NBA Basketball", "Heat at Mavericks"), matches = mapOf("bulls" to listOf(on("nbc")), "heat" to listOf(on("nbc")))))

    @Test fun `two possible games show no card`() =
        assertNull(find(show("NBA Basketball"), matches = mapOf("bulls" to listOf(on("nbc")), "heat" to listOf(on("nbc")))))

    @Test fun `the show before the game and a replay the next day are not it`() {
        assertNull(find(show("NBA Countdown", "Heat at Mavericks preview", from = start - 30 * min, minutes = 30)))
        assertNull(find(show("NBA Basketball", "Heat at Mavericks", from = start + 24 * 60 * min)))
    }

    @Test fun `news that mentions both teams is not a game`() =
        assertNull(find(show("Evening News", "The Mavericks and the Heat meet downtown tonight.")))

    @Test fun `the game on now is taken at once`() =
        assertEquals("bulls", find(show("NBA Basketball"), live = mapOf("nbc" to bulls), now = start + 60 * min))
}
