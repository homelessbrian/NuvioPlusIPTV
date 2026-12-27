package com.nuvio.tv.livetv.mui

import org.junit.Assert.assertEquals
import org.junit.Test

class SplitNameTest {
    @Test
    fun theSecondLineKeepsEverythingAfterTheWrap() {
        assertEquals("MONO MAX" to "PREMIER LEAGUE 1", splitName("MONO MAX PREMIER LEAGUE 1", 9))
    }

    @Test
    fun aWordBrokenMidwayLosesNothing() {
        assertEquals("ABCDE" to "FGH", splitName("ABCDEFGH", 5))
    }

    @Test
    fun anEndPastTheNameIsHeldToIt() {
        assertEquals("News" to "", splitName("News", 40))
    }
}
