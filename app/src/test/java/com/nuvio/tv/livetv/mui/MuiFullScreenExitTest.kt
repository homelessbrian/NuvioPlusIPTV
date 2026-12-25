package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.mui.MuiFullScreenExit.To
import com.nuvio.tv.livetv.sports.SportsLaunch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MuiFullScreenExitTest {
    @After
    fun clear() = SportsLaunch.clearReturn()

    /** As the screen does it: only leaving for the list forgets the game. */
    private fun MuiFullScreenExit.back(): To =
        leave(SportsLaunch::takeReturnToSports).also { if (it == To.LIST) SportsLaunch.clearReturn() }

    @Test
    fun aBackThatArrivesTwiceKeepsTheGameForSports() {
        SportsLaunch.openedFromSports("game")
        val exit = MuiFullScreenExit()
        assertEquals(To.SPORTS, exit.back())
        assertEquals(To.ALREADY_LEFT, exit.back())
        assertEquals("game", SportsLaunch.takeFocusEvent())
    }

    @Test
    fun openedFromLiveTvEveryBackLeavesForTheList() {
        val exit = MuiFullScreenExit()
        assertEquals(To.LIST, exit.back())
        assertEquals(To.LIST, exit.back())
        assertNull(SportsLaunch.takeFocusEvent())
    }

    @Test
    fun openedAgainItCanBeLeftAgain() {
        SportsLaunch.openedFromSports("first")
        val exit = MuiFullScreenExit()
        exit.back()
        SportsLaunch.openedFromSports("second")
        exit.openedAgain()
        assertEquals(To.SPORTS, exit.back())
    }

    @Test
    fun onlyTheBackThatOpenedThePageIsPassedOver() {
        assertTrue(MuiFullScreenExit.samePress(held = true, openedMs = 80))
        assertFalse(MuiFullScreenExit.samePress(held = false, openedMs = 80))
        assertFalse(MuiFullScreenExit.samePress(held = true, openedMs = 5_000))
    }
}
