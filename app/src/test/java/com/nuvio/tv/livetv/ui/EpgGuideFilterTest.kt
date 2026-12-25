package com.nuvio.tv.livetv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgGuideFilterTest {
    @Test fun aGuideTheChannelsPlaylistDoesNotUseIsNotFilteredOn() {
        assertEquals("one", epgGuideFilter("one", listOf("one", "two")))
        assertNull(epgGuideFilter("one", listOf("two")))
        assertNull(epgGuideFilter(null, listOf("one")))
    }
}
