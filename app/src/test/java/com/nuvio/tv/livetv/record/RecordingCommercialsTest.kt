package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.player.HlsPieces
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingCommercialsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun comskipActionsAndBoundaries() {
        val breaks = RecordingCommercials.edl("""
            05.25   10.500   0
            8 12 3
            12 13 3
            14 15 1
            15 16 2
            16 99 3
            NaN 5 0
            2 Infinity 0
            20 15 0
            -1 5 0
            malformed
        """.trimIndent(), 20_000)
        assertEquals(listOf(CommercialBreak(5250, 13000), CommercialBreak(16000, 20000)), breaks)
        assertNull(RecordingCommercials.active(breaks, 5249))
        assertEquals(13000L, RecordingCommercials.active(breaks, 5250)?.endMs)
        assertNull(RecordingCommercials.active(breaks, 13000))
        assertNull(RecordingCommercials.active(breaks, 20000))
    }

    private val connection = { url: String, _: Map<String, String> ->
        object : HttpURLConnection(URL(url)) {
            override fun connect() {}
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun getInputStream() = ByteArrayInputStream(byteArrayOf(0x47))
            override fun getContentLengthLong() = 1L
        }
    }

    @Test fun rollsAcrossRefreshesAndUsesTheSavedVideoTimeline() {
        val track = HlsPieces.Track("http://example.invalid/video.m3u8", temp.root, "v", emptyMap(), connection)
        track.recordCommercialCues = true
        track.saveNew(HlsPieces.parseMedia("""
            #EXT-X-MEDIA-SEQUENCE:90
            #EXTINF:6,
            a.ts
            #EXT-X-CUE-OUT:DURATION=12
            #EXTINF:6,
            b.ts
        """.trimIndent(), recordCommercialCues = true)) { 0 }
        track.saveNew(HlsPieces.parseMedia("""
            #EXT-X-MEDIA-SEQUENCE:91
            #EXT-X-CUE-OUT:12
            #EXTINF:6,
            b.ts
            #EXT-X-CUE-OUT-CONT:ElapsedTime=6,Duration=12
            #EXTINF:6,
            c.ts
            #EXT-X-CUE-IN
            #EXT-X-DISCONTINUITY
            #EXTINF:5,
            d.ts
        """.trimIndent(), recordCommercialCues = true)) { 0 }
        val video = File(temp.root, "video.m3u8")
        val master = File(temp.root, "index.m3u8")
        HlsPieces.writeMaster(master, HlsPieces.Choice("video", "audio", null, "BANDWIDTH=1000"), video.name, "audio.m3u8")
        track.write(video, ended = false)
        assertTrue(RecordingCommercials.playlistBreaks(master).isEmpty())
        track.write(video, ended = true)
        assertEquals(listOf(CommercialBreak(6000, 18000)), RecordingCommercials.playlistBreaks(master))
    }

    @Test fun noDiscontinuityGuessAndNoRunawayBreak() {
        val pieces = HlsPieces.parseMedia("""
            #EXT-X-DISCONTINUITY
            #EXTINF:6,
            a.ts
            #EXT-X-CUE-OUT-CONT:18/24
            #EXTINF:6,
            b.ts
            #EXTINF:6,
            c.ts
            #EXT-X-CUE-OUT
            #EXTINF:6,
            d.ts
        """.trimIndent(), recordCommercialCues = true).pieces
        assertEquals(listOf(false, true, false, false), pieces.map { it.commercial })
    }

    @Test fun unboundedBreakNeedsClosingCueAndOnlyRetainedSegmentsCount() {
        val track = HlsPieces.Track("http://example.invalid/media", temp.root, "", emptyMap(), connection)
        track.recordCommercialCues = true
        val media = HlsPieces.parseMedia("""
            #EXTINF:10,
            dropped.ts
            #EXT-X-CUE-OUT
            #EXTINF:8.125,
            a.ts
            #EXT-X-CUE-IN
            #EXTINF:5,
            b.ts
        """.trimIndent(), recordCommercialCues = true)
        track.saveNew(media) { 1 }
        val file = File(temp.root, "index.m3u8")
        track.write(file, ended = true)
        assertEquals(listOf(CommercialBreak(0, 8125)), RecordingCommercials.playlistBreaks(file))
    }

    @Test fun pauseBufferDoesNotSaveRecordingMarkers() {
        val track = HlsPieces.Track("http://example.invalid/buffer", temp.root, "", emptyMap(), connection)
        track.saveNew(HlsPieces.parseMedia("#EXT-X-CUE-OUT:6\n#EXTINF:6,\na.ts")) { 0 }
        val file = File(temp.root, "index.m3u8")
        track.write(file, ended = true)
        assertFalse(file.readText().contains(HlsPieces.COMMERCIAL_TAG))
    }
}
