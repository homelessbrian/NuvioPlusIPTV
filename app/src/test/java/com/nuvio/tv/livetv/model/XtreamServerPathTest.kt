package com.nuvio.tv.livetv.model

import org.junit.Assert.assertEquals
import org.junit.Test

class XtreamServerPathTest {
    private fun clean(s: String) = PlaylistSource.cleanXtreamServer(s)

    @Test
    fun `servers at the root stay as before`() {
        assertEquals("http://example.test:8080", clean("example.test:8080"))
        assertEquals("http://example.test:8080", clean("http://example.test:8080/"))
        assertEquals("http://example.test", clean("http://example.test/player_api.php?username=a&password=b"))
        assertEquals("http://example.test", clean("http://example.test/c/"))
    }

    @Test
    fun `a server under a folder keeps the folder`() {
        assertEquals("http://example.test/iptv", clean("http://example.test/iptv"))
        assertEquals("https://example.test:8443/a/b", clean("https://example.test:8443/a/b/"))
        assertEquals("http://example.test/iptv", clean("http://example.test/iptv/get.php?username=a&password=b&type=m3u_plus"))
        assertEquals("http://example.test/iptv", clean("http://example.test/iptv/live/a/b/12.ts"))
    }

    @Test
    fun `links are built under the folder`() {
        val p = PlaylistSource(id = "x", name = "x", url = "", xtreamServer = "http://example.test/iptv", xtreamUsername = "a", xtreamPassword = "b")
        assertEquals("http://example.test/iptv/player_api.php?username=a&password=b", p.xtreamApiUrl())
    }
}
