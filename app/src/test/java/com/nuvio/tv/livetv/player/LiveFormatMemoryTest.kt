package com.nuvio.tv.livetv.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A link with no ending plays as HLS only after the guesses; that answer is kept for next time. */
class LiveFormatMemoryTest {
    private val hls = MimeTypes.APPLICATION_M3U8

    private fun tune(key: String, url: String, playlist: String? = "list") =
        LiveStreamFormats.HlsFallback(key, url, playlist = playlist)

    /** The guesses ran and HLS played: what the player does on a first start. */
    private fun playedAsHls(key: String, url: String, playlist: String? = "list") =
        tune(key, url, playlist).started(url, hls)

    private fun link(folder: String, id: Int = 1) = "http://fixture.invalid/$folder/password/$id"

    @Test fun `the format that played is used on the next start`() {
        val url = link("again")
        assertNull(tune("again", url).rememberedMime())
        playedAsHls("again", url)
        assertEquals(hls, tune("again", url).rememberedMime())
        // The link itself is unchanged: only the way it is read.
        assertEquals(url, tune("again", url).source.url)
        assertNull(tune("again", url).source.mimeType)
    }

    @Test fun `a second try with an explicit link uses it too`() {
        val url = link("retry")
        playedAsHls("retry", url)
        assertEquals(hls, LiveStreamFormats.HlsFallback("retry", url, useRemembered = false).rememberedMime())
    }

    @Test fun `other links of the same folder and playlist start the same way`() {
        playedAsHls("folder-1", link("folder", 1))
        assertEquals(hls, tune("folder-2", link("folder", 2)).rememberedMime())
        assertNull(tune("folder-3", link("elsewhere", 3)).rememberedMime())
        assertNull(tune("folder-4", link("folder", 4), playlist = "other").rememberedMime())
        assertNull(tune("folder-5", link("folder", 5), playlist = null).rememberedMime())
    }

    @Test fun `a link that names its format is left alone`() {
        for (url in listOf(
            "http://fixture.invalid/named/1.ts",
            "http://fixture.invalid/named/1.mpd",
            "http://fixture.invalid/named/1.m3u8",
            "http://fixture.invalid/named/1.ts?token=abc",
            "http://fixture.invalid/named/1?output=ts",
            "http://fixture.invalid/hls/1",
        )) {
            playedAsHls("named-first", link("named"))
            playedAsHls(url, url)
            assertNull(url, tune(url, url).rememberedMime())
        }
    }

    @Test fun `only HLS is remembered`() {
        val url = link("dash")
        tune("dash", url).started(url, MimeTypes.APPLICATION_MPD)
        assertNull(tune("dash", url).rememberedMime())
    }

    @Test fun `a link that played as it is is not guessed from its neighbours`() {
        playedAsHls("mixed-1", link("mixed", 1))
        val url = link("mixed", 2)
        tune("mixed-2", url).started(url, null)
        assertNull(tune("mixed-2", url).rememberedMime())
    }

    @Test fun `a remembered format that fails is dropped and the normal attempts start over`() {
        val url = link("stale")
        playedAsHls("stale-1", url)
        val attempt = tune("stale-1", url)
        assertEquals(hls, attempt.rememberedMime())
        assertTrue(attempt.dropRemembered(url, hls))
        assertFalse(attempt.dropRemembered(url, hls))
        assertNull(tune("stale-1", url).rememberedMime())
        assertNull(tune("stale-2", link("stale", 2)).rememberedMime())
        // Nothing was used up: the first step is still the provider's TS link.
        assertEquals("$url.ts", attempt.afterFailure(malformed = true, url)?.url)
    }

    @Test fun `a format found by guessing is not dropped this way`() {
        val url = link("guessed")
        val attempt = tune("guessed", url)
        assertNull(attempt.rememberedMime())
        attempt.started(url, hls)
        assertFalse(attempt.dropRemembered(url, hls))
    }

    @Test fun `a confirmed fallback link wins over the remembered format`() {
        playedAsHls("fallback-1", link("fallback", 1))
        val url = link("fallback", 2)
        val first = tune("fallback-2", url)
        val ts = first.afterFailure(malformed = true, url)!!.url
        first.started(ts, null)
        val again = tune("fallback-2", url)
        assertEquals(ts, again.source.url)
        assertNull(again.rememberedMime())
    }
}
