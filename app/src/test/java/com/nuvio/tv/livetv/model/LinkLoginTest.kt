package com.nuvio.tv.livetv.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LinkLoginTest {
    @Test
    fun `a percent sign in a link's password does not crash`() {
        val link = "http://host.example/get.php?username=sam&password=50%off&type=m3u_plus"
        assertEquals("sam" to "50%off", PlaylistSource.credentialsFromLink(link))
        assertEquals("50%off", PlaylistSource(id = "p", name = "P", url = link).m3uLogin?.third)
    }

    @Test
    fun `escapes in a link's login are still read`() {
        val link = "http://host.example/get.php?username=sam%40mail&password=a%26b"
        assertEquals("sam@mail" to "a&b", PlaylistSource.credentialsFromLink(link))
    }
}
