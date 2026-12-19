/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.home

import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePreviewTest {
    private val state = MutableStateFlow(LivePlaybackState())
    private val playback = mockk<LiveTvPlaybackController>(relaxUnitFun = true) {
        every { this@mockk.state } returns this@HomePreviewTest.state
    }
    private val settings = LiveTvSettings()
    private val channel = LiveChannel("a", "p", "Playlist", "News", null, null, null, "g", "Local", 1, "https://example.test/a")
    private val requests = mutableListOf<String>()
    private fun preview(key: String?) = HomePreview(playback, settings, key) { requests.add(it) }

    @Test fun previewScopeEndsWhenLeavingHomeAndCollections() {
        assertTrue(isHomePreviewRoute(Screen.Home.route))
        assertTrue(isHomePreviewRoute(Screen.FolderDetail.route))
        assertFalse(isHomePreviewRoute(Screen.Detail.route))
        assertFalse(isHomePreviewRoute(Screen.Player.route))
        assertFalse(isHomePreviewRoute(Screen.LiveTv.route))
        assertFalse(isHomePreviewRoute(null))
    }

    @Test fun offByDefault() {
        assertFalse(settings.keepLiveOnHome)
        assertFalse(settings.previewHomeChannels)
        assertFalse(settings.muteHomePreview)
        assertEquals(0, settings.homePreviewMinutes)
    }

    @Test fun firstPressTunesAndSecondOpensWithoutAnotherConnection() {
        var tunes = 0
        assertFalse(preview(null).select(channel) { tunes++ })
        state.value = LivePlaybackState(channelKey = "a", isBuffering = true)
        assertTrue(preview("a").select(channel) { tunes++ })
        assertEquals(1, tunes)
        assertEquals(listOf("a"), requests)
    }

    @Test fun changedOrFailedStreamDoesNotOpenTheWrongChannel() {
        state.value = LivePlaybackState(channelKey = "b")
        var tunes = 0
        assertFalse(preview("b").select(channel) { tunes++ })
        assertFalse(preview("a").select(channel) { tunes++ })
        state.value = LivePlaybackState(channelKey = "a", error = "Unavailable")
        assertFalse(preview("a").select(channel) { tunes++ })
        assertEquals(3, tunes)
        state.value = LivePlaybackState(channelKey = "a", error = "Unavailable", reconnectAttempt = 9)
        assertFalse(preview("a").select(channel) { tunes++ })
        assertEquals(4, tunes)
    }

    @Test fun hiddenOrLockedChannelsCannotTuneOrGoFullscreen() {
        state.value = LivePlaybackState(channelKey = "a")
        for (current in listOf(null, "a")) {
            val preview = HomePreview(playback, settings, current, allowed = { false }) { requests.add(it) }
            assertFalse(preview.select(channel) { error("Unexpected tune") })
        }
        assertTrue(requests.isEmpty())
    }

    @Test fun timeoutOnlyStopsTheChannelStillOnHome() {
        state.value = LivePlaybackState(channelKey = "b")
        preview("a").stop()
        preview(null).stop()
        verify(exactly = 0) { playback.stop() }
        preview("b").stop()
        verify(exactly = 1) { playback.stop() }
    }
}
