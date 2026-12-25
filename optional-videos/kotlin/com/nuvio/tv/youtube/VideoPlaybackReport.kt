/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.DecoderReuseEvaluation
import com.nuvio.tv.livetv.model.LiveTvLoadReport

/** Per player. A preference, a rendered track and the display's capabilities can all differ. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class VideoPlaybackReport(
    preference: String,
    firstMime: String,
    display: Display?,
    initialClient: String? = null,
) : AnalyticsListener, VideoFrameMetadataListener {
    @Volatile var clientName: String = initialClient?.takeIf { SAFE_NAME.matches(it) } ?: "unknown"
    private val choice = when (preference) {
        "avc" -> "H.264"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        else -> "Auto (${codec(firstMime)} first)"
    }
    @Suppress("DEPRECATION")
    private val displayHdr = runCatching {
        if (Build.VERSION.SDK_INT >= 34) display?.mode?.supportedHdrTypes
        else display?.hdrCapabilities?.supportedHdrTypes
    }.getOrNull()
    private var initializedDecoder = "unknown"
    private var inputPicture = "unknown"
    private var renderedDecoder: String? = null
    private var lastLine: String? = null

    // Only the playback thread touches these two references. Publish just a sanitized description
    // to the application thread. Never log the Format, MediaItem, manifest or error message.
    private var input: Format? = null
    private var output: MediaFormat? = null
    @Volatile private var picture: String? = null

    override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?
    ) {
        if (format === input && mediaFormat === output) return
        input = format
        output = mediaFormat
        picture = describePicture(format, mediaFormat)
    }

    override fun onVideoDecoderInitialized(
        eventTime: EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long
    ) {
        initializedDecoder = decoderName.takeIf { DECODER_NAME.matches(it) } ?: "unknown"
    }

    override fun onVideoInputFormatChanged(eventTime: EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        inputPicture = buildString {
            append(codec(format.sampleMimeType))
            if (format.width > 0 && format.height > 0) append(" ${format.width}x${format.height}")
            if (format.frameRate > 0) append(" ${format.frameRate}fps")
            append(" transfer ${transfer(format.colorInfo?.colorTransfer)}")
        }
    }

    override fun onRenderedFirstFrame(eventTime: EventTime, output: Any, renderTimeMs: Long) {
        renderedDecoder = initializedDecoder
        publish()
    }

    override fun onPlayerError(eventTime: EventTime, error: PlaybackException) {
        // Error messages and media URLs can contain credentials or signed tokens.
        val causes = generateSequence<Throwable>(error) { it.cause }.take(12).toList()
        val cause = causes.lastOrNull()?.javaClass?.simpleName?.takeIf { SAFE_NAME.matches(it) } ?: "unknown"
        val codecDiagnostic = causes.filterIsInstance<MediaCodec.CodecException>().firstOrNull()
            ?.diagnosticInfo?.takeIf { SAFE_NAME.matches(it) } ?: "none"
        val status = error.mediaHttpStatus()?.toString() ?: "none"
        val device = listOf(Build.MANUFACTURER, Build.MODEL).joinToString("/")
            .replace(Regex("[^A-Za-z0-9 _./-]"), "_").take(80)
        LiveTvLoadReport.add(
            "NuTube: error ${error.errorCodeName}, HTTP $status, position ${eventTime.currentPlaybackPositionMs}ms, " +
                "client $clientName, input $inputPicture, decoder $initializedDecoder, cause $cause, " +
                "codec diagnostic $codecDiagnostic, preference $choice, device $device API ${Build.VERSION.SDK_INT}"
        )
    }

    // An adaptive switch can reuse the decoder without another first-frame event. Keep the last
    // picture on exit, even if other activity pushed the original line out of the rolling report.
    fun finish() = publish()

    private fun publish() {
        val decoder = renderedDecoder ?: return
        val line = "NuTube: preference $choice, client $clientName, playing ${picture ?: "unknown"}, decoder $decoder, " +
            "display HDR support ${displayTypes(displayHdr)}"
        if (line == lastLine && LiveTvLoadReport.lines.value.any { it.endsWith(line) }) return
        LiveTvLoadReport.add(line)
        lastLine = line
    }

    companion object {
        private val SAFE_NAME = Regex("[A-Za-z0-9_.-]{1,120}")
        private val DECODER_NAME = Regex("[A-Za-z0-9_.-]{1,96}")

        private fun codec(mime: String?) = when (mime) {
            MimeTypes.VIDEO_H264 -> "H.264"
            MimeTypes.VIDEO_H265 -> "HEVC"
            MimeTypes.VIDEO_VP9 -> "VP9"
            MimeTypes.VIDEO_VP8 -> "VP8"
            MimeTypes.VIDEO_AV1 -> "AV1"
            MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
            else -> "unknown codec"
        }

        private fun transfer(value: Int?) = when (value) {
            C.COLOR_TRANSFER_SDR -> "SDR"
            C.COLOR_TRANSFER_ST2084 -> "HDR PQ"
            C.COLOR_TRANSFER_HLG -> "HDR HLG"
            C.COLOR_TRANSFER_LINEAR -> "linear"
            C.COLOR_TRANSFER_GAMMA_2_2 -> "gamma 2.2"
            else -> "unknown"
        }

        private fun MediaFormat?.number(key: String) =
            runCatching { this?.takeIf { it.containsKey(key) }?.getInteger(key) }.getOrNull()

        internal fun describePicture(format: Format, output: MediaFormat?) = buildString {
            append(codec(format.sampleMimeType))
            if (format.width > 0 && format.height > 0) append(" ${format.width}x${format.height}")
            if (format.frameRate > 0) append(" ${format.frameRate}fps")
            val color = format.colorInfo
            color?.lumaBitdepth?.takeIf { it > 0 }?.let { append(" $it-bit") }
            append(" transfer ${transfer(color?.colorTransfer)}")
            when (color?.colorSpace) {
                C.COLOR_SPACE_BT709 -> append(" BT.709")
                C.COLOR_SPACE_BT601 -> append(" BT.601")
                C.COLOR_SPACE_BT2020 -> append(" BT.2020")
            }
            when (color?.colorRange) {
                C.COLOR_RANGE_FULL -> append(" full")
                C.COLOR_RANGE_LIMITED -> append(" limited")
            }
            append(", decoder output transfer ${transfer(output.number(MediaFormat.KEY_COLOR_TRANSFER))}")
        }

        internal fun displayTypes(types: IntArray?): String = when {
            types == null -> "unknown"
            types.isEmpty() -> "none"
            else -> types.joinToString("/") {
                when (it) {
                    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                    Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                    Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                    else -> "other"
                }
            }
        }
    }
}
