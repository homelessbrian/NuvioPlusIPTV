package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Where the highlight goes when a guide update changes the row it is on. */
class GuideSelectionAfterUpdateTest {
    private val old = EpgProgram(100, 160, "Old")
    private fun after(row: List<EpgProgram>, at: Long, selected: EpgProgram = old) =
        guideSelectionAfterUpdate(row, selected, at, start = 0, end = 1_000)

    @Test fun `it moves to the show covering the time you were on`() {
        val first = EpgProgram(65, 125, "New first")
        val second = EpgProgram(125, 185, "New second")
        assertSame(first, after(listOf(first, second), at = 110))
        assertSame(second, after(listOf(first, second), at = 140))
        // The time you were on has moved past the old show: the nearest time inside it counts.
        assertSame(second, after(listOf(first, second), at = 500))
        assertSame(first, after(listOf(first, second), at = 0))
    }

    @Test fun `a gap at that time takes the nearest show`() {
        val before = EpgProgram(40, 100, "Before")
        val later = EpgProgram(145, 205, "Later")
        assertSame(before, after(listOf(before, later), at = 105))
        assertSame(later, after(listOf(before, later), at = 140))
    }

    @Test fun `a row with nothing left in these hours has no show to go to`() {
        assertNull(after(emptyList(), at = 110))
        assertNull(after(listOf(EpgProgram(2_000, 2_060, "Another day")), at = 110))
    }

    @Test fun `a show replaced by one starting at the same time brings the new record`() {
        val renamed = EpgProgram(100, 190, "Renamed")
        assertSame(renamed, after(listOf(renamed), at = 110))
    }

    @Test fun `nothing changes while the show is still listed or is outside these hours`() {
        assertSame(old, after(listOf(EpgProgram(40, 100, "Before"), old), at = 110))
        val elsewhere = EpgProgram(2_000, 2_060, "Another day")
        assertEquals(elsewhere, after(listOf(old), at = 110, selected = elsewhere))
    }
}
