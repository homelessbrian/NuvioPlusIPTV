/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeProgress.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.content.Context
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import org.json.JSONObject

/** One video you started on the YouTube page, with enough detail for a Home card. */
data class YouTubeHistoryItem(
    val videoId: String,
    val title: String,
    val channel: String?,
    val poster: String?,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatched: Long,
) {
    val contentId: String get() = YouTubeProgress.ID_PREFIX + videoId

    val percent: Int
        get() = if (durationMs <= 0L) 0 else ((positionMs * 100) / durationMs).toInt().coerceIn(0, 100)

    /** Near the end counts as watched, so it leaves Continue Watching like any other title. */
    val isFinished: Boolean
        get() = durationMs > 0L && (
            percent >= 95 ||
                (durationMs > 120_000L && positionMs >= durationMs - YouTubeProgress.FINISHED_MARGIN_MS)
            )

    val posterOrStill: String
        get() = poster?.takeIf { it.isNotBlank() }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
}

/**
 * Watch progress for YouTube videos.
 *
 * Nuvio's player calls [record] as a video plays. That keeps a local copy (for the bar on each
 * card, signed in or not) and, when signed in, tells YouTube too, so the video shows up in your
 * YouTube history and carries its watched bar on your other devices.
 *
 * The page owns this history. It does not write to Nuvio, Trakt or Next Up.
 */
object YouTubeProgress {
    private const val TAG = "YouTubeProgress"
    private const val PREFS = "youtube_progress"
    const val ID_PREFIX = "youtube:"

    /** Each report to YouTube is a few requests; once every this often is plenty. */
    private const val REPORT_EVERY_MS = 20_000L

    /** A video this close to its end counts as watched. */
    internal const val FINISHED_MARGIN_MS = 20_000L

    /** How many videos are remembered for each profile. The ones played longest ago go first. */
    internal const val MAX_VIDEOS = 500

    private const val KEY_POSITION = "p"
    private const val KEY_DURATION = "d"
    private const val KEY_LAST_WATCHED = "at"
    private const val KEY_TITLE = "t"
    private const val KEY_CHANNEL = "c"
    private const val KEY_POSTER = "i"

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "yt-progress").apply { isDaemon = true } }
    private val lastReported = ConcurrentHashMap<String, Long>()

    internal fun clearSession() = lastReported.clear()

    /** Called by the player with where it's got to. Safe to call often. */
    fun record(
        context: Context,
        contentId: String?,
        positionMs: Long,
        durationMs: Long,
        title: String? = null,
        channel: String? = null,
        poster: String? = null,
    ) {
        val videoId = contentId?.removePrefix(ID_PREFIX)?.takeIf { it.isNotBlank() } ?: return
        if (positionMs < 1000) return
        val scope = YouTubeAccountScopes.currentOrNull() ?: return
        val app = context.applicationContext
        store(app, videoId, positionMs, durationMs, title, channel, poster)

        val now = android.os.SystemClock.elapsedRealtime()
        val last = lastReported[videoId] ?: 0L
        // Always report the end of a video; otherwise keep to the interval.
        val finished = durationMs > 0 && positionMs >= durationMs - 5_000L
        if (!finished && now - last < REPORT_EVERY_MS) return
        lastReported[videoId] = now

        worker.execute {
            if (!YouTubeAccountScopes.active(scope)) return@execute
            runCatching {
                val service = YouTubeAccountScopes.engine(app, scope)
                if (!service.signInService.isSigned) return@execute
                service.mediaItemService.updateHistoryPosition(videoId, positionMs / 1000f)
                Log.i(TAG, "reported $videoId at ${positionMs / 1000}s")
            }.onFailure { Log.w(TAG, "couldn't report $videoId", it) }
        }
    }

    internal fun seed(context: Context, videoId: String, position: Long, duration: Long) {
        if (!prefs(context).contains(videoId)) store(context, videoId, position, duration, null, null, null)
    }

    internal fun resumeMs(context: Context, videoId: String): Long =
        parse(videoId, prefs(context).getString(videoId, null))?.takeUnless { it.isFinished }?.positionMs ?: 0L

    private fun store(
        context: Context,
        videoId: String,
        positionMs: Long,
        durationMs: Long,
        title: String?,
        channel: String?,
        poster: String?,
    ) {
        runCatching {
            val prefs = prefs(context)
            val previous = parse(videoId, prefs.getString(videoId, null))
            val savedDuration = durationMs.takeIf { it > 0L } ?: previous?.durationMs ?: 0L
            val json = JSONObject().apply {
                put(KEY_POSITION, positionMs)
                put(KEY_DURATION, savedDuration)
                put(KEY_LAST_WATCHED, System.currentTimeMillis())
                (title?.takeIf { it.isNotBlank() } ?: previous?.title)
                    ?.let { put(KEY_TITLE, it) }
                (channel?.takeIf { it.isNotBlank() } ?: previous?.channel)
                    ?.let { put(KEY_CHANNEL, it) }
                (poster?.takeIf { it.isNotBlank() } ?: previous?.poster)
                    ?.let { put(KEY_POSTER, it) }
            }
            val edit = prefs.edit().putString(videoId, json.toString())
            // The whole file is written again on every save, so it can't keep growing. Only a new video can make it longer.
            if (!prefs.contains(videoId)) oldest(prefs.all, MAX_VIDEOS - 1).forEach(edit::remove)
            edit.apply()
        }.onFailure { Log.w(TAG, "couldn't save $videoId locally", it) }
    }

    /** The saved videos to drop so that only the [keep] played most recently are left. */
    private fun oldest(saved: Map<String, *>, keep: Int): List<String> {
        if (saved.size <= keep) return emptyList()
        return saved.keys.map { it to (parse(it, saved[it] as? String)?.lastWatched ?: -1L) }
            .sortedByDescending { it.second }.drop(keep).map { it.first }
    }

    /** How much of the video you've watched, 0 to 100, from this device. */
    fun localPercent(context: Context, videoId: String?): Int {
        if (videoId == null) return 0
        val entry = runCatching {
            val prefs = context.applicationContext.getSharedPreferences(YouTubeAccountScopes.file(PREFS), Context.MODE_PRIVATE)
            parse(videoId, prefs.getString(videoId, null))
        }.getOrNull() ?: return 0
        return entry.percent
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(YouTubeAccountScopes.file(PREFS), Context.MODE_PRIVATE)

    // Read the explicit profile on Home, without starting the account or playback engine.
    internal fun unfinished(context: Context, profile: Int): List<YouTubeHistoryItem> =
        context.getSharedPreferences("${PREFS}_$profile", Context.MODE_PRIVATE).all.asSequence()
            .mapNotNull { (id, raw) -> parse(id, raw as? String) }
            .filter { it.videoId.matches(VALID_ID) && it.durationMs > 0 && it.positionMs >= 5000L && !it.isFinished }
            .sortedByDescending { it.lastWatched }.take(30).toList()

    private val VALID_ID = Regex("[a-zA-Z0-9_-]{11}")

    private fun parse(videoId: String, raw: String?): YouTubeHistoryItem? {
        if (raw.isNullOrBlank()) return null
        val json = runCatching { JSONObject(raw) }.getOrNull()
        if (json != null) {
            val position = json.optLong(KEY_POSITION, 0L)
            val duration = json.optLong(KEY_DURATION, 0L)
            if (position <= 0L) return null
            return YouTubeHistoryItem(
                videoId = videoId,
                title = json.optString(KEY_TITLE).trim(),
                channel = json.optString(KEY_CHANNEL).trim().takeIf { it.isNotEmpty() },
                poster = json.optString(KEY_POSTER).trim().takeIf { it.isNotEmpty() },
                positionMs = position,
                durationMs = duration,
                lastWatched = json.optLong(KEY_LAST_WATCHED, 0L),
            )
        }
        // Older versions stored "position,duration" only.
        val parts = raw.split(',')
        val position = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val duration = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        if (position <= 0L) return null
        return YouTubeHistoryItem(
            videoId = videoId,
            title = "",
            channel = null,
            poster = null,
            positionMs = position,
            durationMs = duration,
            lastWatched = 0L,
        )
    }
}
