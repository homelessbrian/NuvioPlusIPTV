package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.EpgProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "No information" stretches of a modern guide row take the highlight like shows. */
class GuideGapCellsTest {
    private val minute = 60_000L
    private fun show(from: Int, to: Int) = EpgProgram(from * minute, to * minute, "Show $from")
    private fun gaps(shows: List<EpgProgram>, start: Int = 0, windowStart: Int = 0, end: Int = 600) =
        guideGapCells(shows, start * minute, windowStart * minute, end * minute)
    private fun List<EpgProgram>.spans() = map { it.startMs / minute to it.stopMs / minute }

    @Test fun `a row whose listings start later has a cell before them`() {
        val row = listOf(show(120, 600))
        val cells = gaps(row)
        assertEquals(listOf(0L to 120L), cells.spans())
        assertTrue(cells.single().isGuideGap)
        // What Up, Down and Left then land on.
        assertEquals(cells.single(), adjacentGuideShow(row + cells, 120 * minute, false, 0, 600 * minute))
    }

    @Test fun `a gap between two shows and after the last one are cells`() {
        assertEquals(listOf(60L to 120L, 180L to 600L), gaps(listOf(show(0, 60), show(120, 180))).spans())
    }

    @Test fun `a short hole is passed over`() {
        assertTrue(gaps(listOf(show(0, 300), show(305, 600))).isEmpty())
    }

    @Test fun `a row with nothing listed is left to its one cell`() {
        assertTrue(gaps(emptyList()).isEmpty())
    }

    @Test fun `without catch-up the stretch holding now runs to the next show, as drawn`() {
        // The shows that are over are not in the row, so the guide draws one stretch from the left edge.
        val row = listOf(show(0, 60), show(90, 100), show(200, 600))
        assertEquals(listOf(0L to 200L), gaps(row, start = 130).spans())
    }

    @Test fun `the cell keeps its name when the page moves`() {
        val row = listOf(show(400, 600))
        assertEquals(
            gaps(row).single().providerProgramId,
            gaps(row, start = -480, windowStart = -480).single().providerProgramId,
        )
    }
}
