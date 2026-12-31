/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The part of a live stream YouTube still keeps, from its start to the moment this was made, as a finished video. */
internal class LiveRewindSource(val url: String, val durationMs: Long) {
    private val madeAt = SystemClock.elapsedRealtime()
    /** Where the live moment is on this video's own clock; it moves on past the end. */
    fun liveNow(): Long = durationMs + (SystemClock.elapsedRealtime() - madeAt)
}

/** Where a live stream is playing: [behind] ms before live, out of [total] ms you can go back over. */
internal class LiveSpot(val total: Long, val behind: Long) {
    val position: Long get() = (total - behind).coerceAtLeast(0L)
    /** Playing live (a live stream always runs a few seconds behind). */
    val atLive: Boolean get() = behind < LIVE_EDGE_MS
    /** There is something to go back to. */
    val seekable: Boolean get() = total >= MIN_REWIND_MS
}

private const val LIVE_EDGE_MS = 25_000L
private const val MIN_REWIND_MS = 60_000L
/** YouTube keeps the last 12 hours of a live stream; a little less, so its oldest pieces are still there. */
private const val KEPT_MS = (12 * 60 - 5) * 60_000L

/**
 * Going back in a live stream. The stream's own live window is used first. When you go back further than it
 * reaches, [loadRewind] gives everything YouTube still keeps, and playing on to its end comes back to live.
 */
internal class LiveSeek(
    private val player: Player,
    private val scope: CoroutineScope,
    /** Makes a fresh [LiveRewindSource]; null when this stream has none. */
    private val loadRewind: suspend () -> LiveRewindSource?,
    /** Puts the live stream on. */
    private val openLive: () -> Unit,
    private val openRewind: (LiveRewindSource, startMs: Long) -> Unit,
) {
    /** Playing now, when that isn't the live stream itself. */
    private var rewind: LiveRewindSource? = null
    /** The first one made: how far back this stream can go. */
    private var reach: LiveRewindSource? = null
    private var refused = false
    /** YouTube refused the spot you went back to, so playing went on at live. Until you go back again. */
    private var returned = false
    /** Where the player is on its way to, while the other source loads. */
    private var wanted: Long? = null
    /** That source is being made: more presses only move [wanted]. */
    private var loading = false

    /** Finds out how far back the stream goes. */
    fun start() {
        scope.launch { reach = loadRewind() }
    }

    private val window: Long get() = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L

    fun spot(): LiveSpot {
        val playing = rewind
        val back = ((playing ?: reach.takeIf { !refused })?.liveNow() ?: 0L).coerceAtMost(KEPT_MS)
        val total = maxOf(back, if (playing == null) window else 0L)
        val behind = wanted ?: when {
            playing != null -> playing.liveNow() - player.currentPosition
            window > 0L -> window - player.currentPosition
            else -> 0L
        }
        return LiveSpot(total, behind.coerceIn(0L, maxOf(total, 0L)))
    }

    fun jump(deltaMs: Long) = goTo(spot().behind - deltaMs)

    fun goLive() = goTo(0L)

    /** Plays from [behindMs] before live. */
    fun goTo(behindMs: Long) {
        val spot = spot()
        val target = behindMs.coerceIn(0L, spot.total)
        val playing = rewind
        if (target >= LIVE_EDGE_MS) returned = false
        if (target < LIVE_EDGE_MS) {
            wanted = null
            if (playing != null) backToLive(0L) else player.seekToDefaultPosition()
            player.play()
            return
        }
        if (playing != null) {
            val at = playing.liveNow() - target
            if (at <= playing.durationMs - 5_000L) player.seekTo(at.coerceAtLeast(0L)) else backToLive(target)
            return
        }
        when {
            wanted == null && window > 0L && target <= window - 2_000L -> player.seekTo(window - target)
            reach != null && !refused -> openFrom(target)
            else -> player.seekTo(0L)
        }
    }

    private fun openFrom(behindMs: Long) {
        wanted = behindMs
        if (loading) return
        loading = true
        scope.launch {
            val source = try { loadRewind() } finally { loading = false }
            // Moved on to another spot (or back to live) while this was being made.
            val target = wanted ?: return@launch
            wanted = null
            if (source == null) {
                refused = true
                if (rewind == null) player.seekTo(0L)
                return@launch
            }
            rewind = source
            openRewind(source, (source.liveNow() - target).coerceIn(0L, (source.durationMs - 1_000L).coerceAtLeast(0L)))
        }
    }

    /** New links for the live stream: goes on from the same spot. */
    fun reopen() {
        backToLive(spot().behind)
        if (reach == null) start()
    }

    private fun backToLive(behindMs: Long) {
        rewind = null
        wanted = behindMs.takeIf { it >= LIVE_EDGE_MS }
        openLive()
    }

    /** The live stream is ready again: go to the spot asked for, if its window reaches that far. */
    fun onReady() {
        if (rewind != null) return
        val target = wanted ?: return
        if (window <= 0L) return
        wanted = null
        if (target <= window - 2_000L) player.seekTo(window - target)
    }

    /** True: the end of what was kept, not of the stream; it plays on. */
    fun onEnded(): Boolean {
        val playing = rewind ?: return false
        val behind = playing.liveNow() - playing.durationMs
        if (behind < 2 * LIVE_EDGE_MS) backToLive(behind) else openFrom(behind)
        return true
    }

    /** True: handled, playing goes on at the live moment. */
    fun onError(error: PlaybackException): Boolean {
        if (rewind != null) {
            refused = true
            wanted = null
            backToLive(0L)
            return true
        }
        if (error.errorCode != PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            // Far back, the pieces may be gone while the links are fine: try live once before asking for new links.
            if (returned || spot().behind < MIN_REWIND_MS || error.mediaHttpStatus() !in setOf(403, 404, 410)) return false
            returned = true
            wanted = null
            player.seekToDefaultPosition()
            player.prepare()
            return true
        }
        // Paused longer than the live window: on from the same spot in what YouTube keeps, else at live.
        val behind = spot().behind
        if (reach != null && !refused && behind >= LIVE_EDGE_MS) {
            openFrom(behind)
            return true
        }
        player.seekToDefaultPosition()
        player.prepare()
        return true
    }
}

/**
 * The engine's open-ended live manifest [mpd] as a finished video of [lengthMs]. Null when it isn't one, or lists no
 * numbered pieces to play.
 */
internal fun closeLiveManifest(mpd: String, lengthMs: Long): String? {
    if ("type=\"dynamic\"" !in mpd || "&amp;sq=" !in mpd && "&sq=" !in mpd || "http" !in mpd.substringAfter("media=\"", "")) return null
    val seconds = String.format(java.util.Locale.ROOT, "PT%d.%03dS", lengthMs / 1000, lengthMs % 1000)
    return mpd.replace("type=\"dynamic\"", "type=\"static\" mediaPresentationDuration=\"$seconds\"")
        .replace(Regex("""\s+minimumUpdatePeriod="[^"]*""""), "")
        // Only the pieces inside the length, not the two days the engine lists. Its times are in microseconds.
        .replace(Regex("""(<S [^>]*d=")(\d+)("[^>]*r=")(\d+)""")) { m ->
            val (start, d, middle, count) = m.destructured
            val needed = d.toLong().takeIf { it > 0L }?.let { lengthMs * 1_000L / it + 1L } ?: count.toLong()
            start + d + middle + minOf(needed, count.toLong())
        }
}
