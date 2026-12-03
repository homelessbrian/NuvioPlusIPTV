package com.nuvio.tv.livetv.sports.probe

import android.net.Uri
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SportsProbeHlsPlaylistParserTest {
    private val parser = SportsProbeHlsPlaylistParserFactory().createPlaylistParser()
    private val playlistUri = Uri.parse("https://fixture.invalid/sports/channel.m3u8")

    @Test fun `first usable complete segment retains its range initialization and keys`() {
        val playlist = parser.parse(playlistUri, """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:4
            #EXT-X-MEDIA-SEQUENCE:7
            #EXT-X-DISCONTINUITY-SEQUENCE:2
            #EXT-X-PROGRAM-DATE-TIME:2025-01-01T00:00:00Z
            #EXT-X-GAP
            #EXTINF:4.0,
            gap.m4s
            #EXT-X-DISCONTINUITY
            #EXT-X-KEY:METHOD=AES-128,URI="init.key",IV=0x00000000000000000000000000000001
            #EXT-X-MAP:URI="media.mp4",BYTERANGE="256@16"
            #EXT-X-KEY:METHOD=AES-128,URI="media.key",IV=0x00000000000000000000000000000002
            #EXT-X-BYTERANGE:1024@272
            #EXTINF:4.0,
            media.mp4
            #EXT-X-BYTERANGE:1024
            #EXTINF:4.0,
            media.mp4
        """.trimIndent().byteInputStream()) as HlsMediaPlaylist

        val segment = playlist.segments.single()
        assertTrue(playlist.hasEndTag)
        assertEquals(playlistUri.toString(), playlist.baseUri)
        assertEquals(8L, playlist.mediaSequence)
        assertEquals(3, playlist.discontinuitySequence)
        assertEquals(Instant.parse("2025-01-01T00:00:04Z").toEpochMilli() * 1_000, playlist.startTimeUs)
        assertEquals(4_000_000L, playlist.durationUs)
        assertEquals(0L, segment.relativeStartTimeUs)
        assertEquals(0, segment.relativeDiscontinuitySequence)
        assertEquals("media.mp4", segment.url)
        assertEquals(272L, segment.byteRangeOffset)
        assertEquals(1_024L, segment.byteRangeLength)
        assertEquals("media.key", segment.fullSegmentEncryptionKeyUri)
        assertEquals("0x00000000000000000000000000000002", segment.encryptionIV)

        val init = checkNotNull(segment.initializationSegment)
        assertEquals("media.mp4", init.url)
        assertEquals(16L, init.byteRangeOffset)
        assertEquals(256L, init.byteRangeLength)
        assertEquals("init.key", init.fullSegmentEncryptionKeyUri)
        assertEquals("0x00000000000000000000000000000001", init.encryptionIV)
    }

    @Test fun `first published independent part can be read without any preload or reload`() {
        val playlist = parser.parse(playlistUri, """
            #EXTM3U
            #EXT-X-VERSION:9
            #EXT-X-TARGETDURATION:4
            #EXT-X-MEDIA-SEQUENCE:13
            #EXT-X-PART-INF:PART-TARGET=0.5
            #EXT-X-SERVER-CONTROL:CAN-BLOCK-RELOAD=YES,PART-HOLD-BACK=1.5
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-PART:DURATION=0.5,URI="dependent.m4s"
            #EXT-X-PART:DURATION=0.5,URI="first.m4s",INDEPENDENT=YES,BYTERANGE="500@12"
            #EXT-X-PART:DURATION=0.5,URI="later.m4s",INDEPENDENT=YES
            #EXT-X-PRELOAD-HINT:TYPE=PART,URI="not-published.m4s"
        """.trimIndent().byteInputStream()) as HlsMediaPlaylist

        val segment = playlist.segments.single()
        assertEquals("first.m4s", segment.url)
        assertEquals("init.mp4", segment.initializationSegment?.url)
        assertEquals(12L, segment.byteRangeOffset)
        assertEquals(500L, segment.byteRangeLength)
        assertEquals(500_000L, playlist.durationUs)
        assertEquals(13L, playlist.mediaSequence)
        assertEquals(0L, segment.relativeStartTimeUs)
        assertTrue(playlist.hasEndTag)
        assertTrue(playlist.trailingParts.isEmpty())
        assertTrue(segment.parts.isEmpty())
        assertFalse(playlist.serverControl.canBlockReload)
    }

    @Test fun `playlist with only a preload hint has no media to check`() {
        val manifest = """
            #EXTM3U
            #EXT-X-VERSION:9
            #EXT-X-TARGETDURATION:4
            #EXT-X-PART-INF:PART-TARGET=0.5
            #EXT-X-PRELOAD-HINT:TYPE=PART,URI="not-published.m4s"
        """.trimIndent()

        assertThrows(ParserException::class.java) {
            parser.parse(playlistUri, manifest.byteInputStream())
        }
    }

    @Test fun `master keeps first video variant without alternate audio or subtitles`() {
        val playlist = parser.parse(playlistUri, """
            #EXTM3U
            #EXT-X-DEFINE:NAME="folder",VALUE="video"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="stereo",NAME="English",URI="audio.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="captions",NAME="English",URI="subtitles.m3u8"
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=750000,CODECS="avc1.640028",URI="trick-play.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=64000,CODECS="mp4a.40.2"
            audio-only.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,CODECS="avc1.640028,mp4a.40.2",AUDIO="stereo",SUBTITLES="captions"
            {${'$'}folder}/first.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3000000,CODECS="avc1.640028"
            {${'$'}folder}/second.m3u8
        """.trimIndent().byteInputStream()) as HlsMultivariantPlaylist

        val selected = Uri.parse("https://fixture.invalid/sports/video/first.m3u8")
        assertEquals(selected, playlist.variants.single().url)
        assertEquals(listOf(selected), playlist.mediaPlaylistUrls)
        assertEquals("video", playlist.variableDefinitions["folder"])
        assertTrue(playlist.audios.isEmpty())
        assertTrue(playlist.subtitles.isEmpty())
    }
}
