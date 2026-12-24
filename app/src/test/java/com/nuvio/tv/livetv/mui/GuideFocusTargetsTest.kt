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
