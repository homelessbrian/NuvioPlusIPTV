package com.nuvio.tv.livetv.data

import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A header value with a "%" that isn't URL encoding is kept as written, not thrown on. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class M3uParserBadEncodingTest {

    private fun parse(playlist: String) = M3uParser.parse(StringReader(playlist).buffered()).entries

    @Test
    fun badPercentInStreamLinkKeepsAllChannels() {
        val entries = parse(
            "#EXTM3U\n#EXTINF:-1,One\nhttp://host/1.ts|User-Agent=My App 100%\n#EXTINF:-1,Two\nhttp://host/2.ts\n"
        )
        assertEquals(listOf("http://host/1.ts", "http://host/2.ts"), entries.map { it.url })
        assertEquals("My App 100%", entries.first().headers["User-Agent"])
    }

    @Test
    fun badPercentInLicenceHeader() {
        val drm = parse(
            "#EXTM3U\n#EXTINF:-1,One\n#KODIPROP:inputstream.adaptive.license_type=com.widevine.alpha\n" +
                "#KODIPROP:inputstream.adaptive.license_key=https://licence.test/k|X-Token=50%|R{SSM}|\n" +
                "http://host/1.mpd\n"
        ).single().drm
        assertEquals("50%", drm?.licenseHeaders?.get("X-Token"))
    }
}
