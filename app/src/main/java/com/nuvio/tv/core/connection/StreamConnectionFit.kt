package com.nuvio.tv.core.connection

import android.content.Context
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream

/**
 * Moves streams likely too heavy for the current connection to the bottom of each list and
 * leaves everything else in order. Streams whose bitrate can't be known stay in place.
 */
internal class StreamConnectionFit(
    private val runtimeMinutes: Int,
    private val connectionMbps: Double,
) {
    private val maxBitrateMbps = connectionMbps / BITRATE_HEADROOM

    fun isHeavy(stream: Stream): Boolean {
        val bitrateMbps = stream.averageBitrateMbps(runtimeMinutes) ?: return false
        return bitrateMbps > maxBitrateMbps
    }

    fun applyToGroups(groups: List<AddonStreams>): List<AddonStreams> {
        var result: ArrayList<AddonStreams>? = null
        for (index in groups.indices) {
            val group = groups[index]
            val streams = apply(group.streams)
            if (streams === group.streams && result == null) continue
            if (result == null) result = ArrayList<AddonStreams>(groups.size).apply { addAll(groups.subList(0, index)) }
            result += if (streams === group.streams) group else group.copy(streams = streams)
        }
        return result ?: groups
    }

    fun apply(streams: List<Stream>): List<Stream> {
        if (streams.size < 2) return streams
        var firstHeavy = -1
        var mustMove = false
        for (index in streams.indices) {
            if (isHeavy(streams[index])) {
                if (firstHeavy < 0) firstHeavy = index
            } else if (firstHeavy >= 0) {
                mustMove = true
                break
            }
        }
        if (!mustMove) return streams

        val ordered = ArrayList<Stream>(streams.size)
        val heavy = ArrayList<Stream>(streams.size - firstHeavy)
        for (index in 0 until firstHeavy) ordered += streams[index]
        heavy += streams[firstHeavy]
        for (index in firstHeavy + 1 until streams.size) {
            val stream = streams[index]
            if (isHeavy(stream)) heavy += stream else ordered += stream
        }
        ordered.addAll(heavy)
        return ordered
    }

    companion object {
        private const val BITRATE_HEADROOM = 1.5

        fun capture(context: Context, runtimeMinutes: Int?): StreamConnectionFit? {
            ConnectionSpeedEstimator.ensureLoaded(context)
            if (!ConnectionSpeedEstimator.enabled.value) return null
            val minutes = runtimeMinutes?.takeIf { it > 0 } ?: return null
            val connectionMbps = ConnectionSpeedEstimator.estimateMbps(context) ?: return null
            return StreamConnectionFit(minutes, connectionMbps)
        }

        fun captureByDuration(context: Context, durationMs: Long): StreamConnectionFit? =
            capture(context, (durationMs / 60_000L).toInt().takeIf { durationMs > 0L })
    }
}

private const val MIN_RUNTIME_MINUTES = 10
private const val MAX_RUNTIME_MINUTES = 600
private const val MIN_SIZE_BYTES = 50L * 1024 * 1024
private const val MIN_PLAUSIBLE_MBPS = 0.2
private const val MAX_PLAUSIBLE_MBPS = 200.0

internal fun Stream.averageBitrateMbps(runtimeMinutes: Int): Double? {
    if (runtimeMinutes !in MIN_RUNTIME_MINUTES..MAX_RUNTIME_MINUTES) return null
    val sizeBytes = clientResolve?.stream?.raw?.size ?: behaviorHints?.videoSize ?: return null
    if (sizeBytes < MIN_SIZE_BYTES) return null
    val mbps = sizeBytes * 8.0 / (runtimeMinutes * 60.0) / 1_000_000.0
    return mbps.takeIf { it in MIN_PLAUSIBLE_MBPS..MAX_PLAUSIBLE_MBPS }
}
