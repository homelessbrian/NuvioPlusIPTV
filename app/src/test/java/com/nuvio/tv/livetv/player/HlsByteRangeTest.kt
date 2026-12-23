package com.nuvio.tv.livetv.player

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HlsByteRangeTest {
    @get:Rule val files = TemporaryFolder()

    private val playlist = """
        #EXTM3U
        #EXT-X-TARGETDURATION:6
        #EXT-X-MAP:URI="all.mp4",BYTERANGE="2@0"
        #EXTINF:6,
        #EXT-X-BYTERANGE:3@2
        all.mp4
        #EXTINF:6,
        #EXT-X-BYTERANGE:4
        all.mp4
        #EXT-X-ENDLIST
    """.trimIndent()

    @Test fun `ranges are read with and without an offset`() {
        val media = HlsPieces.parseMedia(playlist)
        assertEquals(HlsPieces.ByteRange(0, 2), media.mapRange)
        assertEquals(listOf(HlsPieces.ByteRange(2, 3), HlsPieces.ByteRange(5, 4)), media.pieces.map { it.range })
    }

    @Test fun `each piece saves only its range when the server honours it`() = assertSaved(partial = true)

    @Test fun `each piece saves only its range when the server sends the whole file`() = assertSaved(partial = false)

    private fun assertSaved(partial: Boolean) {
        val whole = "IIaaabbbbtail".toByteArray()
        val dir = files.newFolder()
        val track = HlsPieces.Track("https://example.invalid/live.m3u8", dir, "", emptyMap()) { url, headers ->
            object : HttpURLConnection(URL(url)) {
                private val body = headers["Range"]?.takeIf { partial }?.removePrefix("bytes=")?.split('-')
                    ?.let { (from, to) -> whole.copyOfRange(from.toInt(), to.toInt() + 1) } ?: whole
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun getResponseCode() = if (body.size < whole.size) HTTP_PARTIAL else HTTP_OK
                override fun getContentLengthLong() = body.size.toLong()
                override fun getInputStream() = body.inputStream()
            }
        }

        track.saveNew(HlsPieces.parseMedia(playlist)) { 0 }

        assertEquals("II", File(dir, "init.mp4").readText())
        assertEquals(listOf("aaa", "bbbb"), track.saved.map { File(dir, it.name).readText() })
    }
}
