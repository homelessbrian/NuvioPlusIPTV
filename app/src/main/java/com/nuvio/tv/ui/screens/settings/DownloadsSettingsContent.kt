package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.music.MusicAudioQuality
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists the global ON/OFF toggle for Downloads (default true; turning OFF hides download UI everywhere). */
internal object DownloadsPrefs {
    private const val PREFS_NAME = "nuvio_tv_downloads_prefs"
    private const val KEY_ENABLED = "enabled"

    @Volatile private var prefs: SharedPreferences? = null
    private val _enabled = MutableStateFlow(true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _enabled.value = sp.getBoolean(KEY_ENABLED, true)
            prefs = sp
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        ensureLoaded(context)
        _enabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_ENABLED, enabled)?.apply()
    }
}

/*
 * Settings › Downloads (board T2): every download choice in one place. Where movies, NuTube videos and songs are
 * saved, NuTube's video quality and Music's song quality, and Google Drive for songs. The ⚙ on the Downloads page
 * opens this page. The same choices used to sit in Live TV › Recordings, Music's ⚙, Settings › Music and NuTube's
 * settings.
 */
@Composable
fun DownloadsSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val app = context.applicationContext
    val prefs = remember { EntryPointAccessors.fromApplication(app, CalendarEntryPoint::class.java).liveTvPreferences() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val profile = com.nuvio.tv.livetv.ondemand.activeDownloadProfile()
    val access = LocalMediaAccess.current
    val first = initialFocusRequester.unlessHeadings() ?: remember { FocusRequester() }
    LaunchedEffect(app) { DownloadsPrefs.ensureLoaded(app) }
    val downloadsEnabled by DownloadsPrefs.enabled.collectAsState()
    val videosOn = com.nuvio.tv.mediaextras.VIDEOS_AVAILABLE && s.videosEnabled
    val musicOn = s.musicEnabled
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(title = stringResource(R.string.dls_title), subtitle = stringResource(R.string.dls_subtitle))
        SettingChoices {
            LazyColumn(
                state = rememberSettingsSearchListState(),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            ) {
                item(key = "disable_toggle") {
                    SettingsGroupCard(title = stringResource(R.string.dls_title)) {
                        SettingsToggleRow(
                            title = "Enable downloads",
                            subtitle = "Turn off to hide download buttons, options, and the Downloads tab everywhere.",
                            checked = downloadsEnabled,
                            modifier = Modifier.focusRequester(first),
                            onToggle = { DownloadsPrefs.setEnabled(app, !downloadsEnabled) },
                        )
                    }
                }
                if (downloadsEnabled) item(key = "where") {
                    SettingsGroupCard(title = stringResource(R.string.dls_where)) {
                        if (profile != null) {
                            val downloads = remember(app) { com.nuvio.tv.livetv.ondemand.vodDownloads(app) }
                            val folder by downloads.folder(profile).collectAsState()
                            var picking by remember { mutableStateOf(false) }
                            SettingsActionRow(
                                title = stringResource(R.string.dls_movies),
                                subtitle = stringResource(R.string.dls_movies_hint),
                                value = folder?.label ?: stringResource(R.string.dls_not_chosen),
                                modifier = Modifier.focusRequester(first),
                                onClick = { picking = true },
                            )
                            if (videosOn) com.nuvio.tv.youtube.VideoFolderSetting { value, open ->
                                SettingsActionRow(
                                    title = stringResource(R.string.dls_videos),
                                    subtitle = stringResource(R.string.dls_videos_hint),
                                    value = value,
                                    onClick = open,
                                )
                            }
                            if (musicOn) com.nuvio.tv.youtube.VideoFolderSetting(songs = true) { value, open ->
                                SettingsActionRow(
                                    title = stringResource(R.string.dl_music_tab),
                                    subtitle = stringResource(R.string.dls_music_hint),
                                    value = value,
                                    onClick = open,
                                )
                            }
                            if (picking) com.nuvio.tv.livetv.ondemand.PlaylistDownloadFolderPicker(
                                profile = profile,
                                onChosen = { picking = false },
                                onDismiss = { picking = false },
                            )
                        }
                    }
                }
                if (downloadsEnabled && (videosOn || (musicOn && access?.music != null))) item(key = "quality") {
                    SettingsGroupCard(title = stringResource(R.string.dls_quality)) {
                        if (videosOn) {
                            var height by remember { mutableIntStateOf(com.nuvio.tv.youtube.NuTubeDownloadQuality.get(app)) }
                            var choosing by remember { mutableStateOf(false) }
                            fun label(h: Int) = if (h == 0) context.getString(R.string.dls_ask) else context.getString(R.string.dls_up_to, h)
                            SettingsActionRow(
                                title = stringResource(R.string.dls_video_quality),
                                subtitle = stringResource(R.string.dls_video_quality_hint),
                                value = label(height),
                                modifier = if (profile == null) Modifier.focusRequester(first) else Modifier,
                                onClick = { choosing = true },
                            )
                            if (choosing) SettingsSingleChoiceDialog(
                                title = stringResource(R.string.dls_video_quality),
                                subtitle = stringResource(R.string.dls_video_quality_hint),
                                options = com.nuvio.tv.youtube.NuTubeDownloadQuality.CHOICES.map { SettingsPickerOption(it, label(it)) },
                                selectedValue = height,
                                onOptionSelected = { h ->
                                    com.nuvio.tv.youtube.NuTubeDownloadQuality.set(app, h)
                                    height = h
                                    choosing = false
                                },
                                onDismiss = { choosing = false },
                            )
                        }
                        val session = access?.music
                        if (musicOn && session != null) {
                            val store = remember(session) { session.online?.musicSettings ?: com.nuvio.tv.music.MusicSettingsStore(session.profile) }
                            LaunchedEffect(store) { store.init(app) }
                            val quality by store.downloadQuality.collectAsState()
                            var choosing by remember { mutableStateOf(false) }
                            fun label(q: MusicAudioQuality) = context.getString(
                                when (q) {
                                    MusicAudioQuality.LOW -> R.string.dls_song_low
                                    MusicAudioQuality.MEDIUM -> R.string.dls_song_medium
                                    MusicAudioQuality.HIGH -> R.string.dls_song_high
                                }
                            )
                            ChoiceRow(stringResource(R.string.dls_song_quality), "media:music/download_quality") {
                                SettingsActionRow(
                                    title = stringResource(R.string.dls_song_quality),
                                    subtitle = stringResource(R.string.dls_song_quality_hint),
                                    value = label(quality),
                                    onClick = { choosing = true },
                                )
                            }
                            if (choosing) SettingsSingleChoiceDialog(
                                title = stringResource(R.string.dls_song_quality),
                                options = MusicAudioQuality.entries.map { SettingsPickerOption(it, label(it)) },
                                selectedValue = quality,
                                onOptionSelected = { q -> store.setDownloadQuality(q); choosing = false },
                                onDismiss = { choosing = false },
                            )
                        }
                    }
                }
                item(key = "button") {
                    SettingsGroupCard {
                        ChoiceRow(stringResource(R.string.dls_show_button), "live/show_download_button") {
                            SettingsToggleRow(
                                title = stringResource(R.string.dls_show_button),
                                subtitle = stringResource(R.string.dls_show_button_hint),
                                checked = s.showDownloadButton,
                                onToggle = { scope.launch { prefs.updateSettings { it.copy(showDownloadButton = !it.showDownloadButton) } } },
                            )
                        }
                    }
                }
                if (downloadsEnabled && musicOn && access?.music != null) item(key = "backup") {
                    SettingsGroupCard(title = stringResource(R.string.dls_backup)) {
                        SettingsActionRow(
                            title = stringResource(R.string.dls_drive),
                            subtitle = stringResource(R.string.dls_drive_hint),
                            onClick = {
                                com.nuvio.tv.music.MusicLaunch.openLocal()
                                access.openMusic()
                            },
                        )
                    }
                }
            }
        }
    }
}
