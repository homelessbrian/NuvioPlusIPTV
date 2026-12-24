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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.sports.GameSourceFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GameChannelHeaderTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun downFromChannelsAndUpFromFirstFeedBothOpenTheMenu() {
        val tab = FocusRequester()
        val channel = FocusRequester()
        val menu = FocusRequester()
        val open = mutableStateOf(false)
        compose.setContent {
            Box {
                Column(Modifier.width(650.dp).gamePageFocus(open.value)) {
                    Box(Modifier.size(100.dp, 42.dp).testTag("tab").focusRequester(tab).focusable())
                    GameChannelHeader("Channels") { open.value = true }
                    Box(Modifier.fillMaxWidth().height(66.dp).testTag("channel").focusRequester(channel).focusable())
                }
                if (open.value) {
                    Box(Modifier.size(140.dp, 48.dp).testTag("menu").focusRequester(menu).focusable())
                    LaunchedEffect(Unit) { menu.requestFocus() }
                }
            }
        }
        fun openFrom(source: FocusRequester, tag: String, direction: Key) {
            compose.runOnIdle { source.requestFocus() }
            compose.onNodeWithTag(tag).assertIsFocused().performKeyInput {
                pressKey(direction)
                pressKey(Key.DirectionCenter)
            }
            compose.onNodeWithTag("menu").assertIsFocused()
        }
        openFrom(tab, "tab", Key.DirectionDown)
        compose.runOnIdle { open.value = false }
        openFrom(channel, "channel", Key.DirectionUp)
    }

    @Test
    fun theSourcePillsAreBetweenTheTabsAndTheChannelsWithSortToTheirRight() = checkSourcePills(width = 700)

    @Test
    fun theSourcePillsStayReachableOnALineOfTheirOwn() = checkSourcePills(width = 360)

    private fun checkSourcePills(width: Int) {
        val channel = FocusRequester()
        val tab = FocusRequester()
        val picked = mutableStateOf(GameSourceFilter.IPTV)
        val picks = mutableStateOf(0)
        val sorted = mutableStateOf(false)
        compose.setContent {
            Column(Modifier.width(width.dp).gamePageFocus(false)) {
                Box(Modifier.size(100.dp, 42.dp).testTag("tab").focusRequester(tab).focusable())
                GameChannelHeader("8 channels", picked.value, { picked.value = it; picks.value++ }) { sorted.value = true }
                Box(Modifier.fillMaxWidth().height(66.dp).testTag("channel").focusRequester(channel).focusable())
            }
        }
        fun press(vararg keys: Key) = compose.onRoot().performKeyInput { keys.forEach { pressKey(it) } }
        // Up from a channel and Down from the tabs both stop at the chosen button.
        compose.runOnIdle { channel.requestFocus() }
        press(Key.DirectionUp, Key.DirectionCenter)
        compose.runOnIdle { assertEquals(1, picks.value); assertEquals(GameSourceFilter.IPTV, picked.value); tab.requestFocus() }
        press(Key.DirectionDown, Key.DirectionCenter)
        compose.runOnIdle { assertEquals(2, picks.value); assertEquals(GameSourceFilter.IPTV, picked.value) }
        // Left and Right go through them.
        press(Key.DirectionLeft, Key.DirectionCenter)
        compose.runOnIdle { assertEquals(GameSourceFilter.ALL, picked.value) }
        press(Key.DirectionRight, Key.DirectionRight, Key.DirectionCenter)
        compose.runOnIdle { assertEquals(GameSourceFilter.ADDONS, picked.value); assertFalse(sorted.value) }
        // Sort is one step to the right, or up when the buttons are on their own line.
        press(if (width >= 700) Key.DirectionRight else Key.DirectionUp, Key.DirectionCenter)
        compose.runOnIdle { assertTrue(sorted.value) }
        press(Key.DirectionDown)
        if (width < 700) press(Key.DirectionDown)
        compose.onNodeWithTag("channel").assertIsFocused()
    }
}
