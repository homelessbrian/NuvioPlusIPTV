/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.MatchReason
import com.nuvio.tv.livetv.sports.SportsAddonSource
import com.nuvio.tv.livetv.sports.SportsEvent
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test

/** "On your channels" beside a game that is already on. */
class LiveChannelTextTest {
    private val hour = 3_600_000L
    private val start = 1_800_000_000_000L
    private val now = start + hour / 2
    private val game = SportsEvent("game", "league", start, true, GameState.LIVE, "Game", null, null, null, null)
    private val context = mockk<Context> {
        every { getString(R.string.iptv_sports_guide_showing_now) } returns "Showing it now"
        every { getString(R.string.iptv_sports_guide_something_else_now) } returns "Something else on now"
        every { getString(R.string.iptv_sports_guide_on_now_listed_at, *anyVararg()) } returns "detail"
        every { getString(R.string.iptv_sports_network_no_guide_info) } returns "No guide info"
    }

    private fun show(from: Long) = EpgProgram(from, from + 3 * hour, "Show $from")

    private fun match(program: EpgProgram?, source: String = "playlist") = ChannelMatch(
        LiveChannel("key", source, "Fixture", "Sports One", null, null, null, "sports", "Sports", 1, "https://example.invalid/one"),
        100, MatchReason.Legacy("Fixture"), program, null, false)

    private fun text(m: ChannelMatch, onNow: EpgProgram? = null, read: Boolean = true) =
        liveChannelText(context, game, m, onNow, read, now, true)

    @Test fun `a live game says it is on now, not when it started`() {
        assertEquals("Showing it now", text(match(show(start)), show(start)))
        assertEquals("Showing it now", text(match(show(start)), read = false))
    }

    @Test fun `a channel with something else on says so`() {
        assertEquals("Something else on now", text(match(show(now + hour)), show(start - hour)))
    }

    @Test fun `nothing is claimed before the guide is read, or for an add-on's stream`() {
        assertEquals("", text(match(null), read = false))
        assertEquals("No guide info", text(match(null)))
        assertEquals("", text(match(null, SportsAddonSource.SOURCE_ID)))
    }
}
