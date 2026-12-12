package com.nuvio.tv.livetv.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiveHlsFallbackTest {
    private val hls = "http://fixture.invalid/live/viewer/password/123.m3u8"
    private val ts = "http://fixture.invalid/live/viewer/password/123.ts"

    @Test fun `a speculative fallback is local to its tune`() {
        val attempt = LiveStreamFormats.HlsFallback("unconfirmed", hls)
        assertEquals(ts, attempt.afterFailure(malformed = true, hls)?.url)
        assertEquals(hls, LiveStreamFormats.HlsFallback("unconfirmed", hls).source.url)
        assertEquals(hls, attempt.afterFailure(malformed = false, ts)?.url)
        assertEquals(true, attempt.afterFailure(malformed = true, hls)?.forceTs)
        assertNull(attempt.afterFailure(malformed = false, hls))
    }

    @Test fun `a playing fallback is shared and its failure restores the original`() {
        val attempt = LiveStreamFormats.HlsFallback("confirmed", hls)
        assertNotNull(attempt.afterFailure(malformed = true, hls))
        attempt.started(ts, mimeType = null)
        val tunedAgain = LiveStreamFormats.HlsFallback("confirmed", hls)
        assertEquals(ts, tunedAgain.source.url)
        assertEquals(hls, tunedAgain.afterFailure(malformed = false, ts)?.url)
        assertEquals(hls, LiveStreamFormats.HlsFallback("confirmed", hls).source.url)
    }

    @Test fun `plain TS is remembered for the same requested URL only`() {
        val url = "http://fixture.invalid/hls/channel.m3u8"
        val attempt = LiveStreamFormats.HlsFallback("plain-ts", url)
        assertEquals(true, attempt.afterFailure(malformed = true, url)?.forceTs)
        attempt.started(url, MimeTypes.VIDEO_MP2T)
        assertEquals(true, LiveStreamFormats.HlsFallback("plain-ts", url).source.forceTs)
        assertEquals(false, LiveStreamFormats.HlsFallback("plain-ts", "$url?rotated=true").source.forceTs)
    }
}
