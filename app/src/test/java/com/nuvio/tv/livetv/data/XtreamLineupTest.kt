package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.PlaylistSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamLineupTest {
    private val source = PlaylistSource(
        id = "account", name = "Provider", url = "",
        xtreamServer = "https://primary.example/panel", xtreamUsername = "test user", xtreamPassword = "pass"
    )

    private fun channel(id: Int, name: String, guideId: String?) = LiveChannel(
        key = "account|$guideId|$name", sourceId = source.id, sourceName = source.name,
        name = name, tvgId = guideId, tvgName = name, logo = null, groupId = "Provider group",
        group = "Provider group", number = id, url = "https://primary.example/panel/live/test+user/pass/$id.ts",
        headers = mapOf("User-Agent" to "Provider agent"), catchup = CatchupInfo("xc", null, 2, 0.0)
    )

    @Test
    fun usesCuratedMetadataAndOrderWhilePreservingXtreamTransportAndIdentity() {
        val local = channel(11, "Provider Local", "local-us")
        val sports = channel(12, "Provider Sports", "sports-us")
        val extra = channel(13, "Provider Extra", "extra-us")
        val result = XtreamLineup.apply(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="curated-sports" tvg-logo="https://images.example/sports.png" group-title="Sports" tvg-chno="40",Sports HD
            #EXTVLCOPT:http-user-agent=Curated agent
            https://backup.example/panel/live/test%20user/pass/12.m3u8
            #EXTINF:-1 tvg-id="local-us" group-title="Locals",Local HD
            https://curator.example/opaque
            """.trimIndent().reader().buffered(), listOf(local, sports, extra), source, true, 1
        )

        val (first, second) = result.channels
        assertEquals(listOf("Sports HD", "Local HD"), result.channels.map { it.name })
        assertEquals(listOf("account::Sports", "account::Locals"), result.channels.map { it.groupId })
        assertEquals(listOf(40, 41), result.channels.map { it.number })
        assertFalse(first.autoNumber)
        assertTrue(second.autoNumber)
        assertEquals("https://images.example/sports.png", first.logo)
        assertEquals("curated-sports", first.tvgId)
        assertEquals(listOf(sports.key, local.key), result.channels.map { it.key })
        assertEquals(listOf(sports.url, local.url), result.channels.map { it.url })
        assertEquals(sports.catchup, first.catchup)
        assertEquals(sports.headers, first.headers)
        assertEquals(42, result.nextNumber)
        assertEquals(0, result.unmatched)
    }

    @Test
    fun ignoresUnrelatedNumericIdsAndSkipsAmbiguousOrVodEntries() {
        val one = channel(11, "Sports", "shared")
        val two = channel(12, "Sports", "shared")
        val local = channel(13, "Local  News", null)
        val result = XtreamLineup.apply(
            """
            #EXTM3U
            #EXTINF:-1 tvg-id="shared",Sports
            https://unrelated.example/a/b/12.ts
            #EXTINF:-1,Unrelated proxy
            https://primary.example/panel/proxy/ts/stream/11.ts
            #EXTINF:-1 tvg-name="LOCAL NEWS",Curated local name
            https://curator.example/opaque
            #EXTINF:-1,Local News
            https://primary.example/panel/movie/test+user/pass/13.mp4
            """.trimIndent().reader().buffered(), listOf(one, two, local), source, false, 1
        )

        assertEquals(listOf(local.url), result.channels.map { it.url })
        assertEquals(2, result.unmatched)
    }

    @Test
    fun keepsRepeatedStreamsInTheirCuratedGroupsWithoutReusingAKey() {
        val channel = channel(11, "Sports", "sports")
        val result = XtreamLineup.apply(
            """
            #EXTM3U
            #EXTINF:-1 group-title="Local",Local Sports
            https://primary.example/panel/test+user/pass/11
            #EXTINF:-1 group-title="Sports",Live Sports
            https://primary.example/panel/live/test+user/pass/11.ts
            """.trimIndent().reader().buffered(), listOf(channel), source, false, 1
        )

        assertEquals(listOf("Local", "Sports"), result.channels.map { it.groupId })
        assertEquals(listOf(channel.url, channel.url), result.channels.map { it.url })
        assertEquals(channel.key, result.channels.first().key)
        assertNotEquals(channel.key, result.channels.last().key)
    }
}
