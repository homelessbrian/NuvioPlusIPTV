package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class GuideAheadTest {
    private fun channel(id: String) = "<channel id=\"$id\"><display-name>Name $id</display-name><icon src=\"logo-$id\"/></channel>"
    private fun show(id: String, hour: Int, title: String = "Show $hour") =
        "<programme channel=\"$id\" start=\"20261212${hour}0000 +0000\" stop=\"20261212${hour + 1}0000 +0000\">" +
            "<title lang=\"fr\">$title fr</title><title lang=\"en\">$title (1990)</title><desc>About $title</desc>" +
            "<category>News</category><episode-num system=\"onscreen\">S1 E2</episode-num>" +
            "<credits><actor>Someone</actor></credits></programme>"

    /** Everything a parse reports, in order. */
    private open class Seen {
        val calls = ArrayList<String>()
        val wanted = setOf("a", "c", "late")
        open fun keepUnlisted(id: String) = id in wanted
        open fun programs(id: String, shows: List<EpgProgram>) { calls += "shows $id $shows" }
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

    private fun start(document: String, maxWaiting: Int = GuideAhead.MAX_WAITING_SHOWS, after: GuideAhead? = null, mayContinue: () -> Boolean = { true }) =
        GuideAhead.start({ document.byteInputStream() }, 0L, Long.MAX_VALUE, { true }, { true }, mayContinue, maxWaiting, after)

    private fun replay(ahead: GuideAhead, seen: Seen) = ahead.replay(seen::keepUnlisted, seen::programs, seen::later, seen::select)

    /** Waits until [ahead]'s reading thread has nothing left to do for now. */
    private fun settle(ahead: GuideAhead) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!ahead.idle() && System.currentTimeMillis() < deadline) Thread.sleep(5)
        assertTrue("the reader never came to rest", ahead.idle())
    }

    private fun same(document: String, maxWaiting: Int = GuideAhead.MAX_WAITING_SHOWS) {
        val direct = Seen()
        val expected = parsed(document, direct)
        val ahead = start(document, maxWaiting)
        assertTrue(ahead.attach())
        val replayed = Seen()
        val result = replay(ahead, replayed)
        assertEquals(direct.calls, replayed.calls)
        assertEquals(expected, result)
        ahead.discard()
    }

    private val channelsFirst = "<tv>" + listOf("a", "b", "c").joinToString("") { channel(it) } +
        // b isn't wanted and splits a's run.
        show("a", 10) + show("b", 10) + show("a", 11) + show("c", 10) + show("a", 14) + "</tv>"

    @Test fun `channels listed first replay as a direct parse`() = same(channelsFirst)

    @Test fun `a guide longer than what may wait replays as a direct parse`() = same(channelsFirst, maxWaiting = 1)

    @Test fun `channels listed before their own shows replay as a direct parse`() =
        same("<tv>" + channel("a") + show("a", 10) + channel("b") + show("b", 10) + channel("late") + show("late", 11) + "</tv>")

    @Test fun `a guide without a channel list replays as a direct parse`() =
        same("<tv>" + show("a", 10) + show("b", 10) + show("c", 11) + "</tv>")

    @Test fun `a broken guide keeps what was read and says so`() =
        same("<tv>" + channel("a") + show("a", 10) + "<programme start=")

    private val manyChannels = "<tv>" + (10..49).joinToString("") { c -> show("a$c", 10) + show("a$c", 11) } + "</tv>"

    @Test fun `reading stops at the limit until the shows are taken`() {
        val ahead = start(manyChannels, maxWaiting = 6)
        settle(ahead)
        assertEquals(6, ahead.waitingShows())
        assertTrue(ahead.attach())
        val seen = Seen2()
        replay(ahead, seen)
        assertEquals(80, seen.shows)
        ahead.discard()
    }

    /** Keeps every channel, and counts. */
    private class Seen2 : Seen() {
        var shows = 0
        override fun keepUnlisted(id: String) = true
        override fun programs(id: String, shows: List<EpgProgram>) { this.shows += shows.size }
    }

    @Test fun `stopping before it is used leaves nothing to replay`() {
        var asked = 0
        val ahead = start("<tv>" + channel("a") + channel("c") + show("a", 10) + show("c", 10) + show("a", 11) + "</tv>") { ++asked < 3 }
        settle(ahead)
        assertFalse(ahead.attach())
        assertEquals("stopped", ahead.failure)
        assertEquals(0, ahead.waitingShows())
    }

    @Test fun `once in use it reads to the end whatever else starts`() {
        var allowed = true
        val ahead = start(manyChannels, maxWaiting = 6) { allowed }
        settle(ahead)
        assertTrue(ahead.attach())
        allowed = false
        val seen = Seen2()
        replay(ahead, seen)
        assertEquals(80, seen.shows)
    }

    @Test fun `a file that cannot be opened is read the usual way instead`() {
        val ahead = GuideAhead.start({ throw java.io.IOException("gone") }, 0L, Long.MAX_VALUE, { true }, { true }, { true })
        settle(ahead)
        assertFalse(ahead.attach())
        assertEquals("IOException", ahead.failure)
    }

    @Test fun `a failure after it is in use reaches whoever replays it`() {
        var reads = 0
        val document = manyChannels.toByteArray()
        val failing = object : java.io.InputStream() {
            var at = 0
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (++reads > 1) throw OutOfMemoryError("fixture")
                val n = minOf(len, 600, document.size - at)
                System.arraycopy(document, at, b, off, n); at += n
                return n
            }
        }
        val ahead = GuideAhead.start({ failing }, 0L, Long.MAX_VALUE, { true }, { true }, { true }, 2, null)
        assertTrue(ahead.attach())
        val thrown = runCatching { replay(ahead, Seen2()) }.exceptionOrNull()
        assertTrue("$thrown", thrown is OutOfMemoryError)
    }

    @Test fun `discarding one that waits at its limit stops it`() {
        val ahead = start(manyChannels, maxWaiting = 6)
        settle(ahead)
        ahead.discard()
        assertFalse(ahead.attach())
        assertEquals(0, ahead.waitingShows())
    }

    @Test fun `the one after starts reading only when the one before has read its file`() {
        val first = start(manyChannels, maxWaiting = 6)
        val second = start(manyChannels, maxWaiting = 6, after = first)
        settle(first)
        Thread.sleep(50)
        assertEquals(0, second.waitingShows())
        assertTrue(first.attach())
        replay(first, Seen2())
        val deadline = System.currentTimeMillis() + 5_000
        while (second.waitingShows() < 6 && System.currentTimeMillis() < deadline) Thread.sleep(5)
        settle(second)
        assertEquals(6, second.waitingShows())
        first.discard(); second.discard()
    }
}
