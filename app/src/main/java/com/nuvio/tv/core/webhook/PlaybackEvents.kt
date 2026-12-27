/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.core.webhook

import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.segmentCategory
import com.nuvio.tv.ui.screens.player.ChapterSkipIntervals
import com.nuvio.tv.ui.screens.player.PlayerChapter
import com.nuvio.tv.ui.screens.player.PlayerChapters
import kotlinx.serialization.json.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal data class WebhookOptions(
    val enabled: Boolean = false,
    val movies: Boolean = true,
    val episodes: Boolean = true,
    val live: Boolean = false,
    val chapters: Boolean = true,
    val credits: Boolean = true,
    val continuous: Boolean = true
)

internal enum class MediaKind(val wire: String) {
    MOVIE("movie"), EPISODE("episode"), LIVE("live_tv")
}

internal data class PlayingItem(
    val kind: MediaKind,
    val key: String, // internal identity only, never serialized
    val title: String,
    val series: String? = null,
    val season: Int? = null,
    val episode: Int? = null
) {
    fun allowed(options: WebhookOptions): Boolean = options.enabled && when (kind) {
        MediaKind.MOVIE -> options.movies
        MediaKind.EPISODE -> options.episodes
        MediaKind.LIVE -> options.live
    }
}

internal data class ChapterMarker(val index: Int, val title: String?, val start: Long, val end: Long?, val credits: Boolean)

internal data class PlaybackEvent(
    val event: String,
    val item: PlayingItem?,
    val position: Long = 0,
    val duration: Long = 0,
    val chapter: ChapterMarker? = null,
    val reason: String? = null,
    val time: Long = System.currentTimeMillis()
) {
    // Some sources use the playback URL as a fallback title.
    private fun label(value: String?) = value?.takeUnless { "://" in it }?.take(512)

    fun json(): String = buildJsonObject {
        put("event", event)
        put("reason", reason)
        put("content_type", item?.kind?.wire)
        put("title", label(item?.title))
        put("series_title", label(item?.series))
        put("season", item?.season)
        put("episode", item?.episode)
        put("channel_name", label(item?.takeIf { it.kind == MediaKind.LIVE }?.title))
        put("position_ms", position)
        put("duration_ms", duration)
        put("chapter", chapter?.let {
            buildJsonObject {
                put("index", it.index)
                put("title", label(it.title))
                put("type", if (it.credits) "credits" else "content")
                put("start_ms", it.start)
                put("end_ms", it.end)
            }
        } ?: JsonNull)
        put("timestamp", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(time)))
    }.toString()
}

/**
 * "Credits", "End Credits" and "Closing Credits". The player keeps these apart from endings, so
 * [ChapterSkipIntervals.isCreditsTitle] doesn't count them.
 */
private val END_CREDITS = Regex("\\s*(end|closing)?\\s*credits\\s*", RegexOption.IGNORE_CASE)

/** One session per player. A buffering tick conveys neither play nor pause. */
internal class PlaybackEvents(private val emit: (PlaybackEvent) -> Unit) {
    private var active: PlayingItem? = null
    private var paused = false
    private var position = 0L
    private var duration = 0L
    private var chapter: ChapterMarker? = null
    private var inCredits = false
    private var finished = false

    private fun send(name: String, reason: String? = null) {
        val item = active ?: return
        emit(PlaybackEvent(name, item, position, duration, chapter, reason))
    }

    fun update(
        options: WebhookOptions, item: PlayingItem, playing: Boolean, userPaused: Boolean,
        positionMs: Long = 0, durationMs: Long = 0,
        chapters: List<PlayerChapter> = emptyList(), intervals: List<SkipInterval> = emptyList()
    ) {
        if (!item.allowed(options)) {
            active = null
            return
        }
        val old = active
        val changed = old == null || old.key != item.key || old.kind != item.kind
        if (!playing) {
            if (!changed && userPaused && !paused && !finished) {
                position = positionMs.coerceAtLeast(0)
                pause()
            }
            return
        }
        val transition = changed && old?.kind == MediaKind.EPISODE && item.kind == MediaKind.EPISODE &&
            options.continuous && old.series == item.series
        if (changed && !transition) stop()
        if (changed) {
            paused = false
            finished = false
            chapter = null
            inCredits = false
        }
        if (finished) return
        active = item
        position = positionMs.coerceAtLeast(0)
        duration = durationMs.coerceAtLeast(0)
        val previousChapter = chapter?.start
        val index = if (options.chapters || options.credits) PlayerChapters.indexAt(chapters, position) else -1
        val current = chapters.getOrNull(index)
        val credits = options.credits && (intervals.any {
            position >= it.startTime * 1000 && position < it.endTime * 1000 &&
                (it.type == "movie-credits" || segmentCategory(it.type) == "ending")
        } || ChapterSkipIntervals.isCreditsTitle(current?.title) ||
            current?.title?.let(END_CREDITS::matches) == true)
        chapter = current?.takeIf { options.chapters }?.let {
            ChapterMarker(index, it.title, it.startMs, chapters.getOrNull(index + 1)?.startMs
                ?: duration.takeIf { end -> end > it.startMs }, credits)
        }
        when {
            transition -> send("episode_changed")
            changed -> send("playback_started")
            paused -> send("playback_resumed")
        }
        if (!changed && chapter != null && chapter?.start != previousChapter) send("chapter_changed")
        if (credits && !inCredits) send("credits_started")
        inCredits = credits
        paused = false
    }

    fun pause() {
        if (active == null || paused || finished) return
        paused = true
        send("playback_paused")
    }

    val waitingForEpisode get() = finished && active != null

    fun finish(waitForEpisode: Boolean) {
        if (active == null || finished) return
        finished = true
        if (!waitForEpisode || active?.kind != MediaKind.EPISODE) stop()
    }

    fun stop() {
        if (finished) send("playback_finished", "ended") else send("playback_stopped", "stopped")
        active = null
        finished = false
    }
}
