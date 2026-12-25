package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onPlaced

/*
 * Up and Down that never pass over a row.
 *
 * Left to itself, Compose compares how far the MIDDLE of each thing is to the side as well as how far up or down
 * it is. A button at one end of the screen can so lose to something a row further away that happens to be straight
 * above or below. Three ways to put that right, the simplest first:
 *   - [muiWideRow]: a row with only a button or two between full-width rows counts as full width.
 *   - [muiGridCell]: rows of equal cards where a row can be short (its last card takes Up / Down from the empty side).
 *   - [muiStep]: a page's rows in order, for buttons at the far end that a wide row alone doesn't help.
 */

/** A row whose few buttons don't fill it is found from anywhere in the full-width rows above and below it. */
internal fun Modifier.muiWideRow(): Modifier = fillMaxWidth().focusGroup()

/** The rows of a page that Up and Down take one at a time (see [muiStep]). */
internal class MuiSteps(val stopAtEnd: Boolean) {
    internal class Row(val requester: FocusRequester, val free: Boolean)

    private val rows = mutableMapOf<Int, Row>()

    fun put(at: Int, row: Row) { rows[at] = row }
    fun drop(at: Int, row: Row) { if (rows[at] === row) rows.remove(at) }

    /** The nearest row on screen above ([by] < 0) or below [at]. */
    fun next(at: Int, by: Int): Row? =
        (if (by < 0) rows.keys.filter { it < at }.maxOrNull() else rows.keys.filter { it > at }.minOrNull())?.let { rows[it] }
}

/** [stopAtEnd]: Down on the last row stays there (it could otherwise reach a list beside the rows). */
@Composable
internal fun rememberMuiSteps(stopAtEnd: Boolean = false): MuiSteps = remember { MuiSteps(stopAtEnd) }

/**
 * Row number [at] of [steps]: Up and Down out of it go to the row before and after it that is on screen.
 * [free]: a list or grid big enough to be found by itself; going to it lands on what is nearest, as usual.
 */
@Composable
internal fun Modifier.muiStep(steps: MuiSteps, at: Int, free: Boolean = false): Modifier {
    val row = remember(steps, at, free) { MuiSteps.Row(FocusRequester(), free) }
    DisposableEffect(steps, at, row) {
        steps.put(at, row)
        onDispose { steps.drop(at, row) }
    }
    return focusRequester(row.requester).focusProperties {
        onExit = {
            val by = when (requestedFocusDirection) { FocusDirection.Up -> -1; FocusDirection.Down -> 1; else -> 0 }
            if (by != 0) {
                val next = steps.next(at, by)
                if (next == null) { if (by > 0 && steps.stopAtEnd) cancelFocusChange() }
                else if (!next.free) next.requester.requestFocus()
            }
        }
    }.focusGroup()
}

/** Where each row of a grid ends: how many cards it has, and its last card. Only rows on screen are in it. */
internal class MuiGridRows {
    internal class End(val count: Int, val last: FocusRequester)

    private val ends = mutableMapOf<Int, End>()

    fun put(row: Int, end: End) { ends[row] = end }
    fun drop(row: Int, end: End) { if (ends[row] === end) ends.remove(row) }

    /** The last card of [row], when that row stops before column [col]. */
    fun shortOf(row: Int, col: Int): FocusRequester? = ends[row]?.takeIf { col >= it.count }?.last
}

@Composable
internal fun rememberMuiGridRows(): MuiGridRows = remember { MuiGridRows() }

/** Counts a list's rows of cards while it is put together. */
internal class MuiRowCount { private var n = 0; fun next(): Int = n++ }

/** Card [col] of the [count] in [row] (rows counted one after another down the whole page). */
@Composable
internal fun Modifier.muiGridCell(grid: MuiGridRows, row: Int, col: Int, count: Int): Modifier {
    val end = remember(grid, row, count) { MuiGridRows.End(count, FocusRequester()) }
    val last = col == count - 1
    DisposableEffect(grid, row, end, last) { onDispose { if (last) grid.drop(row, end) } }
    return this
        .then(if (last) Modifier.onPlaced { grid.put(row, end) }.focusRequester(end.last) else Modifier)
        .focusProperties {
            grid.shortOf(row - 1, col)?.let { up = it }
            grid.shortOf(row + 1, col)?.let { down = it }
        }
}
