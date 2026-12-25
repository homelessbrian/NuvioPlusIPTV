/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A channel with no listing of its own yet: is the programme on now the game? */
class SportsGameOnNowTest {
    /** Friday, December 25, 1 PM in New York. */
    private val start = Instant.parse("2026-12-25T18:00:00Z").toEpochMilli()
    private val minute = 60_000L
    private val now = start + 30 * minute
    private val game = SportsEvent(
        id = "game", leagueId = "football/nfl", startMs = start, hasTime = true, state = GameState.LIVE,
        title = "Green Bay Packers at Chicago Bears", subtitle = null, status = "1st",
        away = side("Packers", "Green Bay Packers", "GB", "Green Bay", home = false),
        home = side("Bears", "Chicago Bears", "CHI", "Chicago", home = true),
    )

    private fun side(name: String, full: String, abbr: String, place: String, home: Boolean) =
        Side(TeamInfo("football/nfl", abbr, name, full, abbr, place, null, null, null), "0", null, false, home)

    private fun show(title: String, from: Long = start, description: String? = null, category: String? = null) =
        EpgProgram(from, from + 240 * minute, title, description, category)

    private fun isGame(title: String) = SportsMatcher.isGame(game, show(title))

    @Test fun `a title naming both teams is the game`() {
        assertTrue(isGame("NFL Football: Green Bay Packers at Chicago Bears"))
        assertTrue(isGame("Packers vs. Bears"))
        assertTrue(isGame("NFL Football: Packers at Bears (Dec 25)"))
        assertTrue(SportsMatcher.isGame(game, show("NFL Football", description = "Packers at Bears\nWeek 16.")))
    }

    @Test fun `a title naming one team is not`() {
        assertFalse(isGame("NFL Football: Detroit Lions at Chicago Bears"))
        assertFalse(isGame("Green Bay Packers Weekly"))
        assertFalse(isGame("NFL Football"))
    }

    @Test fun `the same teams on another day are not`() {
        assertFalse(isGame("NFL Football: Packers at Bears (Dec 20)"))
        assertFalse(SportsMatcher.isGame(game, show("Packers at Bears", from = start - 180 * minute)))
        assertFalse(SportsMatcher.isGame(game, show("Packers at Bears", from = start + 90 * minute)))
    }

    @Test fun `a replay or highlights are not`() {
        assertFalse(isGame("NFL Replay: Packers at Bears"))
        assertFalse(isGame("Packers at Bears Highlights"))
        assertFalse(SportsMatcher.isGame(game, show("Packers at Bears", category = "Classic Sport Event")))
    }

    @Test fun `the channel's line says so`() {
        val context = mockk<Context> {
            every { getString(R.string.iptv_sports_guide_showing_now) } returns "now"
            every { getString(R.string.iptv_sports_guide_not_in_guide) } returns "not in guide"
            every { getString(R.string.iptv_sports_guide_on_now, *anyVararg()) } returns "on now"
        }
        val channel = LiveChannel("key", "source", "Source", "Sports Three: Green Bay Packers at Chicago Bears", null, null, null,
            "sports", "Sports", 1, "https://example.invalid/3")
        // Found by the channel's name, and kept from last time without its programme.
        for (how in listOf(MatchReason.ChannelName, MatchReason.Guide("NFL Football: Green Bay Packers at Chicago Bears"))) {
            val match = ChannelMatch(channel, 95, how, null, null, false)
            fun line(title: String) = guideLine(context, game, match, show(title), now, use24h = false)
            assertEquals(GuideKind.NOW, line("NFL Football: Green Bay Packers at Chicago Bears").kind)
            assertEquals(GuideKind.OTHER, line("NFL Football: Detroit Lions at Chicago Bears").kind)
        }
    }
}
