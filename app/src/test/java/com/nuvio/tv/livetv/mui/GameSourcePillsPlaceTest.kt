package com.nuvio.tv.livetv.mui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** All / IPTV / Add-ons on the game page: between the channel count and Sort, where there is room. */
class GameSourcePillsPlaceTest {
    @Test
    fun `they sit in the middle of the row, whatever the count's width`() {
        assertEquals(340, sourcePillsX(row = 1033, title = 238, pills = 352, sort = 254, gap = 18))
        assertEquals(340, sourcePillsX(row = 1033, title = 250, pills = 352, sort = 254, gap = 18))
    }

    @Test
    fun `a long count or a long Sort moves them over without touching either`() {
        assertEquals(378, sourcePillsX(row = 1033, title = 360, pills = 352, sort = 254, gap = 18))
        assertEquals(263, sourcePillsX(row = 1033, title = 200, pills = 352, sort = 400, gap = 18))
    }

    @Test
    fun `they fit exactly, and go to a line of their own one pixel later`() {
        assertEquals(409, sourcePillsX(row = 1033, title = 391, pills = 352, sort = 254, gap = 18))
        assertNull(sourcePillsX(row = 1033, title = 392, pills = 352, sort = 254, gap = 18))
    }
}
