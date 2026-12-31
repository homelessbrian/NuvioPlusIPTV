package com.nuvio.tv.livetv.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsCatalogSetShownTest {
    private val rugby = SportsCatalog.leagues.filter { it.sport == Sport.RUGBY }

    @Test
    fun `turning a whole sport off then on restores every league`() {
        assertTrue(rugby.size > 1)
        val s0 = SportsSettings()
        val off = SportsCatalog.setShown(rugby, false, emptySet(), s0)
        assertTrue(rugby.none { SportsCatalog.shown(it, off) })
        val on = SportsCatalog.setShown(rugby, true, emptySet(), off)
        assertTrue(rugby.all { SportsCatalog.shown(it, on) })
    }

    @Test
    fun `leagues you follow can be turned off and on too`() {
        for (region in listOf("US", "UK")) for (league in rugby) {
            val mine = setOf(league.id)
            val before = SportsSettings(region = region)
            assertTrue(SportsCatalog.isOn(league, before, mine))
            val off = SportsCatalog.setShown(rugby, false, mine, before)
            assertTrue(rugby.none { SportsCatalog.isOn(it, off, mine) })
            // It stays off once nothing you follow puts it on any more, and can still be turned on.
            assertFalse(SportsCatalog.isOn(league, off, emptySet()))
            assertTrue(SportsCatalog.isOn(league, SportsCatalog.withOn(league, true, emptySet(), off), emptySet()))
            assertTrue(SportsCatalog.isOn(league, SportsCatalog.withOn(league, true, mine, off), mine))
            assertTrue(SportsCatalog.isOn(league, SportsCatalog.withoutOff(mine, off), mine))
        }
    }

    @Test
    fun `a league turned off counts as taken off however it is stored`() {
        for (region in listOf("US", "UK")) for (league in rugby) {
            val mine = setOf(league.id)
            val before = SportsSettings(region = region)
            assertFalse(SportsCatalog.takenOff(league.id, before))
            // Off while a team you follow puts it on, and off with nothing followed.
            assertTrue(SportsCatalog.takenOff(league.id, SportsCatalog.setShown(listOf(league), false, mine, before)))
            if (SportsCatalog.shown(league, before)) {
                assertTrue(SportsCatalog.takenOff(league.id, SportsCatalog.setShown(listOf(league), false, emptySet(), before)))
            }
            val back = SportsCatalog.withOn(league, true, mine, SportsCatalog.setShown(listOf(league), false, mine, before))
            assertFalse(SportsCatalog.takenOff(league.id, back))
        }
    }

    @Test
    fun `a competition says which of your teams puts it on`() {
        val club = FollowedTeam("soccer/ita.1", "111", "Juventus", "JUV", null, null)
        val f = SportsFollows(teams = listOf(club))
        assertEquals(listOf(club), SportsCatalog.teamsBehind("soccer/uefa.champions", f))
        assertEquals(listOf(club), SportsCatalog.teamsBehind("soccer/ita.1", f))
        assertTrue(SportsCatalog.teamsBehind("soccer/eng.1", f).isEmpty())
    }

    @Test
    fun `turning on what is already on changes nothing`() {
        val s0 = SportsSettings()
        val on = SportsCatalog.setShown(rugby, true, emptySet(), s0)
        val again = SportsCatalog.setShown(rugby, true, emptySet(), on)
        assertEquals(on.hiddenLeagues, again.hiddenLeagues)
        assertFalse(on.hiddenLeagues.any { it in rugby.map { l -> l.id } })
    }

    @Test
    fun `every league off then every league on works across all sports`() {
        val all = SportsCatalog.leagues
        val off = SportsCatalog.setShown(all, false, emptySet(), SportsSettings())
        assertTrue(all.none { SportsCatalog.shown(it, off) })
        val on = SportsCatalog.setShown(all, true, emptySet(), off)
        assertTrue(all.all { SportsCatalog.shown(it, on) })
    }
}
