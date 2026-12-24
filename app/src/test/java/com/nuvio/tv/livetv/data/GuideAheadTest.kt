package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class GuideAheadTest {
    @get:Rule val folder = TemporaryFolder()

    private fun channel(id: String) = "<channel id=\"$id\"><display-name>Name $id</display-name><icon src=\"logo-$id\"/></channel>"
    private fun show(id: String, hour: Int, title: String = "Show $hour") =
        "<programme channel=\"$id\" start=\"20261212${hour}0000 +0000\" stop=\"20261212${hour + 1}0000 +0000\">" +
            "<title lang=\"fr\">$title fr</title><title lang=\"en\">$title (1990)</title><desc>About $title</desc>" +
            "<category>News</category><episode-num system=\"onscreen\">S1 E2</episode-num>" +
            "<credits><actor>Someone</actor></credits></programme>"

    /** Everything a parse reports, in order. */
    private class Seen {
        val calls = ArrayList<String>()
        val wanted = setOf("a", "c", "late")
        fun keepUnlisted(id: String) = id in wanted
        fun programs(id: String, shows: List<EpgProgram>) { calls += "shows $id $shows" }
        fun later(c: XmltvChannel): Boolean { calls += "later $c"; return c.id in wanted }
        fun select(all: Map<String, XmltvChannel>): Set<String>? {
            calls += "select ${all.values.toList()}"
            return if (all.isEmpty()) null else wanted
        }
    }

    private fun parsed(document: String, seen: Seen): XmltvResult = XmltvParser.parse(
        document.byteInputStream(), 0L, Long.MAX_VALUE, keepUnlisted = seen::keepUnlisted,
        onPrograms = seen::programs, selectLater = seen::later, selectChannels = seen::select,
    )

    private fun start(spool: File, document: String, mayContinue: () -> Boolean = { true }) = GuideAhead.start(
        spool, { document.byteInputStream() }, 0L, Long.MAX_VALUE, { true }, { true }, mayContinue,
    )

    private fun same(document: String) {
        val direct = Seen()
        val expected = parsed(document, direct)
        val spool = File(folder.newFolder(), "spool")
        val ahead = start(spool, document)
        assertTrue(ahead.await())
        val replayed = Seen()
        val result = ahead.replay(replayed::keepUnlisted, replayed::programs, replayed::later, replayed::select)
        assertEquals(direct.calls, replayed.calls)
        assertEquals(expected, result)
        ahead.discard()
        assertFalse(spool.exists())
    }

    @Test fun `channels listed first replay as a direct parse`() =
        same("<tv>" + listOf("a", "b", "c").joinToString("") { channel(it) } +
            // b isn't wanted and splits a's run.
            show("a", 10) + show("b", 10) + show("a", 11) + show("c", 10) + show("a", 14) + "</tv>")

    @Test fun `channels listed before their own shows replay as a direct parse`() =
        same("<tv>" + channel("a") + show("a", 10) + channel("b") + show("b", 10) + channel("late") + show("late", 11) + "</tv>")

    @Test fun `a guide without a channel list replays as a direct parse`() =
        same("<tv>" + show("a", 10) + show("b", 10) + show("c", 11) + "</tv>")

    @Test fun `a broken guide keeps what was read and says so`() =
        same("<tv>" + channel("a") + show("a", 10) + "<programme start=")

    @Test fun `stopping part-way leaves nothing behind`() {
        val spool = File(folder.newFolder(), "spool")
        var channels = 0
        val ahead = start(spool, "<tv>" + channel("a") + channel("c") + show("a", 10) + show("c", 10) + show("a", 11) + "</tv>") {
            ++channels < 3
        }
        assertFalse(ahead.await())
        assertFalse(spool.exists())
        assertEquals("stopped", ahead.failure)
    }

    @Test fun `a file that cannot be opened leaves nothing behind`() {
        val spool = File(folder.newFolder(), "spool")
        val ahead = GuideAhead.start(spool, { throw java.io.IOException("gone") }, 0L, Long.MAX_VALUE, { true }, { true }, { true })
        assertFalse(ahead.await())
        assertFalse(spool.exists())
    }
}
