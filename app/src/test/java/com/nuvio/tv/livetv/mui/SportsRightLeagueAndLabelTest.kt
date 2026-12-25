package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.recordChoices
import com.nuvio.tv.livetv.sports.scoreText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsRightLeagueAndLabelTest {
    private fun league(id: String) = SportsCatalog.league(id)!!

    private fun match(key: String, quality: String? = null) = ChannelMatch(
        LiveChannel(
            key = key, sourceId = "s", sourceName = "List", name = key, tvgId = null, tvgName = null, logo = null,
            groupId = "g", group = "g", number = 0, url = "http://example.invalid/$key",
        ),
        100, MatchReason.ChannelName, null, quality, false,
    )

    // ---- Tables

    @Test
    fun `the table asked for is offered when the league is not followed`() {
        val mine = listOf(league("football/nfl"))
        assertEquals(listOf("soccer/eng.1", "football/nfl"), tableChoices("soccer/eng.1", mine).map { it.id })
    }

    @Test
    fun `a followed league keeps its place and nothing asked changes nothing`() {
        val mine = listOf(league("football/nfl"), league("soccer/eng.1"))
        assertEquals(mine, tableChoices("soccer/eng.1", mine))
        assertEquals(mine, tableChoices(null, mine))
        assertEquals(mine, tableChoices("no/such.league", mine))
    }

    // ---- Record

    @Test
    fun `the picked channel stays picked when a better one turns up`() {
        val old = listOf("a", "b", "c").map { match(it) }
        val picked = old[1]
        val now = listOf("new", "a", "b", "c").map { match(it, "HD") }
        val shown = recordChoices(now, picked)
        assertEquals(listOf("new", "a", "b", "c"), shown.map { it.channel.key })
        assertEquals("b", shown.first { it.channel.key == picked.channel.key }.channel.key)
    }

    @Test
    fun `a pick pushed out of the first six, or no longer found, is still listed`() {
        val many = (1..8).map { match("c$it") }
        assertEquals(listOf("c1", "c2", "c3", "c4", "c5", "c8"), recordChoices(many, many[7]).map { it.channel.key })
        assertEquals(listOf("c1", "gone"), recordChoices(many.take(1), match("gone")).map { it.channel.key })
        assertEquals(6, recordChoices(many, null).size)
    }

    // ---- League Networks

    @Test
    fun `the details follow the highlighted network, and the playing one until there is any`() {
        val networks = listOf("nfl", "nba", "mlb")
        assertEquals("nba", networkShown(networks, "nba", playing = "nfl") { it })
        assertEquals("nfl", networkShown(networks, null, playing = "nfl") { it })
        assertEquals("nfl", networkShown(networks, "gone", playing = "nfl") { it })
        assertNull(networkShown(networks, null, playing = null) { it })
    }

    // ---- scores

    @Test
    fun `a score reads in the order the teams are shown`() {
        assertEquals("2–1", Sport.FOOTBALL.scoreText(away = "1", home = "2"))
        assertEquals("1–2", Sport.HOCKEY.scoreText(away = "1", home = "2"))
        assertEquals("1–2", (null as Sport?).scoreText(away = "1", home = "2"))
    }
}
