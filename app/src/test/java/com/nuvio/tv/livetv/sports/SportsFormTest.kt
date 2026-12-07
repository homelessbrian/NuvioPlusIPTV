package com.nuvio.tv.livetv.sports

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class SportsFormTest {
    @Test fun lastFiveMatchChronologicalResultsIncludingTies() {
        val teams = (1..20).map { TeamInfo("league", "$it", "", "", "", null, null, null, null) }
        val random = Random(37)
        for (count in listOf(0, 1, 100, 1000)) {
            val events = List(count) { index ->
                val a = index % teams.size
                val b = (a + random.nextInt(1, teams.size)) % teams.size
                SportsEvent("$index", "league", random.nextLong(25), true, GameState.POST, "", null, null,
                    Side(teams[a], random.nextInt(4).toString(), null, false, false),
                    Side(teams[b], random.nextInt(4).toString(), null, false, true))
            }
            val chronological = events.sortedBy { it.startMs }
            val expected = teams.mapNotNull { team ->
                val results = chronological.mapNotNull game@{ event ->
                    val a = requireNotNull(event.away)
                    val b = requireNotNull(event.home)
                    val delta = a.score!!.toInt() - b.score!!.toInt()
                    val outcome = when (team.id) {
                        a.team.id -> delta
                        b.team.id -> -delta
                        else -> return@game null
                    }
                    if (outcome > 0) 'W' else if (outcome < 0) 'L' else 'D'
                }
                if (results.isEmpty()) null else team.id to results.takeLast(5).joinToString("")
            }.toMap()
            assertEquals(expected, Standings.formFrom(events, "league"))
        }
    }
}
