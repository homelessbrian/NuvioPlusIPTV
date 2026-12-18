/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicSettingsScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.music

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(120)
        runCatching { firstFocus.requestFocus() }
    }
    MuiSidePanel(
        title = stringResource(R.string.music_settings_screen_title),
        subtitle = stringResource(R.string.music_settings_subtitle),
        onClose = onClose,
    ) {
        MusicSettingsBody(
            first = firstFocus,
            choice = { title, detail, options, selected, onSelect, requester ->
                MuiChoiceRow(title, detail, options, selected, onSelect, requester = requester)
            },
            group = { title, content -> MuiSettingsGroup(title = title, content = content) },
        )
    }
}

/**
 * Every Music option, drawn by [choice] and [group] so the drawer on the Music page (Modern rows) and the Music
 * category in Settings (Nuvio rows) show the same list and write the same saved values.
 */
@Composable
internal fun MusicSettingsBody(
    first: FocusRequester?,
    choice: @Composable (String, String?, List<String>, Int, (Int) -> Unit, FocusRequester?) -> Unit,
    group: @Composable (String, @Composable ColumnScope.() -> Unit) -> Unit,
) {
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

    LaunchedEffect(Unit) {
        MusicSettings.init(context)
    }

    Column {
        group("Playback") {
            choice(
                stringResource(R.string.music_settings_audio_quality), audioQuality.detail,
                MusicAudioQuality.entries.map { it.label }, MusicAudioQuality.entries.indexOf(audioQuality),
                { MusicPlayer.setAudioQuality(MusicAudioQuality.entries[it]) }, first
            )
            choice(
                stringResource(R.string.music_settings_autoplay), stringResource(R.string.music_settings_detail_radio),
                listOf("Off", "On"), if (autoplay) 1 else 0,
                { MusicPlayer.setAutoplay(it == 1) }, null
            )
            choice(
                stringResource(R.string.music_settings_track_transition), stringResource(R.string.music_settings_detail_gapless),
                listOf("Gapless", "Fade 2s", "Fade 4s"),
                when (fadeSeconds) {
                    2 -> 1
                    4 -> 2
                    else -> 0
                },
                { MusicPlayer.setFadeSeconds(if (it == 0) 0 else it * 2) }, null
            )
            choice(
                stringResource(R.string.music_settings_skip_silence), stringResource(R.string.music_settings_detail_skip_silence),
                listOf("Off", "On"), if (skipSilence) 1 else 0,
                { MusicPlayer.setSkipSilence(it == 1) }, null
            )
        }

        val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        group("Sound") {
            choice(
                stringResource(R.string.music_settings_playback_speed), stringResource(R.string.music_settings_detail_lyrics_speed),
                speeds.map(::speedLabel), speeds.indexOf(playbackSpeed).coerceAtLeast(0),
                { MusicPlayer.setPlaybackSpeed(speeds[it]) }, null
            )
            choice(
                stringResource(R.string.music_settings_equalizer),
                if (equalizerAvailable) stringResource(R.string.music_settings_applied) else stringResource(R.string.music_settings_unsupported),
                MusicEqualizerPreset.entries.map { it.label }, MusicEqualizerPreset.entries.indexOf(equalizerPreset),
                { MusicPlayer.setEqualizerPreset(MusicEqualizerPreset.entries[it]) }, null
            )
        }

        group("Downloads") {
            choice(
                stringResource(R.string.music_settings_download_quality), "${downloadQuality.detail} · applies to new downloads.",
                MusicAudioQuality.entries.map { it.label }, MusicAudioQuality.entries.indexOf(downloadQuality),
                { MusicSettings.setDownloadQuality(MusicAudioQuality.entries[it]) }, null
            )
            choice(
                stringResource(R.string.music_settings_wifi_only),
                if (wifiOnlyDownloads) stringResource(R.string.music_settings_downloads_wait) else stringResource(R.string.music_settings_downloads_mobile),
                listOf("Off", "On"), if (wifiOnlyDownloads) 1 else 0,
                { MusicSettings.setWifiOnlyDownloads(it == 1) }, null
            )
        }

        val timerOptions = listOf<Int?>(null, 15, 30, 45, 60, 90)
        val remaining = playback.sleepTimerRemainingMs
        group("Timer") {
            choice(
                stringResource(R.string.music_settings_sleep_timer),
                if (playback.sleepTimerMinutes != null && remaining != null) {
                    stringResource(R.string.music_settings_pauses_in, formatMusicTime(remaining))
                } else {
                    stringResource(R.string.music_settings_pauses_after)
                },
                timerOptions.map { if (it == null) "Off" else "${it}m" },
                timerOptions.indexOf(playback.sleepTimerMinutes).coerceAtLeast(0),
                { MusicPlayer.setSleepTimer(timerOptions[it]) }, null
            )
        }
    }
}

private fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"
