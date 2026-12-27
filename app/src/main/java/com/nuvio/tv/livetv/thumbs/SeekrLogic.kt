package com.nuvio.tv.livetv.thumbs

import tv.seekr.previews.core.SeekrContent

/** The parts of Seekr's fallback pictures that need no Android: which title, and when to ask. */

private val IMDB = Regex("tt\\d+")

/**
 * The title as Seekr looks it up, or null when this isn't one it can know: it takes an IMDb,
 * TMDB or Kitsu number. [contentId] is the movie or show, [videoId] the episode where they differ.
 */
internal fun seekrContent(contentId: String?, videoId: String?, season: Int?, episode: Int?): SeekrContent? {
    val id = listOf(contentId, videoId).firstOrNull { !it.isNullOrBlank() }?.trim() ?: return null
    val parts = id.removePrefix("movie:").removePrefix("series:").split(':', '/')
    if (parts[0] == "kitsu") {
        val kitsu = parts.getOrNull(1)?.toIntOrNull() ?: return null
        val number = episode ?: videoId?.split(':')?.takeIf { it.size >= 3 }?.last()?.toIntOrNull()
        return SeekrContent.Anime(kitsuId = kitsu, episode = number)
    }
    val imdb = parts[0].takeIf { IMDB.matches(it) }
    val tmdb = when {
        imdb != null -> null
        parts[0] == "tmdb" -> parts.getOrNull(1)?.toIntOrNull()
        else -> parts[0].toIntOrNull()
    }
    if (imdb == null && tmdb == null) return null
    return if (season != null && episode != null) {
        SeekrContent.Episode(showTmdbId = tmdb, showImdbId = imdb, season = season, episode = episode)
    } else {
        SeekrContent.Movie(tmdbId = tmdb, imdbId = imdb)
    }
}

/** What a lookup came back with, as far as asking again is concerned. */
internal enum class SeekrAnswer { NO_PICTURES, KEY_REFUSED, LIMIT, UNREACHABLE }

/** Keeps a title without pictures, a refused key or a used-up limit from being asked over and over. */
internal class SeekrGate(private val now: () -> Long) {
    private val waitUntil = HashMap<String, Pair<SeekrAnswer, Long>>()
    private var all: Pair<SeekrAnswer, Long>? = null

    fun mayLook(title: String): Boolean = holding(title) == null

    /** The earlier answer that keeps [title] from being asked now, or null when it may be. */
    @Synchronized
    fun holding(title: String): SeekrAnswer? =
        listOfNotNull(all, waitUntil[title]).firstOrNull { now() < it.second }?.first

    @Synchronized
    fun answer(title: String, answer: SeekrAnswer, retryAfterSec: Int? = null) {
        when (answer) {
            SeekrAnswer.NO_PICTURES -> waitUntil[title] = answer to Long.MAX_VALUE
            SeekrAnswer.KEY_REFUSED -> all = answer to Long.MAX_VALUE
            SeekrAnswer.LIMIT -> all = answer to now() + (retryAfterSec?.takeIf { it > 0 } ?: 3600) * 1000L
            SeekrAnswer.UNREACHABLE -> waitUntil[title] = answer to now() + 60_000L
        }
    }

    /** The key was saved or the switch changed: everything may be asked again. */
    @Synchronized
    fun reset() {
        waitUntil.clear()
        all = null
    }
}

/**
 * Seekr's picture for a spot is the one that starts at or before it. Past the middle, the next
 * one is closer.
 */
internal fun seekrUseNext(positionMs: Long, startMs: Long, endMs: Long): Boolean =
    positionMs - startMs > endMs - positionMs

/** A key as typed or pasted, or null when it can't be one. */
internal fun seekrKey(typed: String?): String? =
    typed?.trim()?.takeIf { key -> key.length in 8..200 && key.all { it in '!'..'~' } }
