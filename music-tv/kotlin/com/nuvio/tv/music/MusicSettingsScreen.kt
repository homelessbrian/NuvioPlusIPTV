/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicSettingsScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.music

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiChoiceRow
import com.nuvio.tv.livetv.mui.MuiSettingsGroup
import com.nuvio.tv.livetv.mui.MuiSidePanel

/**
 * Playback, sound and timer preferences for the Music section, in the Modern drawer from the right (like the other
 * pages' settings). Left/Right (or OK) change a value, Up/Down move between rows, Back closes.
 */
@Composable
internal fun MusicSettingsScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val audioQuality by MusicSettings.audioQuality.collectAsState()
    val autoplay by MusicSettings.autoplay.collectAsState()
    val skipSilence by MusicSettings.skipSilence.collectAsState()
    val playbackSpeed by MusicSettings.playbackSpeed.collectAsState()
    val fadeSeconds by MusicSettings.fadeSeconds.collectAsState()
    val equalizerPreset by MusicSettings.equalizerPreset.collectAsState()
    val equalizerAvailable by MusicEqualizer.available.collectAsState()
    val downloadQuality by MusicSettings.downloadQuality.collectAsState()
    val wifiOnlyDownloads by MusicSettings.wifiOnlyDownloads.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        MusicSettings.init(context)
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120)
        runCatching { firstFocus.requestFocus() }
    }

    MuiSidePanel(
        title = stringResource(R.string.music_settings_screen_title),
        subtitle = stringResource(R.string.music_settings_subtitle),
        onClose = onClose,
    ) {
        Column {
            MuiSettingsGroup(title = "Playback") {
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_audio_quality),
                    detail = audioQuality.detail,
                    options = MusicAudioQuality.entries.map { it.label },
                    selectedIndex = MusicAudioQuality.entries.indexOf(audioQuality),
                    onSelect = { MusicPlayer.setAudioQuality(MusicAudioQuality.entries[it]) },
                    requester = firstFocus,
                )
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_autoplay),
                    detail = stringResource(R.string.music_settings_detail_radio),
                    options = listOf("Off", "On"),
                    selectedIndex = if (autoplay) 1 else 0,
                    onSelect = { MusicPlayer.setAutoplay(it == 1) },
                )
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_track_transition),
                    detail = stringResource(R.string.music_settings_detail_gapless),
                    options = listOf("Gapless", "Fade 2s", "Fade 4s"),
                    selectedIndex = when (fadeSeconds) {
                        2 -> 1
                        4 -> 2
                        else -> 0
                    },
                    onSelect = { MusicPlayer.setFadeSeconds(if (it == 0) 0 else it * 2) },
                )
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_skip_silence),
                    detail = stringResource(R.string.music_settings_detail_skip_silence),
                    options = listOf("Off", "On"),
                    selectedIndex = if (skipSilence) 1 else 0,
                    onSelect = { MusicPlayer.setSkipSilence(it == 1) },
                )
            }

            val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
            MuiSettingsGroup(title = "Sound") {
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_playback_speed),
                    detail = stringResource(R.string.music_settings_detail_lyrics_speed),
                    options = speeds.map(::speedLabel),
                    selectedIndex = speeds.indexOf(playbackSpeed).coerceAtLeast(0),
                    onSelect = { MusicPlayer.setPlaybackSpeed(speeds[it]) },
                )
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_equalizer),
                    detail = if (equalizerAvailable) {
                        stringResource(R.string.music_settings_applied)
                    } else {
                        stringResource(R.string.music_settings_unsupported)
                    },
                    options = MusicEqualizerPreset.entries.map { it.label },
                    selectedIndex = MusicEqualizerPreset.entries.indexOf(equalizerPreset),
                    onSelect = { MusicPlayer.setEqualizerPreset(MusicEqualizerPreset.entries[it]) },
                )
            }

            MuiSettingsGroup(title = "Downloads") {
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_download_quality),
                    detail = "${downloadQuality.detail} · applies to new downloads.",
                    options = MusicAudioQuality.entries.map { it.label },
                    selectedIndex = MusicAudioQuality.entries.indexOf(downloadQuality),
                    onSelect = { MusicSettings.setDownloadQuality(MusicAudioQuality.entries[it]) },
                )
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_wifi_only),
                    detail = if (wifiOnlyDownloads) {
                        stringResource(R.string.music_settings_downloads_wait)
                    } else {
                        stringResource(R.string.music_settings_downloads_mobile)
                    },
                    options = listOf("Off", "On"),
                    selectedIndex = if (wifiOnlyDownloads) 1 else 0,
                    onSelect = { MusicSettings.setWifiOnlyDownloads(it == 1) },
                )
            }

            val timerOptions = listOf<Int?>(null, 15, 30, 45, 60, 90)
            val remaining = playback.sleepTimerRemainingMs
            MuiSettingsGroup(title = "Timer") {
                MuiChoiceRow(
                    title = stringResource(R.string.music_settings_sleep_timer),
                    detail = if (playback.sleepTimerMinutes != null && remaining != null) {
                        stringResource(R.string.music_settings_pauses_in, formatMusicTime(remaining))
                    } else {
                        stringResource(R.string.music_settings_pauses_after)
                    },
                    options = timerOptions.map { if (it == null) "Off" else "${it}m" },
                    selectedIndex = timerOptions.indexOf(playback.sleepTimerMinutes).coerceAtLeast(0),
                    onSelect = { MusicPlayer.setSleepTimer(timerOptions[it]) },
                )
            }
        }
    }
}

private fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"
