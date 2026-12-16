/*
 * Modern Home live preview contributed by ghbarker (2026) for Nuvio + IPTV.
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.withResumed
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.ui.KeepScreenAwake
import com.nuvio.tv.livetv.ui.LivePlayerSurface
import com.nuvio.tv.livetv.ui.LoadingEntryPoint
import com.nuvio.tv.livetv.ui.liveTvChannelVisibility
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal val LocalHomePreview = compositionLocalOf<HomePreview?> { null }

internal class HomePreview(
    val playback: LiveTvPlaybackController,
    val settings: LiveTvSettings,
    val channelKey: String?,
    private val request: (String) -> Unit,
) {
    val active get() = channelKey != null

    /** True opens fullscreen using the existing tune. Focus alone never starts a stream. */
    fun select(channel: LiveChannel, tune: () -> Unit): Boolean {
        if (channelKey == channel.key && playback.state.value.channelKey == channel.key &&
            playback.state.value.error == null) return true
        request(channel.key)
        tune()
        return false
    }

    fun stop() {
        if (active && playback.state.value.channelKey == channelKey) playback.stop()
    }
}

@Composable
internal fun rememberHomePreview(): HomePreview? {
    if (!LocalLiveTvHomeActions.current.onHome) return null
    val context = LocalContext.current
    val entry = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, LoadingEntryPoint::class.java)
    }
    val prefs = entry.liveTvPreferences()
    val settings = prefs.settings.collectAsStateWithLifecycle(initialValue = null).value ?: return null
    if (!settings.showInSidebar || !(settings.keepLiveOnHome || settings.previewHomeChannels)) return null
    val profile by prefs.activeProfileId.collectAsStateWithLifecycle()
    val ready by prefs.activeProfileReady.collectAsStateWithLifecycle()
    if (!ready || profile in settings.homeRowHiddenProfiles) return null
    val playback = entry.liveTvPlayback()
    var requested by remember(playback, profile) {
        val fromGuide = playback.guidePreview?.takeIf { (owner, key) ->
            settings.keepLiveOnHome && owner == profile && playback.sportsProbeChannel?.key == key
        }?.second
        mutableStateOf(fromGuide)
    }
    val current by remember(playback) {
        playback.state.map { it.channelKey }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playback.state.value.channelKey)
    val key = current?.takeIf { it == requested }
    val channel = key?.let { playback.sportsProbeChannel }?.takeIf { it.key == key }
    val visible = if (channel != null) {
        val user by prefs.userState.collectAsStateWithLifecycle(initialValue = null)
        val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
        remember(channel, settings, user, unlocked) {
            user?.let { liveTvChannelVisibility(listOf(channel), it, settings).visible.isNotEmpty() } == true
        }
    } else false
    return remember(playback, settings, profile, key, visible) {
        HomePreview(playback, settings, key.takeIf { visible }) { requested = it }
    }
}

@Composable
internal fun HomePreviewSurface(preview: HomePreview, modifier: Modifier) {
    val playback = preview.playback
    val settings = preview.settings
    val owner = LocalLifecycleOwner.current
    var player by remember(playback) { mutableStateOf(playback.player) }
    DisposableEffect(playback) {
        player = playback.attach()
        onDispose { playback.detach() }
    }
    DisposableEffect(player, settings.muteHomePreview) {
        val output = player
        val volume = output?.volume
        if (settings.muteHomePreview) output?.volume = 0f
        onDispose {
            if (settings.muteHomePreview && output != null && volume != null && playback.player === output) {
                output.volume = volume
            }
        }
    }
    LaunchedEffect(preview.channelKey, settings.homePreviewMinutes, owner) {
        if (settings.homePreviewMinutes > 0) {
            delay(settings.homePreviewMinutes * 60_000L)
            owner.lifecycle.withResumed { preview.stop() }
        }
    }
    KeepScreenAwake(true)
    LivePlayerSurface(
        player = player,
        subtitleAppearance = settings.subtitleAppearance,
        modifier = modifier,
        useSurfaceView = true,
        cornerRadiusPx = with(LocalDensity.current) { 12.dp.toPx() },
        onAttached = { playback.onSurfaceAttached() },
    )
}
