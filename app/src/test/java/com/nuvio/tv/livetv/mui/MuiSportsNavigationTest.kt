/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.gestures.BringIntoViewSpec
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.TeamInfo
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class MuiSportsNavigationTest {
    @Test
    fun oneBadgeRequestServesReadAheadAndVisibleGames() = kotlinx.coroutines.runBlocking {
        val marks = LeagueBadgeWindow<String>()
        val first = marks.slot("nfl", 32)
        var requests = 0
        val readAhead = launch {
            first.load { requests++; kotlinx.coroutines.yield(); "ready" }
        }
        kotlinx.coroutines.yield()
        val next = marks.slot("nfl", 32)
        next.load { requests++; "duplicate" }
        readAhead.join()
        assertEquals(1, requests)
        assertEquals("ready", next.image)
        assertNotSame(first, marks.slot("nhl", 32))
        assertNotSame(first, marks.slot("nfl", 64))
        repeat(24) { marks.slot("other$it", 32) }
        assertNotSame(first, marks.slot("nfl", 32))
    }

    @Test
    fun cancelledBadgeCanBeLoadedAndFailedBadgeRetriesWithoutARequestPerGame() = kotlinx.coroutines.runBlocking {
        val badge = LeagueBadgeWindow<String>().slot("nhl", 32)
        val prefetch = launch { badge.load { kotlinx.coroutines.awaitCancellation() } }
        kotlinx.coroutines.yield()
        prefetch.cancel()
        prefetch.join()
        assertFalse(badge.failed)
        var now = 0L
        badge.load({ now }) { null }
        assertTrue(badge.failed)
        badge.load({ now }) { error("Repeated a failed request") }
        now += 31_000_000_000L
        badge.load({ now }) { "recovered" }
        assertFalse(badge.failed)
        assertEquals("recovered", badge.image)
    }

    @Test
    fun crestHandoffReusesSizedImagesAndDropsDistantOnes() {
        val cache = SportsCrestWindow<Any>()
        val images = List(33) { Any() }
        images.take(32).forEachIndexed { i, image -> cache.put("logo$i", 96, image) }
        assertNull(cache.get("other", 96))
        assertNull(cache.get("logo0", 97))
        assertSame(images[0], cache.get("logo0", 96))
        cache.put("logo32", 96, images[32])
        assertNull(cache.get("logo1", 96))
        assertSame(images[0], cache.get("logo0", 80))
        cache.put("logo0", 128, images[1])
        assertSame(images[1], cache.get("logo0", 128))
    }

    @Test
    fun repeatedMatchKeepsItsPaletteButChangesOfStyleAndOrderDoNot() {
        val left = androidx.compose.ui.graphics.Color.Blue
        val right = androidx.compose.ui.graphics.Color.Red
        val art = matchPalette(CardStyle.GRADIENT, left, right)
        assertSame(art, matchPalette(CardStyle.GRADIENT, left, right))
        assertNotSame(art, matchPalette(CardStyle.GRADIENT, right, left))
        assertNotSame(art, matchPalette(CardStyle.SPLIT, left, right))
    }

    @Test
    fun artworkFollowsTheMovingViewportAndReversesAtOnce() {
        assertEquals(4, nextSportsArtworkRow(1, 3, backward = false, total = 9))
        assertEquals(0, nextSportsArtworkRow(1, 3, backward = true, total = 9))
        assertNull(nextSportsArtworkRow(0, 1, backward = true, total = 9))
        assertNull(nextSportsArtworkRow(7, 8, backward = false, total = 9))
        assertNull(nextSportsArtworkRow(-1, -1, backward = false, total = 0))
    }

    @Test
    fun artworkCoversOneScreenOfGamesFromTheSavedColumnOrCurrentGame() {
        val rows = SportsArtworkPositions()
        val games = List(22) { SportsEvent("g$it", "football/nfl", 0, true, GameState.PRE, "", null, null, null, null) }
        rows.save("browsed", 14)
        assertEquals(games.subList(14, 19), rows.window("browsed", games, 2))
        assertEquals(games.subList(2, 7), rows.window("new", games, 2))
        assertEquals(games.takeLast(5), rows.window("finished", games, 21))
        assertEquals(games.take(3), rows.window("browsed", games.take(3), 0))
        assertTrue(rows.window("browsed", emptyList(), 0).isEmpty())
    }

    @Test
    @Suppress("DEPRECATION")
    fun smoothSportsTapsUseTheHomeAnimation() {
        val home = NuvioScrollDefaults.smoothScrollSpec
        assertSame(home.scrollAnimationSpec, sportsVerticalAnimation(home))
    }

    @Test
    fun animationsOffKeepsSportsInstant() {
        val spec = sportsVerticalAnimation(NuvioScrollDefaults.smoothScrollSpec, animated = false)
        assertTrue(spec is androidx.compose.animation.core.SnapSpec<*>)
    }

    @Test
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    fun preservesOtherAppScrollSettings() {
        val custom = object : BringIntoViewSpec {
            override val scrollAnimationSpec = androidx.compose.animation.core.snap<Float>()
        }
        assertSame(custom.scrollAnimationSpec, sportsVerticalAnimation(custom))
    }

    @Test
    fun heldDirectionSelectsTheSameRowAsHome() {
        assertEquals(1, sportsHoldTarget(1, false, -20, 300, 1, 2))
        assertEquals(0, sportsHoldTarget(-1, false, -20, 300, 1, 2))
        assertEquals(1, sportsHoldTarget(-1, false, -150, 300, 1, 2))
        assertEquals(0, sportsHoldTarget(1, false, 0, 300, 0, 1))
    }

    @Test
    fun heldKeysStopAtTheEdgeAndCanReverse() {
        assertEquals(1, sportsHoldTarget(1, true, 0, 300, 0, 1))
        assertEquals(0, sportsHoldTarget(-1, true, 0, 300, 0, 1))
        assertEquals(0, sportsHoldTarget(-1, false, -420, 800, -1, 0))
    }

    @Test
    fun heldUpDoesNotReplayQueuedMovesOrDelayTheNextTap() {
        val pace = SportsVerticalRepeat()
        assertFalse(pace.consume(19, false, 1000, 1000))
        assertFalse(pace.consume(19, true, 1300, 1300))
        assertTrue(pace.consume(19, true, 1330, 1330))
        assertTrue(pace.consume(19, true, 1360, 1600))
        assertFalse(pace.consume(19, true, 1590, 1600))
        assertFalse(pace.consume(19, false, 1610, 1610))
        assertFalse(pace.consume(20, false, 1620, 1620))
    }

    @Test
    fun slowFrameDoesNotPostponeTheNextRepeat() {
        val pace = SportsVerticalRepeat()
        assertFalse(pace.consume(19, false, 1000, 1000))
        assertFalse(pace.consume(19, true, 1300, 1345))
        assertFalse(pace.consume(19, true, 1473, 1475))
        assertTrue(pace.consume(19, true, 1500, 1503))
    }

    @Test
    fun repeatingDownIsBoundedEvenWithBurstsAndChangesOfDirection() {
        val pace = SportsVerticalRepeat()
        assertFalse(pace.consume(20, false, 1000, 1000))
        assertTrue(pace.consume(20, true, 1080, 1220))
        assertFalse(pace.consume(20, true, 1210, 1220))
        assertTrue(pace.consume(20, true, 1215, 1221))
        assertFalse(pace.consume(19, true, 1240, 1240))
    }

    @Test
    fun cardDayFollowsLocalMidnightEvenWhenClocksChange() {
        val zone = TimeZone.getTimeZone("America/New_York")
        fun ms(instant: String) = java.time.Instant.parse(instant).toEpochMilli()
        val dates = SportsCardDates(ms("2026-03-08T07:30:00Z"), zone, Locale.US)
        assertNull(dates.label(ms("2026-03-08T05:00:00Z"), false))
        assertEquals("Sun 8 Mar", dates.label(ms("2026-03-08T05:00:00Z"), true))
        assertNull(dates.label(ms("2026-03-09T03:59:00Z"), false))
        assertEquals("Mon 9 Mar", dates.label(ms("2026-03-09T04:00:00Z"), false))
    }

    private fun side(home: Boolean, score: String?) = Side(
        TeamInfo("basketball/nba", "team", "team", "team", "T", null, null, null, null),
        score, null, false, home
    )

    @Test
    fun finishedScoresFollowTheCrestsAndKeepZeroes() {
        val game = SportsEvent("id", "basketball/nba", 0L, true, GameState.POST, "game", null, null,
            side(false, "98"), side(true, "105"))
        assertEquals("98 – 105", finishedCardScore(game.state, game.ordered(Sport.BASKETBALL), false))
        assertEquals("105 – 98", finishedCardScore(game.state, game.ordered(Sport.FOOTBALL), false))
        assertEquals("0 – 0", finishedCardScore(game.state, listOf(side(true, "0"), side(false, "0")), false))
    }

    @Test
    fun noSpoilersOrInventedResults() {
        val sides = listOf(side(false, "1"), side(true, "2"))
        for (state in GameState.values()) {
            assertNull(finishedCardScore(state, sides, true))
            if (state != GameState.POST) assertNull(finishedCardScore(state, sides, false))
        }
        assertNull(finishedCardScore(GameState.POST, sides.take(1), false))
        assertNull(finishedCardScore(GameState.POST, listOf(side(false, null), sides.last()), false))
        assertNull(finishedCardScore(GameState.POST, listOf(sides.first(), side(true, " ")), false))
    }

    @Test
    fun cricketScoresLeaveOutTheOvers() {
        fun score(left: String, right: String) =
            finishedCardScore(GameState.POST, listOf(side(true, left), side(false, right)), false)
        assertEquals("191/8 – 161/7", score("191/8", "161/7 (20 ov, target 192)"))
        assertEquals("76/1 – 191/8", score("76/1 (6.4/20 ov, target 192)", "191/8"))
        assertEquals("245/6 – 187/9", score("245/6 (20 ov)", "187/9 (20/20 ov, target 246)"))
        assertEquals("312 & 245/6d – 280 & 151", score("312 & 245/6d", "280 & 151 (48.2 ov, target 278)"))
        // Penalties stay.
        assertEquals("1 (4) – 1 (3)", score("1 (4)", "1 (3)"))
    }

    @Test
    fun theLeagueMarkMakesWayForALongScore() {
        // A card 200 wide with 8 at its edges, and "INTL" 28 wide.
        assertEquals(86f, leagueMarkLeft(200f, 192f, 28f, 70f, 6f))
        assertEquals(116f, leagueMarkLeft(200f, 192f, 28f, 110f, 6f))
        // The longest score stops where the mark still fits, before the edge or the reminder bell.
        for (right in listOf(192f, 170f)) {
            val end = 8f + cardTagRoom(right, 8f, 28f, 6f)
            val mark = leagueMarkLeft(200f, right, 28f, end, 6f)
            assertTrue(mark >= end + 6f)
            assertTrue(mark + 28f <= right)
        }
        assertEquals(184f, cardTagRoom(192f, 8f, 0f, 6f))
    }

    @Test
    fun aLiveCricketScoreIsShortenedForThePanel() {
        assertEquals("191/8 – 76/1", shortScore("191/8", "76/1 (6.4/20 ov, target 192)"))
        assertEquals("245 & 180/3 – 312", shortScore("245 & 180/3 (41 ov)", "312"))
        assertEquals("109 – 114", shortScore("109", "114"))
    }

    @Test
    fun thePanelsScoreGetsTheLargestLettersThatFit() {
        val sizes = listOf(32, 24, 18)
        // Letters about half as wide as they are high.
        fun size(score: String) = largestThatFits(sizes, 170) { it * score.length / 2 }
        assertEquals(32, size("109 – 114"))
        assertEquals(24, size("191/8 – 161/7"))
        assertNull(size("245 & 180/3 – 312 & 113/6"))
        assertEquals("245 & 180/3 –\n312 & 113/6", shortScore("245 & 180/3 (41 ov)", "312 & 113/6", between = " –\n"))
    }
}
