package com.nuvio.tv.livetv.mui

import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.model.LiveTvSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideNameColumnTest {
    @Test
    fun `standard and compact sizes keep their column`() {
        for (factor in listOf(0.9f, 1f)) {
            assertEquals(260f, guideNameColumnWidth(1000.dp, false, factor).value, 0.01f)
            assertEquals(340f, guideNameColumnWidth(1000.dp, true, factor).value, 0.01f)
        }
    }

    @Test
    fun `a bigger interface size gives the names a bigger share`() {
        assertEquals(292.5f, guideNameColumnWidth(900.dp, false, 1.25f).value, 0.01f)
        assertEquals(304.2f, guideNameColumnWidth(900.dp, false, 1.3f).value, 0.01f)
    }

    @Test
    fun `the column stops growing before it takes over the guide`() {
        assertEquals(330f, guideNameColumnWidth(1400.dp, false, 1.3f).value, 0.01f)
        assertEquals(360f, guideNameColumnWidth(900.dp, true, 1.3f).value, 0.01f)
    }

    @Test
    fun `names wrap at a bigger size even with the two line setting off`() {
        val off = LiveTvSettings(twoLineChannelNames = false)
        assertFalse(guideNamesOnTwoLines(off, 1f))
        assertTrue(guideNamesOnTwoLines(off, 1.14f))
        assertTrue(guideNamesOnTwoLines(LiveTvSettings(twoLineChannelNames = true), 1f))
    }
}
