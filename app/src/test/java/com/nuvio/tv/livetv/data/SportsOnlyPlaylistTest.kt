/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.sports.SportsSettings
import com.nuvio.tv.livetv.sports.SportsWatchPolicy
import com.nuvio.tv.livetv.sports.SportsWatchRules
import com.nuvio.tv.livetv.ui.GuideStations
import com.nuvio.tv.livetv.ui.buildRowGroupOptions
import com.nuvio.tv.livetv.ui.buildUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SportsOnlyPlaylistTest {
    private val main = PlaylistSource("main", "Main", "https://example.invalid/main")
    private val events = main.copy(id = "events", name = "Events", sportsOnly = true)
    private val feed = LiveChannel(
        "main|espn|ESPN", "main", "Main", "ESPN", "espn", null, null,
        "main|sports", "Sports", 1, "https://example.invalid/one"
    )
    private val other = feed.copy(key = "events|espn|ESPN", sourceId = events.id, sourceName = events.name,
        groupId = "events|ppv", group = "PPV", url = "https://example.invalid/two")
    private val all = listOf(feed, other)
    private val playlists = listOf(main, events)

    @Test fun `toggling works without a channel reload and ignores unrelated metadata`() = runTest {
        val sources = MutableStateFlow(listOf(main, events.copy(sportsOnly = false)))
        val seen = mutableListOf<List<LiveChannel>>()
        val job = launch { flowOf(all).forLiveTv(sources).toList(seen) }
        testScheduler.runCurrent()
        sources.value = playlists
        testScheduler.runCurrent()
        sources.value = listOf(main, events.copy(lastUpdatedMs = 123))
        testScheduler.runCurrent()
        sources.value = listOf(main, events.copy(sportsOnly = false))
        testScheduler.runCurrent()
        job.cancel()
        assertEquals(listOf(all, listOf(feed), all), seen)
        assertSame(all, seen.first())
        assertSame(all, seen.last())
    }

    @Test fun `same station on two sources stays out of guide search favorites recents and backups`() = runTest {
        val guide = flowOf(all).forLiveTv(flowOf(playlists)).first()
        val user = LiveUserState(favorites = listOf(other.key), recent = listOf(other.key))
        val settings = LiveTvSettings(groupDuplicateChannels = true)
        val stations = GuideStations.build(guide, settings, listOf(main.id))
        fun page(id: String, query: String = "") = buildUi(guide, user, settings, id, query, true, stations = stations)
        assertEquals(listOf(feed), guide)
        assertFalse(page(ChannelGroup.ALL).groups.any { it.id == other.groupId })
        assertTrue(page(ChannelGroup.FAVORITES).channels.isEmpty())
        assertTrue(page(ChannelGroup.RECENT).channels.isEmpty())
        assertFalse(page(ChannelGroup.SEARCH, "ESPN").channels.any { it.key == other.key })
        assertFalse(stations.backups(feed.key).orEmpty().contains(other))
        assertEquals(listOf(feed.groupId), buildRowGroupOptions(user, playlists, all, "Playlist").map { it.id })
    }

    @Test fun `sports still has the stream unless the profile or parental rules block it`() = runTest {
        assertTrue(events.liveEnabled)
        assertFalse(events.copy(enabled = false).liveEnabled)
        assertTrue(flowOf(listOf(other)).forLiveTv(flowOf(playlists)).first().isEmpty())
        fun allowed(user: LiveUserState) = SportsWatchPolicy.allowedChannels(
            all, emptyMap(), SportsWatchRules(user, LiveTvSettings(parentalPin = "1234"), SportsSettings(), emptySet(), emptySet())
        )
        assertSame(other, allowed(LiveUserState())[other.key])
        assertNull(allowed(LiveUserState(hiddenPlaylists = setOf(events.id)))[other.key])
        assertNull(allowed(LiveUserState(lockedGroups = setOf(other.groupId)))[other.key])
    }
}
