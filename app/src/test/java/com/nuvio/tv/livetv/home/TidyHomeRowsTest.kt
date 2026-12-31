package com.nuvio.tv.livetv.home

import com.nuvio.tv.livetv.ondemand.TidyIds
import com.nuvio.tv.livetv.ondemand.TidyList
import com.nuvio.tv.livetv.ondemand.VodKind
import org.junit.Assert.*
import org.junit.Test

/** The phone app reads and writes the same texts: they must not change. */
class TidyHomeRowsTest {
    @Test fun `Sources keep their spelling and lead to the right list or folder`() {
        assertEquals("tidy:list:top:series", TidyHomeRows.list(TidyList.TOP_RATED, VodKind.SERIES))
        assertEquals("tidy:genre:scifi:movie", TidyHomeRows.genre("scifi", VodKind.MOVIE))
        assertEquals("tidy:dir:138", TidyHomeRows.director(138))
        assertEquals("series:tidy:top", TidyHomeRows.category("tidy:list:top:series")!!.uid)
        assertEquals("scifi", TidyIds.genreOf(TidyHomeRows.category("tidy:genre:scifi:movie")!!))
        assertEquals("scifi", TidyHomeRows.folderOf("tidy:genre:scifi:movie"))
        assertEquals("dir138", TidyHomeRows.folderOf("tidy:dir:138"))
        assertNull(TidyHomeRows.folderOf("tidy:list:top:series"))
    }

    @Test fun `Anything else is not Tidy View's`() {
        for (source in listOf("recent:movie", "group:movie:p:1", "continue", "tidy:genres", "tidy:genre:nope:movie", "tidy:genre:comedy", "tidy:new:thing"))
            assertNull(source, TidyHomeRows.category(source))
        assertTrue(TidyHomeRows.isTiles("tidy:genres"))
        assertFalse(TidyHomeRows.isTiles("tidy:genre:comedy:movie"))
    }
}
