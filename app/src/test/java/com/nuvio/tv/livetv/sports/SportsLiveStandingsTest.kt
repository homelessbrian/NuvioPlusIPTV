package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsLiveStandingsTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L
    private val premierLeague = "soccer/eng.1"

    @Test
    fun `concurrent live scores project points and goals and rerank when a score changes`() {
        val first = game("first", home = 1, away = 2, homeGoals = 2, awayGoals = 1)
        val second = game("second", home = 3, away = 4, homeGoals = 3, awayGoals = 2)
        val official = table()

        val projection = SportsLiveStandings.project(official, listOf(first, second, first), now)!!
        assertEquals(listOf("3", "1"), projection.groups.single().rows.take(2).map { it.id })
        assertEquals("3", projection.row(1).values["points"])
        assertEquals("0", projection.row(2).values["points"])
        assertEquals("1", projection.row(2).values["losses"])
        assertEquals("2", projection.row(2).values["pointsAgainst"])
        assertEquals("-1", projection.row(2).values["pointDifferential"])
        assertEquals("0", official.row(1).values["gamesPlayed"])

        val equal = first.copy(home = first.home!!.copy(score = "1"))
        val revised = SportsLiveStandings.project(official, listOf(equal, second), now)!!
        assertEquals("1", revised.row(1).values["points"])
        assertEquals("1", revised.row(2).values["ties"])
        assertEquals(2, revised.row(1).pos)
        assertEquals(2, revised.row(2).pos)
        assertEquals(4, revised.row(5).pos)
    }

    @Test
    fun `two-sided recent final fills only a missing official result`() {
        val completed = game("finished", home = 1, away = 2, homeGoals = 2, awayGoals = 1,
            state = GameState.POST, at = now - 2 * hour)
        val live = game("active", home = 3, away = 4, homeGoals = 0, awayGoals = 0)
        val official = table(records = mapOf(1 to Stats(1, 0, 0, 2, 1), 2 to Stats(0, 0, 1, 1, 2)))
        val fixtures = listOf(completed, live)
        val before = SportsLiveStandings.project(table(), fixtures, now)!!
        val after = SportsLiveStandings.project(official, fixtures, now)!!

        assertEquals(before.groups, after.groups)
        assertEquals("1", after.row(1).values["gamesPlayed"])
        assertEquals("3", after.row(1).values["points"])
        assertEquals("1", after.row(3).values["points"])
        assertNull(SportsLiveStandings.project(official, listOf(completed), now))
    }

    @Test
    fun `result ahead of delayed scores cannot be counted twice or projected early`() {
        val gameStillLiveForViewer = game("finishing", home = 1, away = 2, homeGoals = 1, awayGoals = 1)
        val official = table(records = mapOf(1 to Stats(1, 0, 0, 2, 1), 2 to Stats(0, 0, 1, 1, 2)))

        assertNull(SportsLiveStandings.project(official, listOf(gameStillLiveForViewer), now))
        val before = SportsLiveStandings.project(table(), listOf(gameStillLiveForViewer), now)!!
        assertEquals("1", before.row(1).values["points"])
        assertEquals("1", before.row(2).values["points"])
    }

    @Test
    fun `ambiguous or missing historical results suppress projection`() {
        val completed = game("finished", home = 1, away = 2, homeGoals = 2, awayGoals = 1,
            state = GameState.POST, at = now - 2 * hour)
        val live = game("active", home = 3, away = 4, homeGoals = 0, awayGoals = 0)
        val partial = table(records = mapOf(1 to Stats(1, 0, 0, 2, 1)))
        val official = table(records = mapOf(1 to Stats(1, 0, 0, 2, 1), 2 to Stats(0, 0, 1, 1, 2)))

        assertNull(SportsLiveStandings.project(partial, listOf(completed, live), now))
        assertNull(SportsLiveStandings.project(official, listOf(live), now))
        assertNull(SportsLiveStandings.project(table(), listOf(completed.copy(startMs = now - 7 * hour), live), now))
        val anotherFinal = completed.copy(id = "other", espnId = "other", away = game("other", 1, 5, 2, 1).away)
        assertNull(SportsLiveStandings.project(table(), listOf(completed, anotherFinal, live), now))
    }

    @Test
    fun `duplicate fixtures and teams are rejected when they contradict`() {
        val first = game("first", home = 1, away = 2, homeGoals = 2, awayGoals = 1)
        val revised = first.copy(home = first.home!!.copy(score = "3"))
        val sharedTeam = game("second", home = 4, away = 1, homeGoals = 0, awayGoals = 0)
        val sameMatchNewId = first.copy(id = "other", espnId = "other")

        assertNull(SportsLiveStandings.project(table(), listOf(first, revised), now))
        assertNull(SportsLiveStandings.project(table(), listOf(first, sharedTeam), now))
        assertNull(SportsLiveStandings.project(table(), listOf(first, sameMatchNewId), now))
        assertNull(SportsLiveStandings.project(table(), listOf(first.copy(home = first.home.copy(score = null))), now))
    }

    @Test
    fun `projection uses the official points after deductions`() {
        val completed = game("finished", home = 1, away = 2, homeGoals = 2, awayGoals = 1,
            state = GameState.POST, at = now - 24 * hour)
        val live = game("active", home = 1, away = 3, homeGoals = 1, awayGoals = 0)
        val official = table(records = mapOf(1 to Stats(1, 0, 0, 2, 1, points = 1), 2 to Stats(0, 0, 1, 1, 2)))

        val projection = SportsLiveStandings.project(official, listOf(completed, live), now)!!
        assertEquals("4", projection.row(1).values["points"])
        assertEquals("2", projection.row(1).values["wins"])
    }

    @Test
    fun `Dutch standings compare points dropped before comparing goal difference`() {
        val records = mapOf(
            1 to Stats(1, 0, 0, 1, 0), 2 to Stats(1, 0, 1, 8, 1),
            3 to Stats(0, 0, 1, 0, 1), 4 to Stats(0, 0, 1, 0, 8), 5 to Stats(1, 0, 0, 1, 0)
        )
        fun fixtures(league: String) = listOf(
            game("A", 1, 3, 1, 0, GameState.POST, now - 48 * hour, league),
            game("B", 2, 4, 8, 0, GameState.POST, now - 48 * hour, league),
            game("C", 5, 2, 1, 0, GameState.POST, now - 24 * hour, league),
            game("D", 1, 6, 0, 3, league = league),
            game("E", 2, 7, 0, 1, league = league)
        )

        val dutch = SportsLiveStandings.project(table("soccer/ned.1", records), fixtures("soccer/ned.1"), now)!!
        val german = SportsLiveStandings.project(table("soccer/ger.1", records), fixtures("soccer/ger.1"), now)!!
        assertTrue(dutch.row(1).pos < dutch.row(2).pos)
        assertTrue(german.row(2).pos < german.row(1).pos)
    }

    @Test
    fun `unverified or partial league tables stay official`() {
        val live = game("active", home = 1, away = 2, homeGoals = 1, awayGoals = 0)
        val official = table()
        val group = official.groups.single()

        assertNull(SportsLiveStandings.project(table("soccer/esp.1"), listOf(live), now))
        assertNull(SportsLiveStandings.project(official.copy(source = "Other"), listOf(live), now))
        assertNull(SportsLiveStandings.project(official.copy(groups = listOf(group.copy(rows = group.rows.dropLast(1)))), listOf(live), now))
        assertNull(SportsLiveStandings.project(official, listOf(live.copy(source = EventSource.GUIDE)), now))
        assertNotNull(SportsLiveStandings.project(official, listOf(live, live.copy(source = EventSource.GUIDE)), now))
    }

    private fun Standings.row(id: Int) = find(id.toString())!!.second

    private data class Stats(
        val wins: Int = 0,
        val draws: Int = 0,
        val losses: Int = 0,
        val goals: Int = 0,
        val conceded: Int = 0,
        val points: Int = 3 * wins + draws
    ) {
        val values get() = mapOf(
            "gamesPlayed" to (wins + draws + losses).toString(), "wins" to wins.toString(),
            "ties" to draws.toString(), "losses" to losses.toString(), "pointsFor" to goals.toString(),
            "pointsAgainst" to conceded.toString(), "pointDifferential" to (goals - conceded).toString(),
            "points" to points.toString()
        )
    }

    private fun table(league: String = premierLeague, records: Map<Int, Stats> = emptyMap()): Standings {
        val rows = (1..if (league == premierLeague) 20 else 18).map { id ->
            val name = "Club $id"
            StandingsRow(id.toString(), name, name, "$id", null, id, (records[id] ?: Stats()).values)
        }
        return Standings(league, "2026", StandingsKind.TABLE, emptyList(),
            listOf(StandingsGroup("League", null, rows)), "ESPN", now)
    }

    private fun game(
        id: String,
        home: Int,
        away: Int,
        homeGoals: Int,
        awayGoals: Int,
        state: GameState = GameState.LIVE,
        at: Long = now - hour,
        league: String = premierLeague
    ): SportsEvent {
        fun side(id: Int, goals: Int, isHome: Boolean): Side {
            val team = TeamInfo(league, id.toString(), "Club $id", "Club $id", "$id", null, null, null, null)
            return Side(team, goals.toString(), null, false, isHome)
        }
        return SportsEvent(id, league, at, true, state, id, null, null,
            side(away, awayGoals, false), side(home, homeGoals, true), espnId = id)
    }
}
