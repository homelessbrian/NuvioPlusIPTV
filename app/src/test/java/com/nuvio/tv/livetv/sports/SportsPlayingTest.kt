/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LivePlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportsPlayingTest {
    private val game = SportsEvent("a", "nhl", 100, true, GameState.LIVE, "Kings at Penguins", null, null, null, null)
    private val feed = LiveChannel("espn", "p", "Provider", "ESPN", null, null, null, "g", "Sports", 1, "")
    private val guide = ChannelMatch(feed, 95, MatchReason.Guide(game.title), EpgProgram(100, 200, game.title), null, false)
    private val named = guide.copy(how = MatchReason.ChannelName, program = null)

    private fun window(
        match: ChannelMatch = guide,
        state: GameState = GameState.LIVE,
        now: Long = 120,
        key: String? = feed.key,
        chosen: SportsWindow? = null,
    ) = resolveSportsWindow(key, chosen, listOf(game.copy(state = state)), mapOf(game.id to listOf(match)), now)

    @Test fun unrelatedPreviewDoesNotTakeOverSpotlight() {
        assertNull(window(key = "news"))
        assertNull(window(key = null))
        assertNull(window(named.copy(how = MatchReason.ListedByEspn("ESPN"))))
        assertNull(window(named.copy(how = MatchReason.YourChannel("NHL"))))
        // A saved league mapping can inherit a generic programme from a weaker network match.
        assertNull(window(guide.copy(score = 140, how = MatchReason.YourChannel("NHL"))))
        assertNull(window(guide.copy(program = null, cachedGuideTitle = game.title)))
    }

    @Test fun nonLiveGamesNeverReceivePlayingBadge() {
        for (state in listOf(GameState.PRE, GameState.POST, GameState.OFF)) {
            assertNull(window(state = state))
            assertNull(window(state = state, chosen = SportsWindow(feed.key, game.id))?.eventId)
        }
    }

    @Test fun listingMustBeOnNow() {
        assertNull(window(now = 99))
        assertEquals(game.id, window(now = 100)?.eventId)
        assertEquals(game.id, window(now = 199)?.eventId)
        assertNull(window(now = 200))
        assertNull(window(guide.copy(score = 52)))
    }

    @Test fun eventNamedFeedCanIdentifyLiveGameWithoutGuide() {
        assertEquals(game.id, window(named)?.eventId)
        assertNull(window(named.copy(score = 52)))
    }

    @Test fun sharedNetworkNeverPicksNearestGame() {
        val games = listOf(game, game.copy(id = "b", startMs = 119))
        val same = games.associate { it.id to listOf(guide) }
        assertNull(resolveSportsWindow(feed.key, null, games, same, 120))
        assertEquals("a", resolveSportsWindow(feed.key, null, games, same + ("b" to listOf(named)), 120)?.eventId)
        assertEquals("b", resolveSportsWindow(feed.key, SportsWindow(feed.key, "b"), games, same, 120)?.eventId)
    }

    @Test fun aDifferentLiveGameTakesOverWhenItsListingStarts() {
        val games = listOf(game, game.copy(id = "b"))
        val next = guide.copy(program = EpgProgram(200, 300, "Next game"))
        val matches = mapOf("a" to listOf(guide), "b" to listOf(next))
        assertEquals("a", resolveSportsWindow(feed.key, null, games, matches, 199)?.eventId)
        assertEquals("b", resolveSportsWindow(feed.key, null, games, matches, 200)?.eventId)
        assertNull(resolveSportsWindow(feed.key, null, games, matches, 300))
    }

    @Test fun explicitSportsSelectionKeepsControlsAndCannotFollowAnotherChannel() {
        val selection = SportsWindow(feed.key, game.id)
        val network = named.copy(how = MatchReason.LeagueNetwork)
        assertEquals(selection, window(network, chosen = selection))
        assertEquals(SportsWindow(feed.key, null), window(network, chosen = selection.copy(eventId = null)))
        assertNull(window(network, key = "news", chosen = selection))
        assertNull(window(network, key = null, chosen = selection))
    }

    @Test fun `a channel is on air only once it really plays`() {
        val starting = LivePlaybackState(channelKey = feed.key, isBuffering = true)
        assertNull(onAirKey(starting))
        assertEquals(feed.key, onAirKey(starting.copy(isBuffering = false, hasRenderedVideoFrame = true)))
        // Audio only: there's never a first picture.
        assertEquals(feed.key, onAirKey(starting.copy(isBuffering = false, isPlaying = true)))
    }

    @Test fun `a refused channel is not on air, also while it is asked for again`() {
        val refused = LivePlaybackState(channelKey = feed.key, error = "refused", reconnectAttempt = 1)
        assertNull(onAirKey(refused))
        assertNull(onAirKey(refused.copy(error = null, isBuffering = true)))
        // It had a picture, then failed.
        assertNull(onAirKey(refused.copy(hasRenderedVideoFrame = true)))
    }
}
