/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import android.content.Intent
import com.music.bitchord.data.LikeState
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.innertube.Innertube
import com.music.bitchord.data.webdav.WebDavAuth
import com.nuvio.tv.youtube.AccountScope
import com.nuvio.tv.youtube.YouTubeAccountScopes
import kotlinx.coroutines.SupervisorJob

// One set of caches, services and jobs per open profile. Accessors below preserve
// Nuvio One's call sites while allowing the entire session to be discarded.
internal class MusicRuntime(val profile: Int, val account: AccountScope) {
    val job = SupervisorJob()
    @Volatile var removed = false
        private set

    fun removeData() {
        removed = true
        job.cancel()
    }
    fun name(base: String) = "${base}_p$profile"
    val localMusicRepository by lazy { LocalMusicRepositoryStore(this) }
    val musicAccountRepository by lazy { MusicAccountRepositoryStore(this) }
    val musicAddonRegistry by lazy { MusicAddonRegistryStore(this) }
    val musicDownloads by lazy { MusicDownloadsStore(this) }
    val musicDriveUploader by lazy { MusicDriveUploaderStore(this) }
    val musicEqualizer by lazy { MusicEqualizerStore(this) }
    val musicFeedCache by lazy { MusicFeedCacheStore(this) }
    val musicLibrary by lazy { MusicLibraryStore(this) }
    val musicListeningStore by lazy { MusicListeningStorage(this) }
    val musicLosslessOutput by lazy { MusicLosslessOutputStore(this) }
    val musicMoodCovers by lazy { MusicMoodCoversStore(this) }
    val musicNavidrome by lazy { MusicNavidromeStore(this) }
    val musicNavidromeSync by lazy { MusicNavidromeSyncStore(this) }
    val musicNavidromeSetup by lazy { MusicNavidromeSetupStore(this) }
    val musicPartyManager by lazy { MusicPartyManagerStore(this) }
    val musicPhoneSetup by lazy { MusicPhoneSetupStore(this) }
    val musicPlayer by lazy { MusicPlayerStore(this) }
    val musicQueueStore by lazy { MusicQueueStorage(this) }
    val musicScrobbler by lazy { MusicScrobblerStore(this) }
    val musicSecurePreferences by lazy { MusicSecurePreferencesStore(this) }
    val musicSettings by lazy { MusicSettingsStore(this) }
    val musicShareServerManager by lazy { MusicShareServerManagerStore(this) }
    val musicSpotifyImport by lazy { MusicSpotifyImportStore(this) }
    val musicSpotifyLink by lazy { MusicSpotifyLinkStore(this) }
    val musicSpotifyWebSession by lazy { MusicSpotifyWebSessionStore(this) }
    val musicSpotifyWebSync by lazy { MusicSpotifyWebSyncStore(this) }
    val musicStreamResolver by lazy { MusicStreamResolverStore(this) }
    val musicWebDav by lazy { MusicWebDavStore(this) }

    // Open keysets and cold files away from the TV's UI thread. A broken
    // keystore must not take IPTV or the personal file picker down with it.
    fun prepare(app: Context) {
        for (store in listOf("nuvio_music_queue", "nuvio_music_library", "nuvio_music_addons_secure",
                "nuvio_music_lastfm_secure", "nuvio_music_webdav", "nuvio_music_navidrome",
                "nuvio_music_drive", "music_spotify_web_secure")) {
            musicSecurePreferences.open(app, store)
        }
    }

    fun close(app: Context) {
        if (current !== this) return
        job.cancel()
        musicPartyManager.stop()
        musicPhoneSetup.stop()
        musicNavidromeSetup.stop()
        musicShareServerManager.stop()
        musicSpotifyLink.stop()
        app.stopService(Intent(app, MusicPlaybackService::class.java))
        app.stopService(Intent(app, MusicDownloadService::class.java))
        musicPlayer.release()
        musicDownloads.close()
        WebDavAuth.update(null, null)
        Innertube.cookie = null
        LikeState.clear()
        YtMusicRepository.invalidateHistoryCache()
        current = null
    }

    companion object {
        @Volatile var current: MusicRuntime? = null
            private set

        fun attach(profile: Int, account: AccountScope): MusicRuntime {
            check(current == null)
            return MusicRuntime(profile, account).also { current = it }
        }
    }
}

internal val library get() = checkNotNull(MusicRuntime.current) { "Music is closed" }
val LocalMusicRepository get() = library.localMusicRepository
val MusicAccountRepository get() = library.musicAccountRepository
val MusicAddonRegistry get() = library.musicAddonRegistry
val MusicDownloads get() = library.musicDownloads
val MusicDriveUploader get() = library.musicDriveUploader
val MusicEqualizer get() = library.musicEqualizer
internal val MusicFeedCache get() = library.musicFeedCache
val MusicLibrary get() = library.musicLibrary
internal val MusicListeningStore get() = library.musicListeningStore
val MusicLosslessOutput get() = library.musicLosslessOutput
internal val MusicMoodCovers get() = library.musicMoodCovers
val MusicNavidrome get() = library.musicNavidrome
val MusicNavidromeSync get() = library.musicNavidromeSync
val MusicNavidromeSetup get() = library.musicNavidromeSetup
val MusicPartyManager get() = library.musicPartyManager
val MusicPhoneSetup get() = library.musicPhoneSetup
val MusicPlayer get() = library.musicPlayer
internal val MusicQueueStore get() = library.musicQueueStore
val MusicScrobbler get() = library.musicScrobbler
internal val MusicSecurePreferences get() = library.musicSecurePreferences
val MusicSettings get() = library.musicSettings
val MusicShareServerManager get() = library.musicShareServerManager
val MusicSpotifyImport get() = library.musicSpotifyImport
val MusicSpotifyLink get() = library.musicSpotifyLink
val MusicSpotifyWebSession get() = library.musicSpotifyWebSession
val MusicSpotifyWebSync get() = library.musicSpotifyWebSync
val MusicStreamResolver get() = library.musicStreamResolver
val MusicWebDav get() = library.musicWebDav
