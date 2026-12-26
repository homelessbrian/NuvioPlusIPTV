package com.nuvio.tv.livetv.thumbs

import com.nuvio.tv.livetv.model.LiveTvLoadReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekThumbSummaryTest {
    @Test fun `the video is described by size, codec and HDR type`() {
        assertEquals("3840x2160 hevc, HDR (PQ)", seekThumbVideo(PlayingFormat("video/hevc", 3840, 2160, 6), 0, 0))
        assertEquals("1920x1080 hevc, HDR (HLG)", seekThumbVideo(PlayingFormat("video/hevc", 1920, 1080, 7), 0, 0))
        assertEquals("1920x1080 avc, SDR", seekThumbVideo(PlayingFormat("video/avc", 1920, 1080, 3), 0, 0))
        assertEquals("3840x2160 dolby-vision, Dolby Vision", seekThumbVideo(PlayingFormat("video/dolby-vision", 3840, 2160, null), 0, 0))
        assertEquals("1280x720 codec unknown, HDR type unknown", seekThumbVideo(null, 1280, 720))
    }

    @Test fun `every picture updates the kept totals`() {
        val kept = mutableListOf<String>()
        val diagnostics = SeekThumbDiagnostics(keep = { kept += it }, log = {})
        diagnostics.dropped("0:00", "the fast reader")
        diagnostics.dropped("0:25", "the fast reader")
        assertEquals("0 shown (0 look blank), 2 black thrown away, 0 missing", kept.last())
    }

    @Test fun `the summary stays in the report after later lines push everything else out`() {
        val lines = LiveTvLoadReport.lines.value
        val kept = LiveTvLoadReport.thumbnails.value
        try {
            LiveTvLoadReport.thumbnails.value = emptyMap()
            (1..4).forEach { LiveTvLoadReport.keepThumbnailLine(it, "video $it") }
            LiveTvLoadReport.keepThumbnailLine(4, "video 4 again")
            repeat(200) { LiveTvLoadReport.add("later line $it") }
            assertEquals(
                listOf("Seek thumbnails: video 2", "Seek thumbnails: video 3", "Seek thumbnails: video 4 again"),
                LiveTvLoadReport.thumbnailLines()
            )
            assertTrue("Seek thumbnails: video 4 again" in LiveTvLoadReport.fullText())
        } finally {
            LiveTvLoadReport.lines.value = lines
            LiveTvLoadReport.thumbnails.value = kept
        }
    }
}
