package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.player.HlsPieces
import java.io.File
import kotlin.math.roundToLong

/** Recording-relative times. Keep the video untouched so the viewer can always seek back. */
internal data class CommercialBreak(val startMs: Long, val endMs: Long)

/** One jump per break per viewing. Seeking back explicitly lets the viewer watch that break. */
internal class RecordingAutoSkip {
    private val skipped = mutableSetOf<CommercialBreak>()
    fun claim(interval: CommercialBreak): Boolean = skipped.add(interval)
    fun claimed(interval: CommercialBreak): Boolean = interval in skipped
}

internal sealed interface CommercialScanProgress {
    data class LearningLogo(val seconds: Long = 0) : CommercialScanProgress
    data object RestartAfterLowMemory : CommercialScanProgress
    data class Scanning(val fraction: Float) : CommercialScanProgress
}

internal object RecordingCommercials {
    /** The recording being checked for commercials right now (Recordings shows "Checking…"), or null. */
    val scanning = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val scanProgress = kotlinx.coroutines.flow.MutableStateFlow<CommercialScanProgress>(CommercialScanProgress.LearningLogo())
    /** That check is paused while something plays or records; it carries on from there. */
    val scanPaused = kotlinx.coroutines.flow.MutableStateFlow(false)
    // Several thousand EDL entries fit in this limit. Never read an unbounded network sidecar.
    const val MAX_EDL_BYTES = 256 * 1024
    private val fields = Regex("\\s+")

    fun sidecarName(media: String): String {
        require(media.endsWith(".ts", ignoreCase = true))
        return media.dropLast(3) + ".edl"
    }

    fun active(breaks: List<CommercialBreak>, positionMs: Long): CommercialBreak? {
        val i = breaks.binarySearchBy(positionMs) { it.startMs }
        val candidate = breaks.getOrNull(if (i >= 0) i else -i - 2)
        return candidate?.takeIf { positionMs < it.endMs }
    }

    /** Comskip writes seconds and an EDL action. Cut (0) and commercial (3) are skippable. */
    fun edl(text: String, durationMs: Long): List<CommercialBreak> {
        val intervals = text.lineSequence().mapNotNull { line ->
            val cols = line.trim().split(fields, limit = 4)
            if (cols.size < 3 || (cols[2] != "0" && cols[2] != "3")) return@mapNotNull null
            val start = cols[0].toDoubleOrNull() ?: return@mapNotNull null
            val end = cols[1].toDoubleOrNull() ?: return@mapNotNull null
            if (!start.isFinite() || !end.isFinite() || start < 0 || end <= start) return@mapNotNull null
            val startMs = (start * 1000).roundToLong()
            val endMs = (end * 1000).roundToLong().coerceAtMost(durationMs)
            if (endMs > startMs) CommercialBreak(startMs, endMs) else null
        }.sortedBy { it.startMs }
        val merged = mutableListOf<CommercialBreak>()
        for (interval in intervals) {
            val last = merged.lastOrNull()
            if (last == null || last.endMs < interval.startMs) merged += interval
            else if (interval.endMs > last.endMs) merged[merged.lastIndex] = last.copy(endMs = interval.endMs)
        }
        return merged
    }

    /** Keep the provider's boundaries and fill unmarked breaks from the detector. */
    fun playbackBreaks(playlist: File, detectedEdl: String?, durationMs: Long): List<CommercialBreak> {
        val cues = runCatching { playlistBreaks(playlist) }.getOrDefault(emptyList())
        val detected = edl(detectedEdl.orEmpty(), durationMs)
        if (cues.isEmpty()) return detected
        if (detected.isEmpty()) return cues

        var cueIndex = 0
        val extra = detected.filter { interval ->
            while (cueIndex < cues.size && cues[cueIndex].endMs <= interval.startMs) cueIndex++
            cueIndex == cues.size || interval.endMs <= cues[cueIndex].startMs
        }
        if (extra.isEmpty()) return cues
        val combined = (cues + extra).sortedBy { it.startMs }
        return if (exceedsSkipLimit(combined, durationMs)) cues else combined
    }

    fun exceedsSkipLimit(breaks: List<CommercialBreak>, durationMs: Long): Boolean =
        breaks.sumOf { it.endMs - it.startMs } > durationMs * 0.65

    /** Only marked, saved segments contribute. Gaps or dropped segments have no playback time. */
    fun playlistBreaks(playlist: File): List<CommercialBreak> {
        val video = File(playlist.parentFile, "video.m3u8")
        val separateVideo = video.isFile && playlist.useLines { lines ->
            lines.any { it.startsWith("#EXT-X-STREAM-INF:") }
        }
        val media = if (separateVideo) video else playlist
        val breaks = mutableListOf<CommercialBreak>()
        var cursor = 0L
        var start: Long? = null
        var marked = false
        var duration: Long? = null
        var ended = false
        media.forEachLine { line ->
            when {
                line == HlsPieces.COMMERCIAL_TAG -> marked = true
                line == "#EXT-X-ENDLIST" -> ended = true
                line.startsWith("#EXTINF:") -> {
                    val value = line.substringAfter(':').substringBefore(',').toDoubleOrNull()
                    duration = value?.takeIf { it.isFinite() && it > 0 && it <= 86400 }?.let { (it * 1000).roundToLong() }
                }
                line.isNotBlank() && !line.startsWith('#') -> {
                    val length = duration ?: throw java.io.IOException("Invalid recording segment duration")
                    if (marked && start == null) start = cursor
                    if (!marked) {
                        start?.let { breaks += CommercialBreak(it, cursor) }
                        start = null
                    }
                    cursor += length
                    marked = false
                    duration = null
                }
            }
        }
        if (!ended) return emptyList()
        start?.let { breaks += CommercialBreak(it, cursor) }
        return breaks
    }
}
