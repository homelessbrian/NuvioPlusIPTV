/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import android.os.Environment
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.io.File

/** Profile numbers can be reissued after a local delete or an account change. */
@Module
@InstallIn(SingletonComponent::class)
internal object MediaProfileModule {
    @Provides
    @IntoSet
    fun cleanup(@ApplicationContext app: Context): ProfileScopedCredentialStore = MediaProfileCleanup(app)
}

internal class MediaProfileCleanup(private val app: Context) : ProfileScopedCredentialStore {
    private fun credentials() = listOf("video_accounts", "music_accounts", "media_sources").map {
        ProtectedProfilePreferences(app, it, "nuvio.$it")
    }

    override fun removeProfile(profileId: Int) {
        credentials().forEach { it.write(profileId, null) }
        removeLocal(profileId)
    }

    override fun clearAllProfiles() {
        credentials().forEach { it.clear() }
        val ids = File(app.applicationInfo.dataDir, "shared_prefs").list().orEmpty()
            .mapNotNull { file -> mediaFile.matchEntire(file)?.groupValues?.get(1)?.toIntOrNull() }.toSet()
        ids.forEach(::removeLocal)
    }

    private fun removeLocal(id: Int) {
        MusicRuntime.current?.takeIf { it.profile == id }?.removeData()
        MusicPodcasts.forgetProfile(id)
        File(app.applicationInfo.dataDir, "shared_prefs").list().orEmpty().forEach { file ->
            if (mediaFile.matchEntire(file)?.groupValues?.get(1)?.toIntOrNull() == id) {
                app.deleteSharedPreferences(file.removeSuffix(".xml"))
            }
        }
        for (base in listOf("music_curation.json_p", "music_feed_cache.json_p", "music_account_library.json_p")) {
            File(app.filesDir, base + id).delete()
        }
        File(app.cacheDir, "MusicStream_p$id").deleteRecursively()
        val folder = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: File(app.filesDir, "Music")
        File(folder, "NuvioDownloads_p$id").deleteRecursively()
    }

    private val mediaFile by lazy {
        Regex("""(?:youtube_(?:settings|progress)_|music_library_|nuvio_music_[a-z_]+_p)([0-9]+)\.xml""")
    }
}
