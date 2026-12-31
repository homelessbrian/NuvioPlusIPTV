package com.nuvio.tv.livetv.thumbs

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tv.seekr.previews.android.Seekr
import tv.seekr.previews.android.SeekrTrack
import tv.seekr.previews.android.SeekrTrackResult
import tv.seekr.previews.core.RejectReason
import tv.seekr.previews.core.SeekrContent
import kotlin.math.abs

/**
 * Seekr's pictures for the movie or episode in the main player, used where this TV has none of its
 * own. Nothing is asked until a seek reaches a spot without one, and then once per video. Only the lookup and picture download parts of Seekr's
 * library are used: nothing is ever uploaded. Everything here runs on the main thread.
 */
object SeekrThumbs {
    /** Shorter videos (trailers, clips) carry a title's number without being that title. */
    private const val MIN_DURATION_MS = 5 * 60_000L
    /** How far from where it was fetched a picture may still be shown, while the next one loads. */
    private const val NEAR_MS = 30_000L

    private class Title(val content: SeekrContent, val durationMs: Long) {
        val name = "$content|$durationMs"
        /** The report already says why this video isn't being asked about. */
        var heldNoted = false
        var notNeededNoted = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = SeekrGate { SystemClock.elapsedRealtime() }
    private val _version = MutableStateFlow(0)
    /** Goes up when a picture arrives, so the preview redraws. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private var client: Seekr? = null
    private var clientSaves = -1
    private var title: Title? = null
    private var track: SeekrTrack? = null
    private var lookup: Job? = null
    private var picture: Job? = null
    private var shown: Pair<Long, Bitmap>? = null
    private var wantedMs = 0L

    /** The main player is on [content] (null: nothing Seekr can know). Sends nothing by itself. */
    internal fun open(content: SeekrContent?, durationMs: Long) {
        if (content == null || durationMs < MIN_DURATION_MS) { close(); return }
        val old = title
        // The player's duration settles by a few milliseconds: still the same video.
        if (old != null && old.content == content && abs(old.durationMs - durationMs) < 2_000L) return
        close()
        title = Title(content, durationMs)
    }

    fun close() {
        if (lookup?.isActive == true) LiveTvLoadReport.add("Seekr: the video changed or stopped before the answer came")
        lookup?.cancel()
        picture?.cancel()
        lookup = null
        picture = null
        title = null
        track = null
        shown = null
    }

    /** A seek landed on a spot this TV has its own picture of: nothing is sent. */
    fun notNeeded() {
        val t = title ?: return
        // Once per video, and only before anything has been asked about it.
        if (t.notNeededNoted || track != null || lookup != null) return
        t.notNeededNoted = true
        LiveTvLoadReport.add("Seekr: not needed so far, this TV has its own picture")
    }

    /** The user is seeking to [positionMs], where this TV has no picture of its own. */
    fun want(context: Context, positionMs: Long) {
        val settings = SeekrSettings.load(context)
        val t = title ?: return
        if (!settings.ready) return
        wantedMs = positionMs
        if (SeekrSettings.saves != clientSaves) {
            clientSaves = SeekrSettings.saves
            client = Seekr.create(apiKey = settings.apiKey)
            gate.reset()
            lookup?.cancel()
            lookup = null
            track = null
            shown = null
        }
        val ready = track
        if (ready != null) { fetch(ready, positionMs); return }
        val seekr = client ?: return
        if (lookup?.isActive == true) return
        val held = gate.holding(t.name)
        if (held != null) {
            // Without this line a report can't tell "not asked again" from "never tried".
            if (!t.heldNoted) LiveTvLoadReport.add("Seekr: not asked, ${heldBecause(held)}")
            t.heldNoted = true
            return
        }
        t.heldNoted = false
        LiveTvLoadReport.add("Seekr: asking for this video's pictures")
        lookup = scope.launch {
            val result = try {
                seekr.lookupTrack(t.content, t.durationMs, positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SeekrTrackResult.Unavailable
            }
            when (result) {
                is SeekrTrackResult.Found -> {
                    LiveTvLoadReport.add("Seekr: pictures found" + if (result.track.exact) "" else " (from a different length of this video)")
                    track = result.track
                    fetch(result.track, wantedMs)
                }
                SeekrTrackResult.NoPreviews -> note(t, SeekrAnswer.NO_PICTURES, "no pictures for this title")
                is SeekrTrackResult.RateLimited -> note(t, SeekrAnswer.LIMIT, "the limit for this key is used up", result.retryAfterSec)
                is SeekrTrackResult.Rejected -> when (result.reason) {
                    RejectReason.Other -> note(t, SeekrAnswer.NO_PICTURES, "the lookup was refused")
                    else -> note(t, SeekrAnswer.KEY_REFUSED, "the key was refused (${result.reason})")
                }
                SeekrTrackResult.Unavailable -> note(t, SeekrAnswer.UNREACHABLE, "couldn't be reached")
            }
        }
    }

    private fun heldBecause(answer: SeekrAnswer): String = when (answer) {
        SeekrAnswer.NO_PICTURES -> "no pictures for this title last time"
        SeekrAnswer.KEY_REFUSED -> "the key was refused earlier (turn Use Seekr off and on to retry)"
        SeekrAnswer.LIMIT -> "the limit for this key was used up earlier"
        SeekrAnswer.UNREACHABLE -> "it couldn't be reached a moment ago"
    }

    private fun note(t: Title, answer: SeekrAnswer, what: String, retryAfterSec: Int? = null) {
        gate.answer(t.name, answer, retryAfterSec)
        LiveTvLoadReport.add("Seekr: $what")
    }

    private fun fetch(from: SeekrTrack, positionMs: Long) {
        picture?.cancel()
        picture = scope.launch {
            try {
                var thumb = from.thumbnailFor(positionMs) ?: return@launch
                if (seekrUseNext(positionMs, thumb.cueStartMs, thumb.cueEndMs)) {
                    thumb = from.thumbnailFor(thumb.cueEndMs) ?: thumb
                }
                shown = positionMs to thumb.bitmap
                _version.value++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** The picture for [positionMs], or null while there is none. Never blocks. */
    fun frame(positionMs: Long): Bitmap? =
        shown?.takeIf { abs(it.first - positionMs) <= NEAR_MS }?.second
}
