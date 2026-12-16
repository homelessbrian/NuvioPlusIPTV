/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicFeedCache.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.MoodGenreSection
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class CachedMusicFeed(
    val home: List<HomeShelf> = emptyList(),
    val explore: List<MoodGenreSection> = emptyList(),
    val releases: List<HomeShelf> = emptyList(),
    val charts: List<HomeShelf> = emptyList(),
    val account: Boolean = false,
    val savedAt: Long = 0L
)

/**
 * The last Music home/Explore feed, kept on disk so opening the Music section shows playlists
 * and shelves immediately while the network refresh runs behind them.
 */
internal class MusicFeedCacheStore internal constructor(private val library: MusicRuntime) {
    private val FILE_NAME = "music_feed_cache.json"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(context: Context): CachedMusicFeed? = runCatching {
        val file = File(context.filesDir, library.name(FILE_NAME))
        if (!file.exists()) return null
        json.decodeFromString<CachedMusicFeed>(file.readText())
    }.getOrNull()

    fun save(
        context: Context,
        home: List<HomeShelf>,
        explore: List<MoodGenreSection>,
        account: Boolean,
        releases: List<HomeShelf> = emptyList(),
        charts: List<HomeShelf> = emptyList()
    ) {
        runCatching {
            val file = File(context.filesDir, library.name(FILE_NAME))
            val data = CachedMusicFeed(
                home = home,
                explore = explore,
                releases = releases,
                charts = charts,
                account = account,
                savedAt = System.currentTimeMillis()
            )
            file.writeText(json.encodeToString(data))
        }
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, library.name(FILE_NAME)).delete() }
    }
}
