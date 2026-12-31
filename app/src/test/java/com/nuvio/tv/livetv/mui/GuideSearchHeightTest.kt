package com.nuvio.tv.livetv.mui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class GuideSearchHeightTest {
    @Test
    fun theBoxLeavesAGapUnderThePoster() {
        assertEquals(34.dp, guideSearchHeight(46.dp, underPreview = false))
        assertEquals(30.dp, guideSearchHeight(42.dp, underPreview = false))
    }

    @Test
    fun underThePictureItStartsBelowIt() {
        assertEquals(26.dp, guideSearchHeight(46.dp, underPreview = true))
        assertEquals(22.dp, guideSearchHeight(42.dp, underPreview = true))
    }
}
