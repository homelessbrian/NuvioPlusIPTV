package com.nuvio.tv.livetv.record.optimize

sealed interface HevcConversionResult {
    /** A verified, smaller fragmented MP4. The caller still owns committing it to storage. */
    data class Ready(val bytes: Long, val durationMs: Long, val encoderName: String) : HevcConversionResult
    data class Skipped(val reason: String) : HevcConversionResult
}

/** Decisions shared by the Android adapter and its host tests; no media is changed here. */
internal object HevcOptimizationPolicy {
    const val MAX_SAMPLE_BYTES = 8 * 1024 * 1024
    const val MIN_VIDEO_BITRATE = 800_000
    const val MAX_DURATION_US = 48L * 60 * 60 * 1_000_000

    fun targetBitrate(videoBytes: Long, durationUs: Long): Int? {
        if (videoBytes <= 0 || durationUs !in 1..MAX_DURATION_US) return null
        val original = videoBytes.toDouble() * 8_000_000.0 / durationUs
        if (!original.isFinite() || original < MIN_VIDEO_BITRATE) return null
        // One balanced setting: retain resolution and frame rate, request 60% of video bitrate.
        return (original * 0.60).coerceIn(500_000.0, Int.MAX_VALUE.toDouble()).toInt()
    }

    fun worthwhile(inputBytes: Long, outputBytes: Long): Boolean =
        inputBytes > 0 && outputBytes > 0 && outputBytes.toDouble() <= inputBytes * 0.95

    fun durationMatches(beforeUs: Long, afterUs: Long): Boolean =
        beforeUs > 0 && afterUs > 0 && kotlin.math.abs(beforeUs - afterUs) <= 500_000L

    fun framesMatch(before: Long, after: Long): Boolean =
        before > 1 && after > 1 && kotlin.math.abs(before - after) <= 1
}
