/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicQueueStore.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import com.music.bitchord.data.model.Song
import org.json.JSONArray
import org.json.JSONObject

/** The queue as it was when the app last went away. */
data class RestoredMusicQueue(
    val songs: List<Song>,
    val index: Int,
    val positionMs: Long,
    val durationMs: Long,
    val repeatMode: RepeatMode,
    val shuffle: Boolean,
    val originalSongs: List<Song> = songs,
    val shuffleOrder: List<Int> = songs.indices.toList()
)

/**
 * Small persistent snapshot of the Music queue and playhead.
 *
 * The queue lives outside ExoPlayer so a process restart would otherwise lose it. This is
 * deliberately a SharedPreferences string rather than another database: it is one row,
 * written rarely, and read once when the player is first built.
 */
internal class MusicQueueStorage internal constructor(private val library: MusicRuntime) {
    private companion object {
        val writer = java.util.concurrent.Executors.newSingleThreadExecutor { task ->
            Thread(task, "music-queue-writer").apply { isDaemon = true }
        }
    }
    private val PREFS = "nuvio_music_queue"
    private val KEY_SNAPSHOT = "snapshot"

    private var lastQueue: List<Song>? = null
    private var lastOriginal: List<Song>? = null
    private var lastOrder: List<Int>? = null
    private var lastIndex = -1
    private var lastRepeat: RepeatMode? = null
    private var lastShuffle = false
    private var snapshotId: String? = null

    // Serialize writes in order off the player thread. The small playhead checkpoint
    // is stored separately so ticking does not serialize the entire queue.
    fun enqueue(context: Context, state: MusicPlayerStore.State, original: List<Song>, order: List<Int>) {
        val app = context.applicationContext
        writer.execute {
            if (!library.removed) runCatching { save(app, state, original, order) }
        }
    }

    private fun save(context: Context, state: MusicPlayerStore.State, original: List<Song>, order: List<Int>) {
        if (library.removed) return
        if (state.queue.isEmpty() || state.index !in state.queue.indices) {
            clear(context)
            snapshotId = null
            lastQueue = null
            lastOriginal = null
            lastOrder = null
            return
        }
        val checkpoint = library.musicSecurePreferences.open(context, "nuvio_music_checkpoint")
        if (snapshotId != null && lastQueue === state.queue && lastOriginal === original &&
            lastOrder === order && lastIndex == state.index && lastRepeat == state.repeatMode && lastShuffle == state.shuffle) {
            checkpoint.edit().putString("id", snapshotId).putLong("position", state.positionMs.coerceAtLeast(0L)).apply()
            return
        }
        val id = java.util.UUID.randomUUID().toString()
        val json = JSONObject().apply {
            put("snapshotId", id)
            put("index", state.index)
            put("positionMs", state.positionMs.coerceAtLeast(0L))
            put("durationMs", state.durationMs.coerceAtLeast(0L))
            put("repeat", state.repeatMode.name)
            put("shuffle", state.shuffle)
            if (state.shuffle) {
                put("originalSongs", JSONArray().apply { original.forEach { put(songJson(it)) } })
                put("shuffleOrder", JSONArray().apply { order.forEach { put(it) } })
            }
            put(
                "songs",
                JSONArray().apply {
                    state.queue.forEach { song -> put(songJson(song)) }
                }
            )
        }
        library.musicSecurePreferences.open(context, PREFS)
            .edit()
            .putString(KEY_SNAPSHOT, json.toString())
            .apply()
        snapshotId = id
        lastQueue = state.queue
        lastOriginal = original
        lastOrder = order
        lastIndex = state.index
        lastRepeat = state.repeatMode
        lastShuffle = state.shuffle
        checkpoint.edit().putString("id", id).putLong("position", state.positionMs.coerceAtLeast(0L)).apply()
    }

    fun restore(context: Context): RestoredMusicQueue? = runCatching {
        val raw = library.musicSecurePreferences.open(context, PREFS)
            .getString(KEY_SNAPSHOT, null)
            ?: return null
        val json = JSONObject(raw)
        val checkpoint = library.musicSecurePreferences.open(context, "nuvio_music_checkpoint")
        val savedPosition = if (json.optString("snapshotId").isNotEmpty() && checkpoint.getString("id", null) == json.optString("snapshotId"))
            checkpoint.getLong("position", json.optLong("positionMs", 0L)) else json.optLong("positionMs", 0L)
        val songsJson = json.optJSONArray("songs") ?: return null
        val songs = buildList {
            for (index in 0 until songsJson.length()) {
                songFromJson(songsJson.optJSONObject(index))?.let(::add)
            }
        }
        if (songs.isEmpty()) return null
        val savedIndex = json.optInt("index", 0)
        val index = savedIndex.coerceIn(0, songs.lastIndex)
        val repeat = runCatching {
            RepeatMode.valueOf(json.optString("repeat", RepeatMode.OFF.name))
        }.getOrDefault(RepeatMode.OFF)
        val originalJson = json.optJSONArray("originalSongs")
        val original = if (originalJson == null) songs else buildList {
            for (i in 0 until originalJson.length()) songFromJson(originalJson.optJSONObject(i))?.let(::add)
        }.ifEmpty { songs }
        RestoredMusicQueue(
            songs = songs,
            originalSongs = original,
            shuffleOrder = json.optJSONArray("shuffleOrder")?.let { order ->
                (0 until order.length()).map { order.optInt(it, -1) }
            }?.takeIf { it.size == songs.size && it.sorted() == original.indices.toList() }
                ?: recoverShuffleOrder(songs.map { it.videoId }, original.map { it.videoId }),
            index = index,
            positionMs = savedPosition.coerceAtLeast(0L),
            durationMs = json.optLong("durationMs", 0L).coerceAtLeast(0L),
            repeatMode = repeat,
            shuffle = json.optBoolean("shuffle", false)
        )
    }.getOrNull()

    fun clear(context: Context) {
        library.musicSecurePreferences.open(context, PREFS)
            .edit()
            .remove(KEY_SNAPSHOT)
            .apply()
    }

    private fun songJson(song: Song): JSONObject = JSONObject().apply {
        put("videoId", song.videoId)
        put("title", song.title)
        put("artist", song.artist)
        put("thumbnailUrl", song.thumbnailUrl ?: JSONObject.NULL)
        put("durationText", song.durationText ?: JSONObject.NULL)
        put("artistId", song.artistId ?: JSONObject.NULL)
        put("albumId", song.albumId ?: JSONObject.NULL)
        put("albumName", song.albumName ?: JSONObject.NULL)
        put("isVideo", song.isVideo)
        put("isPodcast", song.isPodcast)
        put("isVideoOrigin", song.isVideoOrigin)
        put("localUri", song.localUri ?: JSONObject.NULL)
        put("localPath", song.localPath ?: JSONObject.NULL)
        put("downloadFormat", song.downloadFormat ?: JSONObject.NULL)
        put("trackNumber", song.trackNumber ?: JSONObject.NULL)
        put("radioName", song.radioName ?: JSONObject.NULL)
    }

    private fun songFromJson(json: JSONObject?): Song? {
        if (json == null) return null
        val videoId = json.optString("videoId").takeIf { it.isNotBlank() } ?: return null
        return Song(
            videoId = videoId,
            title = json.optString("title", videoId),
            artist = json.optString("artist"),
            thumbnailUrl = json.stringOrNull("thumbnailUrl"),
            durationText = json.stringOrNull("durationText"),
            artistId = json.stringOrNull("artistId"),
            albumId = json.stringOrNull("albumId"),
            albumName = json.stringOrNull("albumName"),
            isVideo = json.optBoolean("isVideo", false),
            isPodcast = json.optBoolean("isPodcast", false),
            isVideoOrigin = json.optBoolean("isVideoOrigin", false),
            localUri = json.stringOrNull("localUri"),
            localPath = json.stringOrNull("localPath"),
            downloadFormat = json.stringOrNull("downloadFormat"),
            trackNumber = if (json.isNull("trackNumber")) null else json.optInt("trackNumber"),
            radioName = json.stringOrNull("radioName")
        )
    }

    private fun JSONObject.stringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
}
