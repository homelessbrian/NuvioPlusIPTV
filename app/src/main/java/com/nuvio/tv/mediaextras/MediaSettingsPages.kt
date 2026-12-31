package com.nuvio.tv.mediaextras

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.ui.screens.settings.unlessHeadings
import com.nuvio.tv.R
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.ui.screens.settings.ChoicePageLine
import com.nuvio.tv.ui.screens.settings.ChoiceRow
import com.nuvio.tv.ui.screens.settings.SettingChoices
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.screens.settings.SettingsDetailHeader
import com.nuvio.tv.ui.screens.settings.SettingsGroupCard
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/**
 * Settings › Music and Settings › NuTube: the pages for the two media sections, below Sports. Each has its on/off
 * switch and every option the section's own gear button shows (same saved values), in Nuvio's settings look.
 */
private val MUSIC_CHOICES = listOf(
    R.string.music_settings_audio_quality to "media:music/audio_quality",
    R.string.music_settings_autoplay to "media:music/autoplay",
    R.string.music_settings_track_transition to "media:music/fade_seconds",
    R.string.music_settings_skip_silence to "media:music/skip_silence",
    R.string.music_settings_playback_speed to "media:music/playback_speed",
    R.string.music_settings_equalizer to "media:music/equalizer_preset",
    R.string.music_settings_download_quality to "media:music/download_quality",
)

@Composable
fun MusicSettingsCategoryContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val prefs = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java).liveTvPreferences() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val scope = rememberCoroutineScope()
    fun update(t: (LiveTvSettings) -> LiveTvSettings) = scope.launch { prefs.updateSettings(t) }
    val rowFocus = initialFocusRequester.unlessHeadings()

    SettingChoices {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            SettingsDetailHeader(
                title = stringResource(R.string.media_music_enabled),
                subtitle = stringResource(R.string.media_music_hint)
            )
            ChoicePageLine(remember {
                listOf("live/music_enabled", "live/music_while_browsing", "live/music_background_play") +
                    com.nuvio.tv.settings.sharing.SharingCatalog.byOwner["media:music"].orEmpty().map { it.id }
            })
            SettingsGroupCard {
                ChoiceRow(stringResource(R.string.media_music_enabled), "live/music_enabled") {
                    SettingsToggleRow(
                        title = stringResource(R.string.media_music_enabled),
                        subtitle = stringResource(R.string.media_music_hint),
                        checked = s.musicEnabled,
                        onToggle = { update { it.copy(musicEnabled = !it.musicEnabled) } },
                        modifier = if (rowFocus != null) Modifier.focusRequester(rowFocus) else Modifier
                    )
                }
                if (s.musicEnabled) {
                    ChoiceRow(stringResource(R.string.media_music_while_browsing), "live/music_while_browsing") {
                        SettingsToggleRow(
                            title = stringResource(R.string.media_music_while_browsing),
                            subtitle = stringResource(R.string.media_browse_hint),
                            checked = s.musicWhileBrowsing,
                            onToggle = { update { it.copy(musicWhileBrowsing = !it.musicWhileBrowsing) } }
                        )
                    }
                    ChoiceRow(stringResource(R.string.media_music_background_play), "live/music_background_play") {
                        SettingsToggleRow(
                            title = stringResource(R.string.media_music_background_play),
                            subtitle = stringResource(R.string.media_music_background_play_hint),
                            checked = s.musicBackgroundPlay,
                            onToggle = { update { it.copy(musicBackgroundPlay = !it.musicBackgroundPlay) } }
                        )
                    }
                }
            }
            // The switch can update before the profile session arrives. Opening Settings
            // must not start the Music account, player or library.
            val session = LocalMediaAccess.current?.music
            if (s.musicEnabled && session != null) {
                key(session) {
                    com.nuvio.tv.music.MusicSettingsBody(
                        profile = session.profile,
                        runtime = session.online,
                        first = null,
                        choice = { title, detail, options, selected, onSelect, _ ->
                            // The sleep timer is not saved, so it has no choice of who it is for.
                            val key = MUSIC_CHOICES.firstOrNull { context.getString(it.first) == title }?.second
                            ChoiceRow(title, *listOfNotNull(key).toTypedArray()) {
                                SettingsActionRow(
                                    title = title,
                                    subtitle = detail,
                                    value = options.getOrElse(selected) { "" },
                                    onClick = { if (options.isNotEmpty()) onSelect((selected + 1) % options.size) }
                                )
                            }
                        },
                        group = { title, content -> SettingsGroupCard(title = title, content = content) },
                    )
                }
                // Where downloaded songs are saved: Settings › Downloads.
                // Last.fm, music sources and your own server, like the Music page's ⚙. They open on the Music page.
                val access = LocalMediaAccess.current
                SettingsGroupCard(title = stringResource(R.string.music_integrations_title)) {
                    SettingsActionRow(
                        title = stringResource(R.string.music_integrations_title),
                        subtitle = stringResource(R.string.music_integrations_subtitle),
                        onClick = {
                            com.nuvio.tv.music.MusicLaunch.openIntegrations()
                            access?.openMusic?.invoke()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun NuTubeSettingsCategoryContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val prefs = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java).liveTvPreferences() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val scope = rememberCoroutineScope()
    NuTubeSettingsInline(
        enabled = s.videosEnabled,
        onEnabledChange = { scope.launch { prefs.updateSettings { it.copy(videosEnabled = !it.videosEnabled) } } },
        initialFocusRequester = initialFocusRequester.unlessHeadings(),
    )
}
