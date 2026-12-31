package com.nuvio.tv.livetv.ondemand

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Tidy View's saved page, and the catalog reads it is made from. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class TidyPagesTest {
    private fun row(stamp: String, vararg uids: String) =
        TidyPages.Row(stamp, uids.toList(), IntArray(uids.size) { it + 1 }, IntArray(uids.size) { 4 }, uids.map { if (it == "a") null else "/$it" })

    @Test fun `A saved page comes back the same after a restart`() {
        val pages = TidyPages()
        pages.put("me", "trend:movie", row("s1", "a", "b"))
        pages.put("me", "movie", TidyPages.Counts("s2", intArrayOf(3, 0, 5)))
        pages.put("me", TidyPages.Directors("s3", listOf(138 to 7, 525 to 2)))
        pages.putRank("movie", "s4")
        val back = TidyPages().apply { decode(pages.encode()) }
        assertTrue(back.row("me", "trend:movie")!!.sameAs(row("other", "a", "b")))
        assertEquals("s1", back.row("me", "trend:movie")!!.stamp)
        assertArrayEquals(intArrayOf(3, 0, 5), back.counts("me", "movie")!!.counts)
        assertEquals(listOf(138 to 7, 525 to 2), back.directors("me")!!.owned)
        assertEquals("s4", back.rank("movie"))
        assertNull(back.row("someone else", "trend:movie"))
    }

    @Test fun `Only the pages used last are kept`() {
        val pages = TidyPages()
        pages.put("first", "r", row("s", "a"))
        pages.put("second", "r", row("s", "a"))
        repeat(2) { pages.put("p$it", "r", row("s", "a")) }
        assertNotNull(pages.row("first", "r"))
        pages.put("last", "r", row("s", "a"))
        assertNotNull(pages.row("first", "r"))
        assertNull(pages.row("second", "r"))
    }

    @Test fun `Several lists together answer as each does alone, and hidden titles are not read back`() {
        val app = RuntimeEnvironment.getApplication()
        app.deleteDatabase("livetv_on_demand.db")
        val db = OnDemandDatabase(app)
        try {
            db.replace("p", VodKind.MOVIE, listOf("1" to "Movies", "2" to "Hidden"), (1..40).asSequence().map {
                VodItem("p", VodKind.MOVIE, "$it", "Film $it", null, if (it > 30) "2" else "1", "mkv", "$it", 2020, null, it.toLong())
            })
            val hidden = setOf("movie:p:2")
            val lists = listOf(listOf(3, 1, 99, 3), listOf(2, 40), emptyList())
                .map { list -> list.map { OnDemandDatabase.TitlePick("$it", "Film $it", 2020) } }
            val together = db.inOrderEach(VodKind.MOVIE, lists, hidden, "p", false, 100)
            assertEquals(lists.map { db.inOrder(VodKind.MOVIE, it, hidden, "p", false, 100) }, together)
            assertEquals(listOf(listOf("3", "1"), listOf("2"), emptyList()), together.map { found -> found.map { it.second.id } })
            assertEquals(listOf("5", "2"), db.byUids(listOf("movie:p:5", "movie:p:35", "movie:p:77", "movie:p:2"), hidden, false).map { it.id })
        } finally { db.close() }
    }
}
