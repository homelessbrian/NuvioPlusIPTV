package com.nuvio.tv.livetv.mui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideSearchHeightTest {
    @Test
    fun theBoxKeepsItsHeightWhenThePictureIsElsewhere() {
        assertEquals(40.dp, guideSearchHeight(46.dp, underPreview = false))
        assertEquals(40.dp, guideSearchHeight(42.dp, underPreview = false))
    }

    @Test
    fun underThePictureItStartsBelowIt() {
        assertEquals(32.dp, guideSearchHeight(46.dp, underPreview = true))
        assertEquals(28.dp, guideSearchHeight(42.dp, underPreview = true))
    }
}
