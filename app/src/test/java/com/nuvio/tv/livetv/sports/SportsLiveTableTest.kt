package com.nuvio.tv.livetv.sports

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsLiveTableTest {

    private fun row(id: String, pos: Int, played: Int, gd: Int, pts: Int, wins: Int = 0) = StandingsRow(
        id = id, name = id, shortName = id, abbr = id, logo = null, pos = pos,
        values = mapOf("gamesPlayed" to "$played", "wins" to "$wins", "pointDifferential" to (if (gd > 0) "+$gd" else "$gd"), "points" to "$pts")
    )

    private fun table(vararg rows: StandingsRow) =
        Standings("eng.1", null, StandingsKind.TABLE, emptyList(), listOf(StandingsGroup("Premier League", null, rows.toList())), "ESPN", 0L)

    private fun team(id: String) = TeamInfo("eng.1", id, id, id, id, null, null, null, null)

    private fun game(id: String, home: String, hs: String, away: String, aws: String, state: GameState = GameState.LIVE) = SportsEvent(
        id = id, leagueId = "eng.1", startMs = 0L, hasTime = true, state = state, title = "", subtitle = null, status = "67'",
        away = Side(team(away), aws, null, false, false), home = Side(team(home), hs, null, false, true)
    )

    @Test
    fun liveGamesCountAndPlacesMove() {
        val st = table(row("ARS", 1, 13, 16, 29), row("MCI", 2, 13, 17, 28), row("LIV", 3, 13, 11, 26), row("FUL", 4, 13, -2, 17))
        val watching = game("g1", "MCI", "2", "FUL", "0")
        val other = game("g2", "ARS", "1", "LIV", "1")
        val t = SportsLiveTable.build(st, listOf(other), watching)!!
        assertEquals(2, t.liveGames)
        assertEquals(listOf("MCI", "ARS", "LIV", "FUL"), t.rows.map { it.id })
        val mci = t.rows[0]
        assertEquals(31, mci.points); assertEquals(14, mci.played); assertEquals(19, mci.goalDiff); assertEquals(1, mci.move)
        assertEquals("2–0", mci.liveScore); assertTrue(mci.mine)
        assertEquals(-1, t.rows[1].move)
        assertEquals("0–2", t.rows[3].liveScore)
    }

    @Test
    fun finishedGamesAreLeftToTheTable() {
        val st = table(row("ARS", 1, 13, 16, 29), row("MCI", 2, 13, 17, 28))
        val watching = game("g1", "MCI", "0", "ARS", "0")
        val done = game("g2", "ARS", "3", "MCI", "0", state = GameState.POST)
        val t = SportsLiveTable.build(st, listOf(done), watching)!!
        assertEquals(29 + 1, t.rows.first { it.id == "ARS" }.points)
        assertEquals(1, t.liveGames)
    }

    @Test
    fun teamsNotInTheTable() {
        val st = table(row("ARS", 1, 13, 16, 29))
        assertNull(SportsLiveTable.build(st, emptyList(), game("g1", "X", "1", "Y", "0")))
    }

    @Test
    fun keyEventsBecomeTheEventsList() {
        fun ev(type: String, text: String, team: String?, vararg people: String) = JSONObject()
            .put("type", JSONObject().put("type", type).put("text", text))
            .put("clock", JSONObject().put("displayValue", "10'"))
            .apply { if (team != null) put("team", JSONObject().put("id", team)) }
            .put("participants", JSONArray(people.map { JSONObject().put("athlete", JSONObject().put("displayName", it)) }))
        val root = JSONObject().put("keyEvents", JSONArray()
            .put(ev("kickoff", "Kickoff", null))
            .put(ev("start-delay", "Start Delay", "1"))
            .put(ev("goal", "Goal", "1", "Scorer", "Helper"))
            .put(ev("yellow-card", "Yellow Card", "2", "Booked"))
            .put(ev("substitution", "Substitution", "2", "On", "Off"))
            .put(ev("halftime", "Halftime", null))
            .put(ev("penalty---missed", "Penalty - Missed", "1", "Taker")))
        val m = SportsExtras.moments(root, homeId = "1")
        assertEquals(listOf(MomentKind.GOAL, MomentKind.YELLOW, MomentKind.SUB, MomentKind.BREAK), m.map { it.kind })
        assertEquals("Scorer", m[0].title); assertEquals("Assist: Helper", m[0].detail); assertEquals(true, m[0].home)
        assertEquals(false, m[1].home)
        assertEquals("Off: Off", m[2].detail)
        assertEquals("Half time", m[3].title)
    }
}
