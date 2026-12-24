/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicSettings.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.R
import androidx.annotation.StringRes
import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.settings.sharing.MediaSharing
import com.nuvio.tv.settings.sharing.SharingPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Bitrate ceiling applied to the audio track selected from the stream. */
enum class MusicAudioQuality(
    @StringRes val label: Int,
    @StringRes val detail: Int,
    val maxKbps: Int
) {
    LOW(R.string.music_quality_low, R.string.music_quality_low_detail, 96),
    MEDIUM(R.string.music_quality_medium, R.string.music_quality_medium_detail, 192),
    HIGH(R.string.music_quality_high, R.string.music_quality_high_detail, 320)
}

/** The equalizer curves the music player can apply. */
enum class MusicEqualizerPreset(@StringRes val label: Int) {
    OFF(R.string.music_sources_off),
    FLAT(R.string.music_equalizer_flat),
    BASS(R.string.music_equalizer_bass),
    VOCAL(R.string.music_equalizer_vocal),
    ROCK(R.string.music_equalizer_rock)
}

/**
 * The Music section's playback preferences. These are deliberately separate from Nuvio's
 * video-player settings: the music player has its own queue, speed and audio effects.
 */
class MusicSettingsStore internal constructor(private val profile: Int, private val lifetime: Job? = null) {
    private val KEY_QUALITY = "audio_quality"
    private val KEY_AUTOPLAY = "autoplay"
    private val KEY_SKIP_SILENCE = "skip_silence"
    private val KEY_SPEED = "playback_speed"
    private val KEY_FADE = "fade_seconds"
    private val KEY_EQUALIZER = "equalizer_preset"
    private val KEY_DOWNLOAD_QUALITY = "download_quality"
    private val KEY_WIFI_ONLY_DOWNLOADS = "wifi_only_downloads"
    private val KEY_PREFER_ADDON_SOURCES = "prefer_addon_sources"

    private var app: Context? = null

    private fun store(key: String) =
        MediaSharing.preferences(checkNotNull(app), MediaSharing.MUSIC, key, profile)

    private val _audioQuality = MutableStateFlow(MusicAudioQuality.HIGH)
    val audioQuality: StateFlow<MusicAudioQuality> = _audioQuality.asStateFlow()

    private val _autoplay = MutableStateFlow(true)
    val autoplay: StateFlow<Boolean> = _autoplay.asStateFlow()

    private val _skipSilence = MutableStateFlow(false)
    val skipSilence: StateFlow<Boolean> = _skipSilence.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    /** 0 = gapless, otherwise the fade-in/fade-out length in seconds. */
    private val _fadeSeconds = MutableStateFlow(0)
    val fadeSeconds: StateFlow<Int> = _fadeSeconds.asStateFlow()

    private val _equalizerPreset = MutableStateFlow(MusicEqualizerPreset.OFF)
    val equalizerPreset: StateFlow<MusicEqualizerPreset> = _equalizerPreset.asStateFlow()

    private val _downloadQuality = MutableStateFlow(MusicAudioQuality.HIGH)
    val downloadQuality: StateFlow<MusicAudioQuality> = _downloadQuality.asStateFlow()

    private val _wifiOnlyDownloads = MutableStateFlow(true)
    val wifiOnlyDownloads: StateFlow<Boolean> = _wifiOnlyDownloads.asStateFlow()

    /** Look for a matching addon recording before playing a YouTube track. */
    private val _preferAddonSources = MutableStateFlow(false)
    val preferAddonSources: StateFlow<Boolean> = _preferAddonSources.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (app != null) return
        val application = context.applicationContext
        app = application
        // Before the first Music visit there is no runtime. A short-lived settings screen
        // reads once on entry and owns no background observers.
        reload()
        val job = lifetime ?: return
        val stores = listOf(profile, 0).map { MediaSharing.store(application, MediaSharing.MUSIC, it) }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (job.isActive && (key == null || SharingPolicy.field(MediaSharing.MUSIC, key) != null)) reload()
        }
        stores.forEach { it.registerOnSharedPreferenceChangeListener(listener) }
        job.invokeOnCompletion {
            stores.forEach { it.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        CoroutineScope(job + Dispatchers.Main).launch {
            SharingPolicy.state.collect { reload() }
        }
    }

    private fun reload() {
        _audioQuality.value = runCatching {
            MusicAudioQuality.valueOf(store(KEY_QUALITY).getString(KEY_QUALITY, null).orEmpty())
        }.getOrDefault(MusicAudioQuality.HIGH)
        _autoplay.value = store(KEY_AUTOPLAY).getBoolean(KEY_AUTOPLAY, true)
        _skipSilence.value = store(KEY_SKIP_SILENCE).getBoolean(KEY_SKIP_SILENCE, false)
        _playbackSpeed.value = store(KEY_SPEED).getFloat(KEY_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
        _fadeSeconds.value = store(KEY_FADE).getInt(KEY_FADE, 0).coerceIn(0, 4)
        _equalizerPreset.value = runCatching {
            MusicEqualizerPreset.valueOf(store(KEY_EQUALIZER).getString(KEY_EQUALIZER, null).orEmpty())
        }.getOrDefault(MusicEqualizerPreset.OFF)
        _downloadQuality.value = runCatching {
            MusicAudioQuality.valueOf(store(KEY_DOWNLOAD_QUALITY).getString(KEY_DOWNLOAD_QUALITY, null).orEmpty())
        }.getOrDefault(MusicAudioQuality.HIGH)
        _wifiOnlyDownloads.value = store(KEY_WIFI_ONLY_DOWNLOADS).getBoolean(KEY_WIFI_ONLY_DOWNLOADS, true)
        _preferAddonSources.value = store(KEY_PREFER_ADDON_SOURCES).getBoolean(KEY_PREFER_ADDON_SOURCES, false)
    }

    fun setAudioQuality(value: MusicAudioQuality) {
        _audioQuality.value = value
        edit(KEY_QUALITY) { putString(KEY_QUALITY, value.name) }
    }

    fun setAutoplay(value: Boolean) {
        _autoplay.value = value
        edit(KEY_AUTOPLAY) { putBoolean(KEY_AUTOPLAY, value) }
    }

    fun setSkipSilence(value: Boolean) {
        _skipSilence.value = value
        edit(KEY_SKIP_SILENCE) { putBoolean(KEY_SKIP_SILENCE, value) }
    }

    fun setPlaybackSpeed(value: Float) {
        val safe = value.coerceIn(0.5f, 2.0f)
        _playbackSpeed.value = safe
        edit(KEY_SPEED) { putFloat(KEY_SPEED, safe) }
    }

    fun setFadeSeconds(value: Int) {
        val safe = value.coerceIn(0, 4)
        _fadeSeconds.value = safe
        edit(KEY_FADE) { putInt(KEY_FADE, safe) }
    }

    fun setEqualizerPreset(value: MusicEqualizerPreset) {
        _equalizerPreset.value = value
        edit(KEY_EQUALIZER) { putString(KEY_EQUALIZER, value.name) }
    }

    fun setDownloadQuality(value: MusicAudioQuality) {
        _downloadQuality.value = value
        edit(KEY_DOWNLOAD_QUALITY) { putString(KEY_DOWNLOAD_QUALITY, value.name) }
    }

    fun setWifiOnlyDownloads(value: Boolean) {
        _wifiOnlyDownloads.value = value
        edit(KEY_WIFI_ONLY_DOWNLOADS) { putBoolean(KEY_WIFI_ONLY_DOWNLOADS, value) }
    }

    fun setPreferAddonSources(value: Boolean) {
        _preferAddonSources.value = value
        edit(KEY_PREFER_ADDON_SOURCES) { putBoolean(KEY_PREFER_ADDON_SOURCES, value) }
    }


    private inline fun edit(key: String, block: SharedPreferences.Editor.() -> Unit) {
        if (app == null || lifetime?.isActive == false) return
        val editor = store(key).edit()
        editor.block()
        editor.apply()
    }
}
