/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.webhook.*
import com.nuvio.tv.domain.model.isSeriesLikeType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class PlayerWebhookSession(private val scope: CoroutineScope) {
    val events = PlaybackEvents(PlaybackHooks::enqueue)
    private var generation = 0

    fun finish(autoPlay: Boolean) {
        events.finish(autoPlay && PlaybackHooks.options.continuous)
        if (!events.waitingForEpisode) return
        // A failed autoplay must not leave the lights dim indefinitely.
        val expected = ++generation
        scope.launch {
            delay(30_000)
            if (generation == expected && events.waitingForEpisode) events.stop()
        }
    }

    fun stop() {
        generation++
        events.stop()
    }
}

internal fun PlayerRuntimeController.needsWebhookChapters(): Boolean {
    val options = PlaybackHooks.options
    if (!options.enabled || (!options.chapters && !options.credits) || contentId.isNullOrBlank()) return false
    return (options.movies && contentType.equals("movie", true)) ||
        (options.episodes && isSeriesLikeType(contentType))
}

// Reuse the player's actual playhead, never the UI's uncommitted seek preview.
internal fun PlayerRuntimeController.updatePlaybackWebhook(
    playing: Boolean, userPaused: Boolean, position: Long, duration: Long
) {
    val options = PlaybackHooks.options
    if (!options.enabled || contentId.isNullOrBlank() || isPlayingDiscExtra() || _uiState.value.error != null) return
    val name = contentName?.takeIf { it.isNotBlank() } ?: title
    val item = when {
        _playbackTimeline.value.isLive -> PlayingItem(MediaKind.LIVE, contentId, name)
        contentType.equals("movie", true) -> PlayingItem(MediaKind.MOVIE, contentId, name)
        isSeriesLikeType(contentType) -> PlayingItem(
            MediaKind.EPISODE, "$contentId:$currentVideoId:$currentSeason:$currentEpisode",
            currentEpisodeTitle?.takeIf { it.isNotBlank() } ?: name, name, currentSeason, currentEpisode
        )
        else -> return
    }
    webhookSession.events.update(
        options, item, playing, userPaused, position, duration, skipDetectionChapters, skipIntervals
    )
}
