/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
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
import androidx.media3.common.Player
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.nuvio.tv.ui.navigation.Screen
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
    private val allowed: (LiveChannel) -> Boolean = { true },
    private val request: (String) -> Unit,
) {
    val active get() = channelKey != null
    var rowHero by mutableStateOf<LiveHero?>(null)


    /** True opens fullscreen using the existing tune. Focus alone never starts a stream. */
    fun select(channel: LiveChannel, tune: () -> Unit): Boolean {
        if (!allowed(channel)) return false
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

// Keep a single lease, mute state and deadline across Home → folder → Home.
// Only Modern Home can start the session. A folder never imports a Guide tune.
internal fun isHomePreviewRoute(route: String?): Boolean =
    route == Screen.Home.route || route == Screen.FolderDetail.route

private class PreviewSession {
    var started by mutableStateOf(false)
}

private val LocalSession = compositionLocalOf<PreviewSession?> { null }
private val LocalPreviewOwner = compositionLocalOf<androidx.lifecycle.LifecycleOwner?> { null }
private val LocalPreviewPlayer = compositionLocalOf<Player?> { null }

@Composable
internal fun HomePreviewHost(navController: NavHostController, content: @Composable () -> Unit) {
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val session = if (isHomePreviewRoute(route)) remember(navController) { PreviewSession() } else null
    val preview = if (session?.started == true) previewForProfile(route == Screen.Home.route) else null
    val player = if (preview?.active == true) retainPreview(preview) else null
    CompositionLocalProvider(
        LocalSession provides session,
        LocalPreviewOwner provides entry,
        LocalPreviewPlayer provides player,
        LocalHomePreview provides preview,
        content = content,
    )
}

@Composable
internal fun rememberHomePreview(): HomePreview? {
    // During a navigation fade, both destinations can be composed. Only one owns the surface.
    val session = LocalSession.current ?: return null
    if (LocalLifecycleOwner.current !== LocalPreviewOwner.current) return null
    if (!session.started && LocalLiveTvHomeActions.current.onHome) SideEffect { session.started = true }
    return LocalHomePreview.current
}

@Composable
private fun previewForProfile(onHome: Boolean): HomePreview? {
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
            onHome && settings.keepLiveOnHome && owner == profile && playback.sportsProbeChannel?.key == key
        }?.second
        mutableStateOf(fromGuide)
    }
    val current by remember(playback) {
        playback.state.map { it.channelKey }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = playback.state.value.channelKey)
    val key = current?.takeIf { it == requested }
    val channel = key?.let { playback.sportsProbeChannel }?.takeIf { it.key == key }
    val user = prefs.userState.collectAsStateWithLifecycle(initialValue = null)
    val unlocked by ParentalControls.unlocked.collectAsStateWithLifecycle()
    val allowed = remember(settings, profile, user) {
        { candidate: LiveChannel ->
            prefs.activeProfileReady.value && prefs.activeProfileId.value == profile &&
                user.value?.let { liveTvChannelVisibility(listOf(candidate), it, settings).visible.isNotEmpty() } == true
        }
    }
    val visible = remember(channel, allowed, user.value, unlocked) { channel != null && allowed(channel) }
    return remember(playback, settings, allowed, key, visible) {
        HomePreview(playback, settings, key.takeIf { visible }, allowed) { requested = it }
    }
}

@Composable
private fun retainPreview(preview: HomePreview): Player? {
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
    return player
}

@Composable
internal fun HomePreviewSurface(preview: HomePreview, modifier: Modifier) {
    val playback = preview.playback
    val settings = preview.settings
    val player = LocalPreviewPlayer.current
    Box(modifier, contentAlignment = Alignment.Center) {
        LivePlayerSurface(
            player = player,
            subtitleAppearance = settings.subtitleAppearance,
            modifier = Modifier.fillMaxSize(),
            useSurfaceView = true,
            cornerRadiusPx = with(LocalDensity.current) { 12.dp.toPx() },
            onAttached = { playback.onSurfaceAttached() },
            channelChanging = com.nuvio.tv.livetv.ui.rememberChannelChanging(playback),
        )
        PreviewStatus(playback)
    }
}

@Composable
private fun PreviewStatus(playback: LiveTvPlaybackController) {
    val state by playback.state.collectAsStateWithLifecycle()
    // A terminal failure retains the last attempt number. Only a fresh buffering
    // event clears the error and indicates another retry is actually underway.
    val failed = state.error != null
    val loading = state.isBuffering && (!state.hasRenderedVideoFrame || state.reconnectAttempt > 0)
    if (!failed && !loading) return
    Box(Modifier.fillMaxSize().background(Color.Black, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        if (failed) {
            Text(stringResource(R.string.home_live_error), Modifier.padding(20.dp), color = Color.White)
        } else {
            CircularProgressIndicator(Modifier.size(32.dp), color = Color.White)
        }
    }
}
