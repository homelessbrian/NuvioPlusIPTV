package com.nuvio.tv.livetv.player

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A link whose address does not say it is HLS plays only after the guesses; that is kept. */
class LiveFormatMemoryTest {
    private fun sees(vararg reads: String): Boolean {
        val sniffer = PlaylistSniffer()
        return reads.map { val b = it.toByteArray(Charsets.ISO_8859_1); sniffer.sees(b, 0, b.size) }.any { it }
    }

    @Test fun `a playlist is told from a transport stream by its first bytes`() {
        assertTrue(sees("#EXTM3U\n#EXT-X-VERSION:3"))
        assertTrue(sees("#EX", "TM3U"))
        assertTrue(sees("\u00EF\u00BB\u00BF#EXTM3U"))
        assertFalse(sees("G\u0040\u0000#EXTM3U"))
        assertFalse(sees("<html>", "#EXTM3U"))
        assertFalse(sees("#EXTINF:"))
    }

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
            "http://fixture.invalid/named/1.mpd",
            "http://fixture.invalid/named/1.m3u8",
            "http://fixture.invalid/named/1?output=ts",
            "http://fixture.invalid/hls/1",
        )) {
            playedAsHls("named-first", link("named"))
            playedAsHls(url, url)
            assertNull(url, tune(url, url).rememberedMime())
        }
    }

    /** What a provider that answers ".ts" links with HLS does on a first start. */
    private fun guessedOnATsLink(key: String, url: String) {
        val first = tune(key, url)
        assertNull(first.rememberedMime())
        assertEquals(true, first.afterFailure(malformed = true, url)?.forceTs)
        assertEquals(url, first.afterFailure(malformed = true, url)?.url)
        assertNull(first.afterFailure(malformed = true, url))
        first.started(url, hls)
    }

    @Test fun `a ts link that only played as HLS starts that way next time`() {
        val url = link("answered") + ".ts"
        guessedOnATsLink("answered", url)
        assertEquals(hls, tune("answered", url).rememberedMime())
        assertEquals(url, tune("answered", url).source.url)
        assertFalse(tune("answered", url).source.forceTs)
    }

    @Test fun `a real ts link in the same folder starts as it always did`() {
        guessedOnATsLink("shared-1", link("shared", 1) + ".ts")
        val real = link("shared", 2) + ".ts"
        val tune = tune("shared-2", real)
        assertNull(tune.rememberedMime())
        assertEquals(real, tune.source.url)
        assertNull(tune.source.mimeType)
        tune.started(real, null)
        assertNull(tune("shared-2", real).rememberedMime())
        // Nor does a ts link pass HLS on to a link with no ending.
        assertNull(tune("shared-3", link("shared", 3)).rememberedMime())
    }

    @Test fun `a ts link that stops being HLS is dropped`() {
        val url = link("changed") + ".ts"
        guessedOnATsLink("changed", url)
        val attempt = tune("changed", url)
        assertEquals(hls, attempt.rememberedMime())
        assertTrue(attempt.dropRemembered(url, hls))
        assertNull(tune("changed", url).rememberedMime())
    }

    @Test fun `a ts link that later plays as TS is forgotten`() {
        val url = link("back") + ".ts"
        guessedOnATsLink("back", url)
        tune("back", url).started(url, null)
        assertNull(tune("back", url).rememberedMime())
    }

    @Test fun `a playlist answer is taken once and only for the ts link itself`() {
        val url = link("sniffed") + ".ts"
        val attempt = tune("sniffed", url)
        assertFalse(attempt.takePlaylistAnswer("$url.other"))
        assertTrue(attempt.takePlaylistAnswer(url))
        assertFalse(attempt.takePlaylistAnswer(url))
        assertFalse(attempt.mayBePlaylist(url))
        attempt.started(url, hls)
        assertEquals(hls, tune("sniffed", url).rememberedMime())
    }

    @Test fun `links that are not plain ts links are not looked at`() {
        for (url in listOf(link("plain"), link("plain") + ".m3u8", link("plain") + ".ts?output=ts")) {
            assertFalse(url, tune("plain", url).mayBePlaylist(url))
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
