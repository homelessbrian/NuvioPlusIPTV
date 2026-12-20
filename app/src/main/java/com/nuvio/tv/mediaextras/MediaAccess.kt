/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavHostController
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal val LocalMediaAccess = compositionLocalOf<MediaAccess?> { null }

internal class MediaAccess(
    val profile: Int, val videos: Boolean, val music: MusicSession?, val openVideos: () -> Unit,
    /** Opens the Music page; Settings › Music uses it for Integrations, which live on the page. */
    val openMusic: () -> Unit = {},
) {
    var resumeVideo: com.nuvio.tv.youtube.YouTubeHistoryItem? = null
    /** A NuTube video saved in Downloads, to play in NuTube's player when the page opens. */
    var savedVideo: SavedVideoLaunch? = null
    /** A channel (id to name) to open when the NuTube page opens, from a saved video on the Downloads page. */
    var openChannel: Pair<String, String>? = null
}

/** A saved NuTube video handed from the Downloads page to NuTube's player. */
internal class SavedVideoLaunch(val videoId: String, val uri: String, val title: String, val poster: String?, val fromStart: Boolean)

@Composable
internal fun rememberMediaAccess(profile: Int, settings: LiveTvSettings, route: String?, nav: NavHostController): MediaAccess {
    val context = LocalContext.current.applicationContext
    val music = if (settings.musicEnabled) remember(profile) { MusicSession(context, profile) } else null
    if (music != null) {
        DisposableEffect(music) { onDispose { music.close() } }
        // Leaving for the TV home screen pauses music unless Background play is on.
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!settings.musicBackgroundPlay) music.pause() }
        LaunchedEffect(route, settings.musicWhileBrowsing, music) {
            if (route != Screen.Music.route && (!settings.musicWhileBrowsing || route == Screen.Player.route ||
                    route == Screen.LiveTvPlayer.route || route == Screen.LiveTvMultiview.route ||
                    route == Screen.SportsMultiview.route)) music.pause()
        }
        if (music.playing || music.online != null) LaunchedEffect(music) {
            context.livePlayback().state.map { it.isPlaying }.distinctUntilChanged().collect {
                if (it) music.pause()
            }
        }
    }
    return remember(profile, settings.videosEnabled, music, nav) {
        MediaAccess(
            profile, VIDEOS_AVAILABLE && settings.videosEnabled, music,
            openVideos = { nav.navigate(Screen.Videos.route) { launchSingleTop = true } },
            openMusic = { nav.navigate(Screen.Music.route) { launchSingleTop = true } },
        )
    }
}

internal fun Context.livePlayback() =
    EntryPointAccessors.fromApplication(applicationContext, CalendarEntryPoint::class.java).liveTvPlayback()

@Composable
internal fun MediaDestination(video: Boolean, nav: NavHostController) {
    val access = LocalMediaAccess.current
    if (access == null || (if (video) !access.videos else access.music == null)) {
        LaunchedEffect(nav) {
            val expected = if (video) Screen.Videos.route else Screen.Music.route
            if (nav.currentDestination?.route == expected && !nav.popBackStack()) {
                nav.navigate(Screen.Settings.route) { popUpTo(expected) { inclusive = true } }
            }
        }
        return
    }
    // Music and NuTube highlight in the Appearance accent colour, like the Modern pages.
    com.nuvio.tv.livetv.mui.MuiSyncColors()
    key(access.profile) {
        if (video) VideoScreen(access.profile) { access.music?.pause() }
        else FullMusicScreen(requireNotNull(access.music))
    }
}
