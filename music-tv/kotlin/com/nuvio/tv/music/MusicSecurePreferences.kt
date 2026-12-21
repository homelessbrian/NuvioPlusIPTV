/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicSecurePreferences.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Profile-scoped keysets. Never fall back to an unencrypted credential store. */
internal class MusicSecurePreferencesStore internal constructor(private val library: MusicRuntime) {
    private val opened = HashMap<String, SharedPreferences>()

    @Synchronized
    fun open(
        context: Context,
        encryptedName: String
    ): SharedPreferences {
        val scoped = library.name(encryptedName)
        return opened.getOrPut(scoped) { create(context.applicationContext, scoped) }
    }

    private fun create(context: Context, name: String): SharedPreferences {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            name,
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
}
