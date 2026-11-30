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

    @Test fun autoSkipJumpsOnceAndAllowsRewindingIntoEachBreak() {
        val breaks = listOf(CommercialBreak(5_000, 15_000), CommercialBreak(90_000, 120_000))
        val session = RecordingAutoSkip()
        fun jump(position: Long) = RecordingCommercials.active(breaks, position)?.takeIf(session::claim)?.endMs
        assertNull(jump(4_999))
        assertEquals(15_000L, jump(5_000))
        assertNull(jump(5_500)) // delayed seek or deliberately rewound into the break
        assertNull(jump(15_000))
        assertEquals(120_000L, jump(91_000))
        assertTrue(RecordingAutoSkip().claim(breaks.first())) // new playback session
    }

    @Test fun acceptsCompleteDetectorOutputButNeverSkipsMostOfARecording() {
        val summary = "FILE PROCESSING COMPLETE  17999 FRAMES AT  2500"
        val edl = "300.04\t360.00\t0\n"
        assertEquals(edl, RecordingCommercialDetector.verifiedEdl(summary, edl, 720_000))
        val withEndTransition = edl + "718.72 720.00 0"
        assertEquals(listOf(CommercialBreak(300_040, 360_000)),
            RecordingCommercials.edl(RecordingCommercialDetector.verifiedEdl(summary, withEndTransition, 720_000), 720_000))
        assertEquals("", RecordingCommercialDetector.verifiedEdl(summary, "0 719.9 0", 720_000))
        assertEquals("", RecordingCommercialDetector.verifiedEdl(summary, "", 720_000))
        assertTrue(runCatching { RecordingCommercialDetector.verifiedEdl(summary, edl, 1_800_000) }.isFailure)
        assertTrue(runCatching { RecordingCommercialDetector.verifiedEdl("incomplete", edl, 720_000) }.isFailure)
        // A live stream's dropped frames leave the count a little short of the saved length.
        assertEquals(edl, RecordingCommercialDetector.verifiedEdl(summary, edl, 745_000))
        assertTrue(runCatching { RecordingCommercialDetector.verifiedEdl(summary, edl, 500_000) }.isFailure)
    }

    @Test fun detectorProgressFollowsDecodedTime() {
        assertEquals(CommercialScanProgress.LearningLogo(300), RecordingCommercialDetector.progress("9000 30.0000 logo", 600_000))
        assertEquals(CommercialScanProgress.Scanning(0.5f), RecordingCommercialDetector.progress("9000 30.0000 scan", 600_000))
        assertEquals(CommercialScanProgress.Scanning(0.5f), RecordingCommercialDetector.progress("9000 30.0000\n", 600_000))
        assertEquals(CommercialScanProgress.Scanning(0.99f), RecordingCommercialDetector.progress("20000 30.0000 scan", 600_000))
        assertEquals(null, RecordingCommercialDetector.progress("500 1.0000", 600_000))
        assertEquals(null, RecordingCommercialDetector.progress("", 600_000))
    }

    @Test fun detectorOnlyFollowsFinishedLocalPlaylists() {
        val master = temp.newFile("index.m3u8")
        val video = temp.newFile("video.m3u8")
        master.writeText("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=400000\nvideo.m3u8")
        video.writeText("#EXTM3U\n#EXTINF:6,\nv1.ts")
        assertTrue(runCatching { RecordingCommercialDetector.validatePlaylist(master) }.isFailure)
        video.appendText("\n#EXT-X-ENDLIST")
        RecordingCommercialDetector.validatePlaylist(master)
        for (uri in listOf("../v1.ts", "https://example.invalid/v1.ts", "/tmp/v1.ts")) {
            video.writeText("#EXTM3U\n#EXTINF:6,\n$uri\n#EXT-X-ENDLIST")
            assertTrue(runCatching { RecordingCommercialDetector.validatePlaylist(master) }.isFailure)
        }
    }

    @Test fun oldRecordingsAndPendingScansRoundTrip() {
        val rec = LiveTvRecording("id", "ch", "Channel", null, "Show", startedAtMs = 10, stopAtMs = 20,
            status = RecordingStatus.DONE, dir = temp.root.path)
        fun roundTrip(value: LiveTvRecording) = LiveTvRecording.fromJson(value.toJson(), value.dir)
        assertFalse(rec.toJson().has("commercialScanPending"))
        assertFalse(rec.toJson().has("detectedCommercials"))
        assertEquals(rec, roundTrip(rec))
        val queued = rec.copy(commercialScanPending = true)
        assertEquals(queued, roundTrip(queued))
        val marked = rec.copy(detectedCommercials = "10 60 0")
        assertEquals(marked, roundTrip(marked))
    }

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

    @Test fun oneProviderBreakKeepsItsTimingAndAllowsTheOtherDetectedBreaks() {
        val playlist = temp.newFile("index.m3u8")
        playlist.writeText("""
            #EXTM3U
            #EXTINF:654,
            before.ts
            #NUVIO-COMMERCIAL
            #EXTINF:122,
            break.ts
            #EXTINF:920,
            after.ts
            #EXT-X-ENDLIST
        """.trimIndent())
        val detected = "205.23 266.93 0\n654.43 776.17 0\n1312.23 1454.03 0\n1572.37 1633.93 0"
        val provider = CommercialBreak(654_000, 776_000)
        assertEquals(listOf(CommercialBreak(205_230, 266_930), provider,
            CommercialBreak(1_312_230, 1_454_030), CommercialBreak(1_572_370, 1_633_930)),
            RecordingCommercials.playbackBreaks(playlist, detected, 1_696_000))
        assertEquals(listOf(provider), RecordingCommercials.playbackBreaks(playlist, null, 1_696_000))
        // Disjoint detector additions must not push auto-skip past the existing safety limit.
        assertEquals(listOf(provider), RecordingCommercials.playbackBreaks(playlist,
            "0 650 0\n780 1200 0", 1_696_000))
        assertEquals(RecordingCommercials.edl(detected, 1_696_000),
            RecordingCommercials.playbackBreaks(File(temp.root, "missing.m3u8"), detected, 1_696_000))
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
