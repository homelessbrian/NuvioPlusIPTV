package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsTableMovesTest {
    private fun table(season: String?, played: Int, vararg order: String) = Standings(
        "football/eng.1", season, StandingsKind.TABLE, emptyList(),
        listOf(StandingsGroup("g", null, order.mapIndexed { i, id ->
            StandingsRow(id = id, name = id, shortName = id, abbr = id, logo = null, pos = i + 1, values = mapOf("gamesPlayed" to "$played"))
        })),
        "ESPN", 0L
    )

    private fun changes(s: Standings) = s.groups.single().rows.map { it.change }

    @Test
    fun aNewSeasonForgetsLastSeasonsTable() {
        val (_, last) = Standings.withChanges(table("2025-26", 38, "a", "b"), null)
        val (first, opening) = Standings.withChanges(table("2026-27", 1, "b", "a"), last)
        assertNull(changes(first)[0])
        val (second, _) = Standings.withChanges(table("2026-27", 2, "a", "b"), opening)
        assertEquals(listOf<Int?>(1, -1), changes(second))
    }

    @Test
    fun oldMemoryWithoutASeasonRestartsWhenTheTotalDrops() {
        val old = """{"total":76,"now":{"g|a":1,"g|b":2},"base":{"g|a":2,"g|b":1}}"""
        val (moved, _) = Standings.withChanges(table("2026-27", 20, "a", "b"), old)
        assertEquals(listOf<Int?>(null, null), changes(moved))
    }

    @Test
    fun aSmallDropInTheSameSeasonKeepsTheArrows() {
        val (_, one) = Standings.withChanges(table("2026-27", 10, "a", "b"), null)
        val (_, two) = Standings.withChanges(table("2026-27", 11, "b", "a"), one)
        val (again, _) = Standings.withChanges(table("2026-27", 10, "b", "a"), two)
        assertEquals(listOf<Int?>(1, -1), changes(again))
    }
}
