/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import android.content.SharedPreferences
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** How far you got in a podcast episode. */
internal data class PodcastSpot(val positionMs: Long, val durationMs: Long, val played: Boolean, val atMs: Long) {
    val fraction: Float get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val minutesLeft: Int get() = (((durationMs - positionMs).coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
}

/**
 * Which songs are podcast episodes, and where you stopped in each.
 *
 * YouTube Music labels its podcasts ([Song.isPodcast]); anything else is marked by hand, one episode or
 * a whole show. Your own marks win over the label. Titles are never guessed from ("EP 44"): real songs
 * would be moved too. The marks belong to the device, like the downloads; the spots to the profile.
 */
internal object MusicPodcasts {
    data class State(
        /** Marked by hand: video id -> podcast or music. */
        val songs: Map<String, Boolean> = emptyMap(),
        /** Whole shows marked by hand, by [showKey]. */
        val shows: Map<String, Boolean> = emptyMap(),
        /** Episodes YouTube labelled, for copies of a song saved before the label was kept. */
        val labelled: Set<String> = emptySet(),
        val spots: Map<String, PodcastSpot> = emptyMap(),
    ) {
        fun isPodcast(song: Song): Boolean = songs[song.videoId] ?: shows[showKey(song)]
            ?: (song.isPodcast || song.videoId in labelled)

        /** An episode that's begun and not finished. */
        fun started(videoId: String): PodcastSpot? = spots[videoId]?.takeIf { !it.played && it.positionMs >= MIN_SPOT_MS }
        fun played(videoId: String): Boolean = spots[videoId]?.played == true
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var marks: SharedPreferences? = null
    private var spots: SharedPreferences? = null
    private var profile = -1
    private var lastSavedMs = 0L

    /** The show [song] belongs to. Blank when its credit names none (a card's "Song • Artist" line, no artist). */
    fun showOf(song: Song): String = song.artist.trim().takeUnless { "•" in it || it == "Unknown artist" }.orEmpty()

    fun showKey(song: Song): String = showOf(song).lowercase()

    @Synchronized
    fun init(context: Context, profile: Int) {
        val app = context.applicationContext
        if (marks == null) {
            val store = app.getSharedPreferences("nuvio_music_podcast_marks", Context.MODE_PRIVATE)
            marks = store
            _state.update {
                it.copy(
                    songs = readMarks(store.getString(KEY_SONGS, null)),
                    shows = readMarks(store.getString(KEY_SHOWS, null)),
                    labelled = store.getStringSet(KEY_LABELLED, null).orEmpty().toSet(),
                )
            }
        }
        if (this.profile == profile) return
        this.profile = profile
        val store = app.getSharedPreferences("nuvio_music_podcast_spots_p$profile", Context.MODE_PRIVATE)
        spots = store
        _state.update { it.copy(spots = readSpots(store.getString(KEY_SPOTS, null))) }
    }

    fun isPodcast(song: Song): Boolean = _state.value.isPodcast(song)

    /** Keeps YouTube's label for [song], so its saved copies stay podcasts too. */
    fun note(song: Song) {
        if (!song.isPodcast || song.videoId.isBlank() || song.videoId in _state.value.labelled) return
        _state.update { it.copy(labelled = (it.labelled + song.videoId).toList().takeLast(MAX_LABELLED).toSet()) }
        marks?.edit()?.putStringSet(KEY_LABELLED, _state.value.labelled)?.apply()
    }

    /** [known]: the show's downloaded episodes, whose own marks a whole-show mark replaces. */
    fun mark(song: Song, podcast: Boolean, wholeShow: Boolean, known: Collection<String> = emptyList()) {
        val show = showKey(song)
        _state.update {
            if (wholeShow && show.isNotEmpty()) it.copy(songs = it.songs - song.videoId - known.toSet(), shows = it.shows + (show to podcast))
            else it.copy(songs = it.songs + (song.videoId to podcast))
        }
        saveMarks()
    }

    /** Where playing [song] should start: where you stopped, or 0 (not a podcast, finished, or barely begun). */
    fun resumeMs(song: Song): Long = if (isPodcast(song)) _state.value.started(song.videoId)?.positionMs ?: 0L else 0L

    /** The profile was deleted: its number can be given to a new one. */
    @Synchronized
    fun forgetProfile(id: Int) {
        if (profile != id) return
        profile = -1
        spots = null
        _state.update { it.copy(spots = emptyMap()) }
    }

    fun forget(videoId: String) {
        _state.update { it.copy(spots = it.spots - videoId) }
        saveSpots()
    }

    fun setPlayed(videoId: String, played: Boolean) {
        val duration = _state.value.spots[videoId]?.durationMs ?: 0L
        if (played) put(videoId, PodcastSpot(duration, duration, true, System.currentTimeMillis())) else forget(videoId)
        saveSpots()
    }

    /** Called while [song] plays, about twice a second; saved every few seconds. */
    fun track(song: Song, positionMs: Long, durationMs: Long) {
        note(song)
        if (positionMs < MIN_SPOT_MS || !isPodcast(song)) return
        val done = durationMs > 0L && positionMs >= durationMs - maxOf(END_MS, durationMs / 50).coerceAtMost(durationMs / 10)
        val now = System.currentTimeMillis()
        val before = _state.value.spots[song.videoId]
        if (before != null && before.played == done && now - before.atMs in 0L until 1_000L) return
        put(song.videoId, PodcastSpot(positionMs, durationMs, done, now))
        if (done != (before?.played == true) || now - lastSavedMs !in 0L until SAVE_EVERY_MS) saveSpots()
    }

    /** [song] played to its end. */
    fun finished(song: Song) {
        if (isPodcast(song)) setPlayed(song.videoId, true)
    }

    private fun put(videoId: String, spot: PodcastSpot) = _state.update {
        val all = it.spots + (videoId to spot)
        it.copy(spots = if (all.size <= MAX_SPOTS) all else all.entries.sortedByDescending { e -> e.value.atMs }.take(MAX_SPOTS).associate { e -> e.key to e.value })
    }

    private fun saveMarks() {
        fun json(map: Map<String, Boolean>) = JSONObject().apply { map.forEach { (k, v) -> put(k, v) } }.toString()
        marks?.edit()?.putString(KEY_SONGS, json(_state.value.songs))?.putString(KEY_SHOWS, json(_state.value.shows))?.apply()
    }

    private fun saveSpots() {
        lastSavedMs = System.currentTimeMillis()
        val json = JSONObject()
        _state.value.spots.forEach { (id, s) ->
            json.put(id, JSONObject().put("p", s.positionMs).put("d", s.durationMs).put("done", s.played).put("at", s.atMs))
        }
        spots?.edit()?.putString(KEY_SPOTS, json.toString())?.apply()
    }

    private fun readMarks(raw: String?): Map<String, Boolean> = runCatching {
        val json = JSONObject(raw ?: return emptyMap())
        json.keys().asSequence().associateWith { json.optBoolean(it) }
    }.getOrDefault(emptyMap())

    private fun readSpots(raw: String?): Map<String, PodcastSpot> = runCatching {
        val json = JSONObject(raw ?: return emptyMap())
        json.keys().asSequence().mapNotNull { id ->
            val o = json.optJSONObject(id) ?: return@mapNotNull null
            id to PodcastSpot(o.optLong("p"), o.optLong("d"), o.optBoolean("done"), o.optLong("at"))
        }.toMap()
    }.getOrDefault(emptyMap())

    private const val KEY_SONGS = "songs"
    private const val KEY_SHOWS = "shows"
    private const val KEY_LABELLED = "labelled"
    private const val KEY_SPOTS = "spots"
    private const val MIN_SPOT_MS = 15_000L
    private const val END_MS = 30_000L
    private const val SAVE_EVERY_MS = 5_000L
    private const val MAX_SPOTS = 1_000
    private const val MAX_LABELLED = 3_000
}
