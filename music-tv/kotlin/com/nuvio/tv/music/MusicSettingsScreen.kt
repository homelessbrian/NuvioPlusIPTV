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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiActionRow
import com.nuvio.tv.livetv.mui.MuiChoiceRow
import com.nuvio.tv.livetv.mui.MuiSettingsGroup
import com.nuvio.tv.livetv.mui.MuiSidePanel
import com.nuvio.tv.livetv.mui.MuiSwitchRow

/**
 * Playback, sound and timer preferences for the Music section, in the Modern drawer from the right (like the other
 * pages' settings). Left/Right (or OK) change a value, Up/Down move between rows, Back closes.
 */
@Composable
internal fun MusicSettingsScreen(onClose: () -> Unit, onOpenIntegrations: () -> Unit) {
    val runtime = MusicRuntime.current ?: return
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
            profile = runtime.profile,
            runtime = runtime,
            first = firstFocus,
            choice = { title, detail, options, selected, onSelect, requester ->
                MuiChoiceRow(title, detail, options, selected, onSelect, requester = requester)
            },
            group = { title, content -> MuiSettingsGroup(title = title, content = content) },
        )
        // Where downloaded songs are saved (with every other download unless they get a folder of their own).
        MuiSettingsGroup(title = stringResource(R.string.nutube_dl_downloads)) {
            com.nuvio.tv.youtube.VideoFolderSetting(songs = true) { value, open ->
                MuiActionRow(
                    title = stringResource(R.string.music_dl_save_songs_to),
                    subtitle = stringResource(R.string.music_dl_save_songs_hint),
                    onClick = open,
                    value = value,
                )
            }
        }
        // The same two switches Settings › Music has (synced Live TV settings), so both places match.
        MusicBrowseSwitches()
        // Last.fm, music sources and your own server (Navidrome, WebDAV): they used to sit in the tab row.
        MuiSettingsGroup(title = stringResource(R.string.music_integrations_title)) {
            MuiActionRow(
                title = stringResource(R.string.music_integrations_title),
                subtitle = stringResource(R.string.music_integrations_subtitle),
                onClick = onOpenIntegrations,
            )
        }
    }
}

/** Set by Settings › Music's Integrations row; the Music page opens on Integrations once. */
internal object MusicLaunch {
    @Volatile private var integrations = false
    fun openIntegrations() { integrations = true }
    fun takeIntegrations(): Boolean = integrations.also { integrations = false }
}

/** "Keep playing while browsing" and "Background play", the same saved values as Settings › Music. */
@Composable
private fun MusicBrowseSwitches() {
    val context = LocalContext.current
    val prefs = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.calendar.CalendarEntryPoint::class.java
        ).liveTvPreferences()
    }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = com.nuvio.tv.livetv.model.LiveTvSettings())
    val scope = rememberCoroutineScope()
    MuiSettingsGroup {
        MuiSwitchRow(
            title = stringResource(R.string.media_music_while_browsing),
            subtitle = stringResource(R.string.media_browse_hint),
            checked = s.musicWhileBrowsing,
            onToggle = { scope.launch { prefs.updateSettings { it.copy(musicWhileBrowsing = !it.musicWhileBrowsing) } } },
        )
        MuiSwitchRow(
            title = stringResource(R.string.media_music_background_play),
            subtitle = stringResource(R.string.media_music_background_play_hint),
            checked = s.musicBackgroundPlay,
            onToggle = { scope.launch { prefs.updateSettings { it.copy(musicBackgroundPlay = !it.musicBackgroundPlay) } } },
        )
    }
}

/**
 * Every Music option, drawn by [choice] and [group] so the drawer on the Music page (Modern rows) and the Music
 * category in Settings (Nuvio rows) show the same list and write the same saved values.
 */
@Composable
internal fun MusicSettingsBody(
    profile: Int,
    runtime: MusicRuntime?,
    first: FocusRequester?,
    choice: @Composable (String, String?, List<String>, Int, (Int) -> Unit, FocusRequester?) -> Unit,
    group: @Composable (String, @Composable ColumnScope.() -> Unit) -> Unit,
) {
    val context = LocalContext.current

    // Music is attached lazily on the first visit to the Music tab. Until then
    // edit the same per-profile preferences without accessing the global player.
    val settings = remember(profile, runtime) {
        runtime?.musicSettings ?: MusicSettingsStore(profile)
    }
    LaunchedEffect(settings) { settings.init(context) }
    fun player() = runtime?.takeIf { it === MusicRuntime.current }?.musicPlayer

    val audioQuality by settings.audioQuality.collectAsState()
    val autoplay by settings.autoplay.collectAsState()
    val skipSilence by settings.skipSilence.collectAsState()
    val playbackSpeed by settings.playbackSpeed.collectAsState()
    val fadeSeconds by settings.fadeSeconds.collectAsState()
    val equalizerPreset by settings.equalizerPreset.collectAsState()
    val equalizerAvailable = runtime?.musicEqualizer?.available?.collectAsState()?.value == true
    val downloadQuality by settings.downloadQuality.collectAsState()
    val wifiOnlyDownloads by settings.wifiOnlyDownloads.collectAsState()

    Column {
        group("Playback") {
            choice(
                stringResource(R.string.music_settings_audio_quality), audioQuality.detail,
                MusicAudioQuality.entries.map { it.label }, MusicAudioQuality.entries.indexOf(audioQuality),
                {
                    val value = MusicAudioQuality.entries[it]
                    player()?.setAudioQuality(value) ?: settings.setAudioQuality(value)
                }, first
            )
            choice(
                stringResource(R.string.music_settings_autoplay), stringResource(R.string.music_settings_detail_radio),
                listOf("Off", "On"), if (autoplay) 1 else 0,
                { player()?.setAutoplay(it == 1) ?: settings.setAutoplay(it == 1) }, null
            )
            choice(
                stringResource(R.string.music_settings_track_transition), stringResource(R.string.music_settings_detail_gapless),
                listOf("Gapless", "Fade 2s", "Fade 4s"),
                when (fadeSeconds) {
                    2 -> 1
                    4 -> 2
                    else -> 0
                },
                {
                    val value = if (it == 0) 0 else it * 2
                    player()?.setFadeSeconds(value) ?: settings.setFadeSeconds(value)
                }, null
            )
            choice(
                stringResource(R.string.music_settings_skip_silence), stringResource(R.string.music_settings_detail_skip_silence),
                listOf("Off", "On"), if (skipSilence) 1 else 0,
                { player()?.setSkipSilence(it == 1) ?: settings.setSkipSilence(it == 1) }, null
            )
        }

        val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        group("Sound") {
            choice(
                stringResource(R.string.music_settings_playback_speed), stringResource(R.string.music_settings_detail_lyrics_speed),
                speeds.map(::speedLabel), speeds.indexOf(playbackSpeed).coerceAtLeast(0),
                { player()?.setPlaybackSpeed(speeds[it]) ?: settings.setPlaybackSpeed(speeds[it]) }, null
            )
            choice(
                stringResource(R.string.music_settings_equalizer),
                if (equalizerAvailable) stringResource(R.string.music_settings_applied) else stringResource(R.string.music_settings_unsupported),
                MusicEqualizerPreset.entries.map { it.label }, MusicEqualizerPreset.entries.indexOf(equalizerPreset),
                {
                    val value = MusicEqualizerPreset.entries[it]
                    player()?.setEqualizerPreset(value) ?: settings.setEqualizerPreset(value)
                }, null
            )
        }

        group("Downloads") {
            choice(
                stringResource(R.string.music_settings_download_quality), "${downloadQuality.detail} · applies to new downloads.",
                MusicAudioQuality.entries.map { it.label }, MusicAudioQuality.entries.indexOf(downloadQuality),
                { settings.setDownloadQuality(MusicAudioQuality.entries[it]) }, null
            )
            choice(
                stringResource(R.string.music_settings_wifi_only),
                if (wifiOnlyDownloads) stringResource(R.string.music_settings_downloads_wait) else stringResource(R.string.music_settings_downloads_mobile),
                listOf("Off", "On"), if (wifiOnlyDownloads) 1 else 0,
                { settings.setWifiOnlyDownloads(it == 1) }, null
            )
        }

        // The sleep timer belongs to a live player and is never saved.
        val playback = runtime?.musicPlayer?.state?.collectAsState()?.value ?: return@Column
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
                { player()?.setSleepTimer(timerOptions[it]) }, null
            )
        }
    }
}

private fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"
