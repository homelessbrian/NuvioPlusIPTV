package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.GuideRowCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideRowHeightTest {
    @Test fun autoAndAnUnmeasuredGuideKeepTheStandardHeight() {
        assertNull(guideRowHeightPx(657, GuideRowCounts.AUTO))
        assertNull(guideRowHeightPx(0, 6))
        assertNull(guideRowHeightPx(657, 40))
    }

    @Test fun thePickedRowsAlwaysFillTheSpaceWithoutCuttingTheLastOne() {
        for (area in listOf(657, 407, 386)) for (rows in 4..9) {
            val h = guideRowHeightPx(area, rows)!!
            assertEquals(area / rows, h)
            assertEquals(rows, area / h)
        }
    }

    @Test fun textShrinksOnlyWhenItDoesNotFit() {
        assertEquals(1f, guideTextScale(60f, 36f))
        assertEquals(1f, guideTextScale(36f, 36f))
        assertEquals(0.75f, guideTextScale(30f, 40f))
    }
}
