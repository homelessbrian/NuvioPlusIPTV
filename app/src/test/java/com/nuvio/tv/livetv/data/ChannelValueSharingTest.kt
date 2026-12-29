package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class ChannelValueSharingTest {
    // Built at run time, so two equal values are two objects (as they are when read from a file).
    private fun fresh(text: String) = String(text.toCharArray())

    @Test fun equalValuesBecomeOneCopy() {
        val shared = ChannelValueSharing()
        val first = fresh("Sports")
        assertSame(first, shared.text(first))
        assertSame(first, shared.text(fresh("Sports")))
        assertEquals("News", shared.text(fresh("News")))

        val headers = mapOf(fresh("User-Agent") to fresh("agent"))
        assertSame(headers, shared.headers(headers))
        assertSame(headers, shared.headers(HashMap(headers)))
        assertSame(emptyMap<String, String>(), shared.headers(HashMap()))

        val catchup = CatchupInfo(fresh("shift"), null, 3, 0.5)
        assertSame(catchup, shared.catchup(catchup))
        assertSame(catchup, shared.catchup(catchup.copy()))
        assertEquals(catchup.copy(days = 4), shared.catchup(catchup.copy(days = 4)))
        assertNotSame(catchup, shared.catchup(catchup.copy(days = 4)))
        assertNull(shared.catchup(null))
    }

    @Test fun guideNameIsTheChannelNameOnlyWhenTheyMatch() {
        val shared = ChannelValueSharing()
        val name = fresh("ESPN HD")
        assertSame(name, shared.tvgName(name, fresh("ESPN HD")))
        assertEquals("ESPN", shared.tvgName(name, "ESPN"))
        assertNull(shared.tvgName(name, null))
    }

    @Test fun groupIdsAreBuiltOnceForEachPlaylistAndGroup() {
        val shared = ChannelValueSharing()
        val first = shared.groupId("a", "Sports")
        assertEquals("a::Sports", first)
        assertSame(first, shared.groupId(fresh("a"), fresh("Sports")))
        assertEquals("b::Sports", shared.groupId("b", "Sports"))
        assertEquals("a::News", shared.groupId("a", "News"))
    }

    @Test fun valuesThatNeverRepeatAreNotCollected() {
        val shared = ChannelValueSharing(limit = 2)
        repeat(50) { n ->
            assertEquals("text $n", shared.text("text $n"))
            assertEquals("a::group $n", shared.groupId("a", "group $n"))
            val catchup = CatchupInfo("default", "https://example.invalid/$n", 1)
            assertSame(catchup, shared.catchup(catchup))
        }
        // The first ones seen are still shared.
        val early = fresh("text 0")
        assertNotSame(early, shared.text(early))
        val late = fresh("text 40")
        assertSame(late, shared.text(late))
    }

    @Test fun savedChannelsReadTheSameWithSharingAndShareTheirRepeats() {
        val channels = List(40) { n ->
            LiveChannel(
                key = "playlist|id-$n|Channel $n", sourceId = "playlist", sourceName = "Provider",
                name = "Channel $n", tvgId = "id-$n", tvgName = if (n % 2 == 0) "Channel $n" else "Guide $n",
                logo = null, groupId = "group", group = "Group", number = n + 1,
                url = "https://example.invalid/$n",
                headers = if (n % 4 == 3) emptyMap() else mapOf("User-Agent" to "test-agent"),
                catchup = if (n % 5 == 4) null else CatchupInfo("shift", null, 2, 0.5),
                guideLanguage = "en",
            )
        }
        val strings = listOf("playlist", "Provider", "group", "Group", "User-Agent", "shift")
            .withIndex().associate { it.value to it.index }
        val bytes = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { out -> channels.forEach { writeSavedChannel(out, it, strings) } }
        }.toByteArray()
        val table = strings.keys.toTypedArray()
        fun read(sharing: ChannelValueSharing?) = DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            List(channels.size) { readSavedChannel(input, table, CHANNELS_CACHE_VERSION, sharing) }
        }

        val plain = read(null)
        val shared = read(ChannelValueSharing())
        assertEquals(channels, plain)
        assertEquals(channels, shared)

        assertNotSame(plain[0].headers, plain[1].headers)
        assertSame(shared[0].headers, shared[1].headers)
        assertSame(shared[0].catchup, shared[1].catchup)
        assertSame(shared[0].guideLanguage, shared[1].guideLanguage)
        assertSame(shared[0].name, shared[0].tvgName)
        assertEquals("Guide 1", shared[1].tvgName)
        assertEquals(emptyMap<String, String>(), shared[3].headers)
        assertNull(shared[4].catchup)
    }
}
