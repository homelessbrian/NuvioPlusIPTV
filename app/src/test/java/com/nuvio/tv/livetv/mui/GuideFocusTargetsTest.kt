/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Test

class GuideFocusTargetsTest {
    @Test fun cellsOnScreenKeepTheirTargetHoweverManyShowsGoBy() {
        val targets = GuideFocusTargets()
        val onScreen: Map<String, FocusRequester> = (0 until 200).associate { "row|$it" to targets.of("row|$it") }
        repeat(20_000) { targets.of("passed|$it") }
        onScreen.forEach { (key, target) ->
            assertSame(key, target, targets[key])
            assertSame(key, target, targets.of(key))
        }
    }

    /** A menu keeps the target of the cell it was opened from, to hand the highlight back when it closes. */
    @Test fun aTargetMovesWithTheShowThatTakesItsCellsPlace() {
        val targets = GuideFocusTargets()
        val opener = targets.of("row|100")
        val other = targets.of("row|160")
        targets.move("row|100", "row|125")
        assertSame(opener, targets.of("row|125"))
        assertNull(targets["row|100"])
        // Onto a cell that was already there: it takes the opener's target too.
        targets.move("row|125", "row|160")
        assertSame(opener, targets.of("row|160"))
        assertNotSame(other, targets.of("row|160"))
        // Nothing to move leaves the cell's own target.
        targets.move("row|gone", "row|160")
        assertSame(opener, targets.of("row|160"))
    }

    @Test fun targetsOfCellsThatAreGoneAreDropped() {
        val targets = GuideFocusTargets(tidyFrom = 100)
        repeat(50) { batch ->
            repeat(1_000) { targets.of("$batch|$it") }
            System.gc()
            Thread.sleep(5)
        }
        assertTrue("kept ${targets.size}", targets.size < 50_000)
    }
}
