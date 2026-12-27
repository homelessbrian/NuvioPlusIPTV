package com.nuvio.tv.livetv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistAnswerStartTest {
    private fun HlsPieces.AnswerStart.sees(text: ByteArray) = isPlaylist(text, 0, text.size)

    @Test fun `a playlist is seen across short reads and after a byte order mark`() {
        val start = HlsPieces.AnswerStart()
        assertFalse(start.sees(byteArrayOf(0xEF.toByte(), 0xBB.toByte())))
        assertFalse(start.sees(byteArrayOf(0xBF.toByte()) + "#EXT".toByteArray()))
        assertTrue(start.sees("M3U\n".toByteArray()))
        assertFalse(start.sees("#EXTM3U".toByteArray()))
    }

    @Test fun `a transport stream is never a playlist, whatever it carries later`() {
        val start = HlsPieces.AnswerStart()
        assertFalse(start.sees(byteArrayOf(0x47, 0x40, 0, 0x10)))
        assertFalse(start.sees("#EXTM3U".toByteArray()))
    }
}
