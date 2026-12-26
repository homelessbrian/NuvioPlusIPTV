package com.nuvio.tv.livetv.mui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayTimeColumnTest {
    @Test
    fun shortTimesKeepTheUsualColumn() {
        assertEquals(62.dp, playTimeColumnWidth(0.dp))
        assertEquals(62.dp, playTimeColumnWidth(28.dp))
    }

    @Test
    fun aLongTimeGetsItsWholeWidthAndAGap() {
        assertEquals(94.dp, playTimeColumnWidth(80.dp))
    }

    @Test
    fun aVeryLongTimeLeavesRoomForTheText() {
        assertEquals(150.dp, playTimeColumnWidth(400.dp))
    }
}
