/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.media.MediaFormat
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.model.ReportShortener
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class VideoPlaybackReportTest {
    @Test fun renderedTrackAndDecoderOutputAreIndependentOfPreferenceAndDisplay() {
        val format = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_VP9)
            .setWidth(1920).setHeight(1080).setLabel("private title").setId("private id")
            .setCodecs("https://invalid.example/private").setColorInfo(
                ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084)
                    .setColorSpace(C.COLOR_SPACE_BT2020).setLumaBitdepth(10).build()
            ).build()
        val output = MediaFormat().apply {
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setString("private", "private metadata")
        }
        val event = EventTime(0, Timeline.EMPTY, 0, null, 0, Timeline.EMPTY, 0, null, 0, 0)
        val report = VideoPlaybackReport("avc", MimeTypes.VIDEO_H264, null)
        val decoder = "c2.fixture.vp9.decoder"
        report.onVideoDecoderInitialized(event, decoder, 0, 0)
        report.onVideoFrameAboutToBeRendered(0, 0, format, output)
        report.onRenderedFirstFrame(event, Any(), 0)
        val first = LiveTvLoadReport.lines.value.last { decoder in it }
        assertTrue(first.contains("preference H.264, playing VP9 1920x1080 10-bit transfer HDR PQ BT.2020"))
        assertTrue(first.contains("decoder output transfer SDR, decoder $decoder, display HDR support unknown"))
        assertFalse(first.contains("private"))

        // Same decoder and MIME, different adaptive rendition. Exit without a second first frame.
        report.onVideoFrameAboutToBeRendered(1, 1, format.buildUpon().setWidth(1280).setHeight(720).build(), output)
        report.finish()
        val last = LiveTvLoadReport.lines.value.last { decoder in it }
        assertTrue(last.contains("1280x720"))
        val copied = ReportShortener.shorten("TV", listOf(first, last), 1900)
        assertTrue(copied.contains("1920x1080") && copied.contains("1280x720"))
        val busy = listOf(first, last) + List(20) { "Guide ready in 10s " + 'a'.plus(it) }
        assertTrue(ReportShortener.shorten("TV", busy, 310).contains("1280x720"))
    }

    @Test fun missingOrMalformedMetadataDoesNotImplySdr() {
        val output = MediaFormat().apply { setString(MediaFormat.KEY_COLOR_TRANSFER, "unavailable") }
        val description = VideoPlaybackReport.describePicture(Format.Builder().build(), output)
        assertEquals("unknown codec transfer unknown, decoder output transfer unknown", description)
        assertEquals("none", VideoPlaybackReport.displayTypes(intArrayOf()))
        assertEquals("HDR10/HLG", VideoPlaybackReport.displayTypes(intArrayOf(
            Display.HdrCapabilities.HDR_TYPE_HDR10, Display.HdrCapabilities.HDR_TYPE_HLG
        )))
    }
}
