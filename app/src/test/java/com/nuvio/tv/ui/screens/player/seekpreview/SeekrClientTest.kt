package com.nuvio.tv.ui.screens.player.seekpreview

import org.junit.Assert.assertEquals
import org.junit.Test

class SeekrClientTest {
    @Test
    fun parseVttCues_parsesAbsoluteAndXywhTiles() {
        val vtt = """
            WEBVTT

            00:00:00.000 --> 00:00:10.000
            https://sprites.seekr.tv/603/8280000/sheet_001.jpg?exp=123&sig=abc#xywh=0,0,320,180

            00:00:10.000 --> 00:00:20.000
            https://sprites.seekr.tv/603/8280000/sheet_001.jpg?exp=123&sig=abc#xywh=320,0,320,180
        """.trimIndent()

        val cues = SeekrClient.parseVttCues(vtt, "https://sprites.seekr.tv/603/8280000/thumbnails.vtt")
        assertEquals(2, cues.size)
        assertEquals(0L, cues[0].startMs)
        assertEquals(10_000L, cues[0].endMs)
        assertEquals(0, cues[0].x)
        assertEquals(320, cues[0].w)
        assertEquals(180, cues[0].h)
        assertEquals(10_000L, cues[1].startMs)
        assertEquals(320, cues[1].x)
    }
}
