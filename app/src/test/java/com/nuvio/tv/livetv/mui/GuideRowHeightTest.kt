package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.GuideRowCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideRowHeightTest {
    @Test fun autoAndAnUnmeasuredGuideKeepTheStandardHeight() {
        assertNull(guideRowHeightPx(657, GuideRowCounts.AUTO, 75))
        assertNull(guideRowHeightPx(0, 6, 75))
        assertNull(guideRowHeightPx(657, 40, 75))
    }

    @Test fun theChosenRowsFillTheSpaceWithoutCuttingTheLastOne() {
        for (rows in 4..8) {
            val h = guideRowHeightPx(657, rows, 75)!!
            assertEquals(657 / rows, h)
            assertEquals(rows, 657 / h)
        }
    }

    @Test fun rowsNeverGetShorterThanReadable() {
        // Room for five readable rows: nine shows five.
        assertEquals(407 / 5, guideRowHeightPx(407, 9, 75))
        assertEquals(60, guideRowHeightPx(60, 9, 75))
    }

    @Test fun aSavedCountThatNoLongerFitsShowsTheOneInUse() {
        assertEquals(5, guideRowShown(5, 9))
        assertEquals(9, guideRowShown(9, 9))
        assertEquals(9, guideRowShown(0, 9))
        assertEquals(GuideRowCounts.AUTO, guideRowShown(5, GuideRowCounts.AUTO))
    }

    @Test fun onlyReadableCountsAreOffered() {
        assertEquals(listOf(0, 4, 5), guideRowChoices(5, GuideRowCounts.AUTO))
        assertEquals(listOf(0, 4, 5), guideRowChoices(5, 5))
        assertEquals(listOf(0, 3), guideRowChoices(3, 3))
        assertEquals(GuideRowCounts.choices, guideRowChoices(0, GuideRowCounts.AUTO))
    }

    @Test fun theRoomFollowsTheSettingsWithoutReopeningTheGuide() {
        // A 1080p page at 1.5 px per dp, 89 dp around the header: what each setting really leaves for the rows.
        fun area(factor: Float, header: Int) = (1080 - (89 + header) * 1.5f * factor).toInt()
        val full = guideHeaderDp(smallHeader = false, details = true, preview = true)
        val small = guideHeaderDp(smallHeader = true, details = true, preview = true)
        val none = guideHeaderDp(smallHeader = false, details = false, preview = false)
        val seen = GuideRowsMeasured(area(1f, full), 1080, 0, 1.5f, 1.15f, 1f, full)
        assertEquals(area(1f, full) / 90, seen.rows(1f, full))
        for (factor in listOf(0.9f, 1f, 1.14f, 1.3f)) for (header in listOf(full, small, none)) {
            val minRow = Math.round(52 * 1.5f * factor * 1.15f)
            assertEquals(area(factor, header) / minRow, seen.rows(factor, header))
        }
    }
}
