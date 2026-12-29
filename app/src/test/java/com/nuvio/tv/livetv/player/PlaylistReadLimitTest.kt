package com.nuvio.tv.livetv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class PlaylistReadLimitTest {
    /** A plain stream that never ends, as a provider sends on a link that only looks like HLS. */
    private class EndlessTs : InputStream() {
        var sent = 0L
        override fun read(): Int { sent++; return if (sent % 188 == 1L) 0x47 else 0 }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            for (i in 0 until len) b[off + i] = read().toByte()
            return len
        }
    }

    @Test fun `a never-ending stream on a playlist link is given up at its first bytes`() {
        val stream = EndlessTs()
        assertThrows(IOException::class.java) { LiveHttp.readPlaylistText(stream) }
        assertTrue("read ${stream.sent} bytes", stream.sent <= 64 * 1024)
    }

    @Test fun `a playlist that never ends is given up at the size limit`() {
        val endless = object : InputStream() {
            var sent = 0L
            private val head = "#EXTM3U\n".toByteArray()
            override fun read(): Int { val i = sent++; return if (i < head.size) head[i.toInt()].toInt() else '#'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                for (i in 0 until len) b[off + i] = read().toByte()
                return len
            }
        }
        assertThrows(IOException::class.java) { LiveHttp.readPlaylistText(endless) }
        assertTrue("read ${endless.sent} bytes", endless.sent < 64L * 1024 * 1024)
    }

    @Test fun `an ordinary playlist is read whole`() {
        val list = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6.0,\npiece0.ts\n"
        assertEquals(list, LiveHttp.readPlaylistText(ByteArrayInputStream(list.toByteArray())))
    }
}
