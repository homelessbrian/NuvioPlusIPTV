package com.nuvio.tv.livetv.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveHlsDetectionTest {
    @Test fun `extensionless HLS is recognized from a path or output parameter`() {
        for (url in listOf(
            "http://fixture.invalid/hls/channel",
            "http://fixture.invalid/live/channel?output_format=hls",
            "http://fixture.invalid/live/channel?output_format=m3u8",
            "http://fixture.invalid/live/channel.m3u8",
        )) {
            assertTrue(url, LiveStreamFormats.isHls(url))
        }
        assertFalse(LiveStreamFormats.isHls("http://fixture.invalid/live/channel.ts"))
    }

    @Test fun `a resolved MIME controls a link with misleading format clues`() {
        assertTrue(LiveStreamFormats.isHls("http://fixture.invalid/live/channel", MimeTypes.APPLICATION_M3U8))
        assertFalse(LiveStreamFormats.isHls("http://fixture.invalid/hls/channel", MimeTypes.VIDEO_MP2T))
    }
}
