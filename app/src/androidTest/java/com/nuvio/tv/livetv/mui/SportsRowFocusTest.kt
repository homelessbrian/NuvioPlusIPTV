/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.sports.ROW_PREVIEW_DELAY_MS
import com.nuvio.tv.livetv.sports.steadyRowKeys
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SportsRowFocusTest {
    @get:Rule val compose = createComposeRule()

    @Test fun modernRowEndsOnLastCard() = verifyEdge(classic = false)
    @Test fun classicRowEndsOnLastCard() = verifyEdge(classic = true)

    private fun verifyEdge(classic: Boolean) {
        val count = mutableStateOf(2)
        val requesters = List(3) { FocusRequester() }
        compose.setContent {
            val state = rememberLazyListState()
            Column {
                // A tempting diagonal target for Compose's default search.
                Box(Modifier.offset(x = 340.dp).size(100.dp, 40.dp).testTag("header").focusable())
                LazyRow(state = state) {
                    items(count.value) { i ->
                        val keys = if (classic) Modifier.steadyRowKeys(state, i, count.value) { requesters[it] }
                            else Modifier.stopAtSportsRowEnd(i == count.value - 1)
                        Box(keys.size(120.dp, 70.dp).testTag("$i").focusRequester(requesters[i]).focusable())
                    }
                }
                Box(Modifier.size(240.dp, 40.dp).testTag("below").focusable())
            }
        }
        fun move(from: String, key: Key, to: String) {
            compose.onNodeWithTag(from).performKeyInput { pressKey(key) }
            compose.onNodeWithTag(to).assertIsFocused()
        }
        compose.onNodeWithTag("0").performSemanticsAction(SemanticsActions.RequestFocus)
        move("0", Key.DirectionRight, "1")
        repeat(3) { move("1", Key.DirectionRight, "1") }
        move("1", Key.DirectionDown, "below")
        compose.onNodeWithTag("1").performSemanticsAction(SemanticsActions.RequestFocus)
        compose.runOnIdle { count.value = 3 }
        move("1", Key.DirectionRight, "2")
        move("2", Key.DirectionRight, "2")
        move("2", Key.DirectionLeft, "1")
        move("1", Key.DirectionUp, "header")
    }

    @Test fun fastBrowsingPublishesOnlyTheLastSelection() {
        val focused = mutableStateOf<String?>("first")
        val rendered = mutableListOf<String?>()
        compose.setContent {
            SportsHighlight(focused) { id ->
                SideEffect { if (rendered.lastOrNull() != id) rendered.add(id) }
            }
        }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        for (i in 1..10) {
            compose.runOnUiThread { focused.value = "game$i" }
            compose.mainClock.advanceTimeBy(100)
        }
        compose.runOnUiThread { assertEquals(listOf("first"), rendered) }
        compose.mainClock.advanceTimeBy(ROW_PREVIEW_DELAY_MS + 64)
        compose.runOnUiThread { assertEquals(listOf("first", "game10"), rendered) }
        compose.mainClock.autoAdvance = true
    }
}
