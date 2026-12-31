/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import com.nuvio.tv.livetv.mui.muiScreenBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.LocalForkPageInset
import com.nuvio.tv.ui.screens.settings.YouTubeSettingsContent
import com.nuvio.tv.youtube.*

internal const val VIDEOS_AVAILABLE = true

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface VideoDependencies {
    fun playerSettings(): PlayerSettingsDataStore
}

private class VideoOwner : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

@Composable
internal fun VideoScreen(profile: Int, pauseMusic: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val app = context.applicationContext
    val owner = remember(profile) { VideoOwner() }
    var ready by remember(owner) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(owner) {
        try {
            withContext(Dispatchers.IO) { YouTubeAccountScopes.open(app, profile, owner) }
            ready = true
            awaitCancellation()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ready = false
        } finally {
            owner.viewModelStore.clear()
            withContext(Dispatchers.IO + NonCancellable) { YouTubeAccountScopes.leaveVideos(app, profile, owner) }
        }
    }
    if (ready != true) {
        Box(Modifier.fillMaxSize().muiScreenBackground(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(stringResource(if (ready == false) R.string.nutube_set_open_failed else R.string.nutube_set_loading), color = Color.White)
        }
        return
    }
    val feed = viewModel<YouTubeViewModel>(viewModelStoreOwner = owner) {
        val dependencies = EntryPointAccessors.fromApplication(app, VideoDependencies::class.java)
        YouTubeViewModel(app, dependencies.playerSettings())
    }
    val account = viewModel<YouTubeAccountViewModel>(viewModelStoreOwner = owner) { YouTubeAccountViewModel(app) }
    var settings by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<YtPlayable?>(null) }
    val currentPause by rememberUpdatedState(pauseMusic)

    fun play(item: YtPlayable) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        currentPause()
        context.livePlayback().stop()
        playing = item
    }

    val access = LocalMediaAccess.current
    // From the Downloads page: a saved video to play (from its file), or its channel to open.
    LaunchedEffect(feed) {
        access?.openChannel?.let { (id, name) ->
            access.openChannel = null
            feed.openChannel(id, name)
        }
        val saved = access?.savedVideo ?: return@LaunchedEffect
        access.savedVideo = null
        access.resumeVideo = null
        // The page has only just opened: play once it's in front (play() ignores a page that isn't).
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        play(YtPlayable(saved.uri, saved.title, saved.poster, saved.videoId, saved = true, fromStart = saved.fromStart))
    }
    LaunchedEffect(feed) {
        val entry = access?.resumeVideo ?: return@LaunchedEffect
        access.resumeVideo = null
        val card = YtItem(YtKind.VIDEO, entry.videoId, entry.title, entry.channel,
            thumbnail = entry.poster, badge = null, isLive = false, channelId = null,
            percentWatched = entry.percent,
            source = com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem.fromIds(entry.videoId, null))
        feed.activate(card, listOf(card), ::play)
    }
    val video = playing
    when {
        video != null -> {
            val details = viewModel<YouTubePlayerViewModel>(viewModelStoreOwner = owner) { YouTubePlayerViewModel(app) }
            if (video.isShorts && !video.isLive) ShortsPlayer(video, feed, details, onPlay = ::play, onClose = { playing = null })
            else VideoPlayer(video, feed, details, onPlay = ::play, onClose = { playing = null })
        }
        else -> androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().muiScreenBackground()) {
          // The NuTube page stays drawn behind its settings panel (it used to go black).
          CompositionLocalProvider(LocalForkPageInset provides 0.dp) {
            YouTubeScreen(onPlay = ::play, onOpenSettings = { settings = true }, viewModel = feed, accountViewModel = account, settingsOpen = settings)
          }
          if (settings) {
            val first = remember { FocusRequester() }
            // The tab order or the new-word box is open: Back closes that first.
            val inner = remember { mutableStateOf<(() -> Unit)?>(null) }
            com.nuvio.tv.livetv.mui.MuiSidePanel(
                title = stringResource(R.string.media_videos_enabled),
                subtitle = stringResource(R.string.nutube_set_drawer_sub),
                onClose = { inner.value?.invoke() ?: run { settings = false } },
            ) {
                YouTubeSettingsContent(account, initialFocusRequester = first, drawer = true, drawerBack = inner)
                // The problem report used to be a bug button in the top bar.
                com.nuvio.tv.livetv.mui.MuiSettingsGroup {
                    com.nuvio.tv.livetv.mui.MuiActionRow(
                        title = stringResource(R.string.nutube_send_debug_report),
                        subtitle = null,
                        onClick = { settings = false; report = true },
                    )
                }
            }
            LaunchedEffect(first) { kotlinx.coroutines.delay(120); runCatching { first.requestFocus() } }
          }
        }
    }
    if (report) com.nuvio.tv.livetv.ui.LoadReportDialog(onDismiss = { report = false })
}


/**
 * Settings › NuTube: the on/off switch and every NuTube option inline, in Nuvio's own settings look. Opens the same
 * account scope as the NuTube page while it is shown (and gives it back when you leave), so signing in works here too.
 */
@Composable
internal fun NuTubeSettingsInline(
    enabled: Boolean,
    onEnabledChange: () -> Unit,
    initialFocusRequester: FocusRequester?,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val profile = LocalMediaAccess.current?.profile
    val owner = remember(profile) { VideoOwner() }
    var ready by remember(owner, enabled) { mutableStateOf(false) }
    if (enabled && profile != null) {
        LaunchedEffect(owner) {
            try {
                withContext(Dispatchers.IO) { YouTubeAccountScopes.open(app, profile, owner) }
                ready = true
                awaitCancellation()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ready = false
            } finally {
                owner.viewModelStore.clear()
                withContext(Dispatchers.IO + NonCancellable) { YouTubeAccountScopes.leaveVideos(app, profile, owner) }
            }
        }
    }
    com.nuvio.tv.ui.screens.settings.SettingChoices {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md)
        ) {
            com.nuvio.tv.ui.screens.settings.SettingsDetailHeader(
                title = stringResource(R.string.media_videos_enabled),
                subtitle = stringResource(R.string.media_videos_hint)
            )
            com.nuvio.tv.ui.screens.settings.ChoicePageLine(
                listOf("live/videos_enabled") + com.nuvio.tv.ui.screens.settings.NUTUBE_CHOICE_KEYS
            )
            com.nuvio.tv.ui.screens.settings.SettingsGroupCard {
                com.nuvio.tv.ui.screens.settings.ChoiceRow(stringResource(R.string.media_videos_enabled), "live/videos_enabled") {
                    com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
                        title = stringResource(R.string.media_videos_enabled),
                        subtitle = stringResource(R.string.media_videos_hint),
                        checked = enabled,
                        onToggle = onEnabledChange,
                        modifier = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
                    )
                }
            }
            if (enabled && ready) {
                val account = viewModel<YouTubeAccountViewModel>(viewModelStoreOwner = owner) { YouTubeAccountViewModel(app) }
                YouTubeSettingsContent(account)
            }
        }
    }
}
