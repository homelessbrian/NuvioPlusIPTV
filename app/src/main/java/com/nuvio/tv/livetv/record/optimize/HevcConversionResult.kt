package com.nuvio.tv.livetv.record.optimize

import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.R

sealed interface HevcConversionResult {
    /** A verified, smaller fragmented MP4. The caller still owns committing it to storage. */
    data class Ready(val bytes: Long, val durationMs: Long, val encoderName: String) : HevcConversionResult
    data class Skipped(val reason: String) : HevcConversionResult
}

/**
 * Stable reason codes for why a conversion was skipped or failed. The code (the enum name)
 * is what travels through [HevcConversionResult.Skipped.reason], [AndroidHevcOptimizer.unavailableReason]
 * and exception messages; the display text is resolved from resources at the place that shows it,
 * so the stored form never freezes in one language. Unknown codes display as-is.
 */
enum class HevcSkipReason(@StringRes val messageRes: Int) {
    ANDROID10(R.string.iptv_rec_hevc_skip_android10),
    NO_ENCODER(R.string.iptv_rec_hevc_skip_no_encoder),
    LOW_BITRATE(R.string.iptv_rec_hevc_skip_low_bitrate),
    RESOLUTION(R.string.iptv_rec_hevc_skip_resolution),
    NO_SPACE(R.string.iptv_rec_hevc_skip_no_space),
    UNVERIFIED(R.string.iptv_rec_hevc_skip_unverified),
    CHANGED(R.string.iptv_rec_hevc_skip_changed),
    NOT_SMALLER(R.string.iptv_rec_hevc_skip_not_smaller),
    UNSUPPORTED(R.string.iptv_rec_hevc_skip_unsupported),
    EXPORT_UNVERIFIED(R.string.iptv_rec_hevc_verify_export),
    VIDEO_NOT_PRESERVED(R.string.iptv_rec_hevc_verify_video),
    TRACKS_CHANGED(R.string.iptv_rec_hevc_verify_tracks),
    MISSING_AUDIO(R.string.iptv_rec_hevc_verify_missing_audio),
    AUDIO_NOT_PRESERVED(R.string.iptv_rec_hevc_verify_audio),
    ENCRYPTED_TRACKS(R.string.iptv_rec_hevc_unsupported_encrypted_tracks),
    NO_MEDIA_TYPE(R.string.iptv_rec_hevc_unsupported_no_media_type),
    AAC_FRAMING(R.string.iptv_rec_hevc_unsupported_aac_framing),
    AAC_CLOCK(R.string.iptv_rec_hevc_unsupported_aac_clock),
    AAC_FORMAT(R.string.iptv_rec_hevc_unsupported_aac_format),
    ALREADY_HEVC(R.string.iptv_rec_hevc_unsupported_already_hevc),
    VIDEO_FORMAT(R.string.iptv_rec_hevc_unsupported_video_format),
    RESOLUTION_ROTATION(R.string.iptv_rec_hevc_unsupported_resolution_rotation),
    HDR_KEPT(R.string.iptv_rec_hevc_unsupported_hdr),
    EXTRA_TRACKS(R.string.iptv_rec_hevc_unsupported_extra_tracks),
    NO_VIDEO_TRACK(R.string.iptv_rec_hevc_unsupported_no_video_track),
    ENCRYPTED_SAMPLE(R.string.iptv_rec_hevc_unsupported_encrypted_sample),
    MEDIA_UNREADABLE(R.string.iptv_rec_hevc_unsupported_media_unreadable),
    TRACKS_CHANGED_READING(R.string.iptv_rec_hevc_unsupported_tracks_changed),
    DURATION_UNMEASURABLE(R.string.iptv_rec_hevc_unsupported_duration),
    AUDIO_UNVERIFIABLE(R.string.iptv_rec_hevc_unsupported_audio),
    AAC_TIMING(R.string.iptv_rec_hevc_unsupported_aac_timing),
    DISCONTINUOUS_TIMESTAMPS(R.string.iptv_rec_hevc_unsupported_discontinuous),
    EMPTY_TRACK(R.string.iptv_rec_hevc_unsupported_empty_track),
    FRAME_RATE(R.string.iptv_rec_hevc_unsupported_frame_rate),
    AVC_HEADER(R.string.iptv_rec_hevc_unsupported_avc_header),
    INTERLACED_HDR(R.string.iptv_rec_hevc_unsupported_interlaced_hdr),
    AVC_SAMPLE_HEADERS(R.string.iptv_rec_hevc_unsupported_avc_samples),
    VIDEO_FORMAT_CHANGED(R.string.iptv_rec_hevc_unsupported_video_format_changed),
    SEI_UNPRESERVABLE(R.string.iptv_rec_hevc_unsupported_sei),
    SEI_INCOMPLETE(R.string.iptv_rec_hevc_unsupported_sei_incomplete),
    SEI_CAPTIONS_HDR(R.string.iptv_rec_hevc_unsupported_sei_captions),
    TRACK_LAYOUT(R.string.iptv_rec_hevc_unsupported_track_layout),
    SEPARATE(R.string.iptv_rec_hevc_fail_separate),
    RECORDING_UNAVAILABLE(R.string.iptv_rec_hevc_fail_recording_unavailable),
    DEST_EXISTS(R.string.iptv_rec_hevc_fail_dest_exists),
    DEST_UNRESERVABLE(R.string.iptv_rec_hevc_fail_dest_unreservable),
    OUTPUT_CLEANUP_FAILED(R.string.iptv_rec_hevc_fail_output_cleanup);

    companion object {
        fun fromCode(code: String?): HevcSkipReason? =
            code?.let { runCatching { valueOf(it) }.getOrNull() }

        /** Resolve a stored reason code to display text; unknown values display as-is. */
        fun resolve(context: Context, reason: String): String =
            fromCode(reason)?.let { context.getString(it.messageRes) } ?: reason
    }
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
