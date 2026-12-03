package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.PlaylistSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistConnectionUsageTest {
    private val xc = PlaylistSource(
        id = "xc", name = "Primary", url = "",
        xtreamServer = "http://IPTV.example.test:80",
        xtreamUsername = " Viewer ", xtreamPassword = " p+3 ",
    )

    @Test
    fun duplicateImportsShareAnAccountButDistinctLoginsDoNot() {
        val m3u = PlaylistSource(
            id = "m3u", name = "Secondary",
            url = "https://iptv.example.test/get.php?username=Viewer&password=p%2B3",
        )

        assertNotNull(xc.playlistAccountKey())
        assertEquals(xc.playlistAccountKey(), m3u.playlistAccountKey())
        assertNotEquals(xc.playlistAccountKey(), xc.copy(xtreamUsername = "viewer").playlistAccountKey())
        assertNotEquals(xc.playlistAccountKey(), xc.copy(xtreamServer = "http://iptv.example.test:8080").playlistAccountKey())
        assertEquals("PlaylistAccountKey", xc.playlistAccountKey().toString())
    }

    @Test
    fun discoveredLoginPreservesPanelPathAndDecodedCredentials() {
        val source = PlaylistSource(
            id = "short", name = "Short link", url = "https://iptv.example.test/list.txt",
            linkServer = "https://iptv.example.test/reseller/", linkUsername = " Viewer ", linkPassword = " p+3 ",
        )
        val requestUrl = checkNotNull(source.playlistAccountLogin()).statusUrl()

        assertEquals("/reseller/player_api.php", requestUrl.encodedPath)
        assertEquals(" Viewer ", requestUrl.queryParameter("username"))
        assertEquals(" p+3 ", requestUrl.queryParameter("password"))
        assertNotEquals(source.playlistAccountKey(), source.copy(linkServer = "https://iptv.example.test").playlistAccountKey())
    }

    @Test
    fun unknownAndMalformedLinksHaveNoAccount() {
        val source = PlaylistSource(id = "m3u", name = "List", url = "https://iptv.example.test/list.m3u")

        assertNull(source.playlistAccountKey())
        assertNull(source.copy(url = "https://iptv.example.test/get.php?username=%GG&password=test").playlistAccountKey())
    }

    @Test
    fun missingAndInvalidCountsAreUnknownWhereZeroActiveIsKnown() {
        val userInfo = JSONObject().put("auth", 1).put("max_connections", "2")

        assertNull(playlistConnectionUsage(userInfo, 42L))
        assertNull(playlistConnectionUsage(userInfo.put("active_cons", -1), 42L))
        assertNull(playlistConnectionUsage(userInfo.put("active_cons", "unknown"), 42L))
        assertEquals(PlaylistConnectionUsage(0, 2, 42L), playlistConnectionUsage(userInfo.put("active_cons", 0), 42L))
        assertEquals(PlaylistConnectionUsage(2, 2, 42L), playlistConnectionUsage(userInfo.put("active_cons", "2"), 42L))
        assertNull(playlistConnectionUsage(userInfo.put("auth", false), 42L))
        assertNull(playlistConnectionUsage(userInfo.put("auth", 1).put("max_connections", 0), 42L))
    }
}
