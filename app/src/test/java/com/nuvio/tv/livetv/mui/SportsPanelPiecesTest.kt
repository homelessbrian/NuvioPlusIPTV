package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.mui.PanelPiece.HIGHLIGHTED
import com.nuvio.tv.livetv.mui.PanelPiece.HIGHLIGHTED_SLIM
import com.nuvio.tv.livetv.mui.PanelPiece.ONE_PLAY
import com.nuvio.tv.livetv.mui.PanelPiece.PLAYING
import com.nuvio.tv.livetv.mui.PanelPiece.PLAYING_SLIM
import com.nuvio.tv.livetv.mui.PanelPiece.TWO_PLAYS
import com.nuvio.tv.livetv.mui.PanelPiece.WATCHING
import com.nuvio.tv.livetv.mui.PanelPiece.WATCHING_LINE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Sports panel under its video: everything it shows fits, with sizes as measured on a TV (in dp). */
class SportsPanelPiecesTest {
    private val heights = mapOf(
        HIGHLIGHTED to 104, PLAYING to 104, HIGHLIGHTED_SLIM to 47, PLAYING_SLIM to 47,
        TWO_PLAYS to 77, ONE_PLAY to 56, WATCHING to 75, WATCHING_LINE to 30,
    )

    private fun pieces(room: Int, highlighted: Boolean = true, playing: Boolean = true, plays: Int = 2, watching: Boolean = true) =
        panelPieces(highlighted, playing, plays, watching, room, GAP) { heights.getValue(it) }

    @Test
    fun `everything shows in full when it fits`() {
        assertEquals(listOf(HIGHLIGHTED, PLAYING, TWO_PLAYS, WATCHING), pieces(390))
        assertEquals(listOf(PLAYING, TWO_PLAYS, WATCHING), pieces(DEFAULT_ROOM, highlighted = false))
    }

    @Test
    fun `highlighting another game at the default size keeps the channel and moves nothing below the scores`() {
        val shown = pieces(DEFAULT_ROOM)
        assertEquals(listOf(HIGHLIGHTED_SLIM, PLAYING_SLIM, TWO_PLAYS, WATCHING), shown)
        assertEquals(heights.getValue(PLAYING), heights.getValue(HIGHLIGHTED_SLIM) + GAP + heights.getValue(PLAYING_SLIM))
    }

    @Test
    fun `at Extra large the scores and the channel stay`() {
        assertEquals(listOf(HIGHLIGHTED_SLIM, PLAYING_SLIM, WATCHING_LINE), pieces(EXTRA_LARGE_ROOM))
        assertEquals(listOf(PLAYING, WATCHING_LINE), pieces(EXTRA_LARGE_ROOM, highlighted = false))
    }

    @Test
    fun `the scoring list gets shorter before it goes`() {
        assertEquals(listOf(PLAYING, ONE_PLAY, WATCHING), pieces(260, highlighted = false))
        assertEquals(listOf(PLAYING, WATCHING), pieces(200, highlighted = false))
    }

    @Test
    fun `nothing shown is cut off whatever the room`() {
        for (highlighted in listOf(true, false)) for (playing in listOf(true, false)) for (plays in 0..2) for (watching in listOf(true, false)) {
            for (room in 104..500) {
                val used = pieces(room, highlighted, playing, plays, watching).sumOf { heights.getValue(it) + GAP } - GAP
                assertTrue("$used in $room", used <= room)
            }
        }
    }

    @Test
    fun `only what is there is shown`() {
        assertEquals(listOf(HIGHLIGHTED, WATCHING), pieces(DEFAULT_ROOM, playing = false, plays = 0))
        assertEquals(listOf(WATCHING), pieces(DEFAULT_ROOM, highlighted = false, playing = false, plays = 0))
        assertEquals(emptyList<PanelPiece>(), pieces(DEFAULT_ROOM, highlighted = false, playing = false, plays = 0, watching = false))
    }

    private companion object {
        const val GAP = 10
        /** What is left under the video at the default Interface size and at Extra large. */
        const val DEFAULT_ROOM = 300
        const val EXTRA_LARGE_ROOM = 147
    }
}
