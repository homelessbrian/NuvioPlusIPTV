/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class NuTubeRowFocusTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun verticalEntryIgnoresHorizontalOffsetAndRemembersSelection() {
        val above = FocusRequester()
        compose.setContent {
            Column(Modifier.width(360.dp)) {
                // Align with the third card so default spatial navigation would skip the first.
                Box(Modifier.padding(start = 200.dp)) {
                    Box(Modifier.size(84.dp).testTag("above").focusRequester(above).focusable())
                }
                NuTubeCardRow(rememberLazyListState(), 3) { index, modifier ->
                    Box(modifier.size(84.dp).testTag("card$index").focusable())
                }
            }
        }
        compose.runOnIdle { above.requestFocus() }
        fun move(from: String, key: Key, to: String) {
            compose.onNodeWithTag(from).assertIsFocused().performKeyInput { pressKey(key) }
            compose.onNodeWithTag(to).assertIsFocused()
        }
        move("above", Key.DirectionDown, "card0")
        move("card0", Key.DirectionRight, "card1")
        move("card1", Key.DirectionUp, "above")
        move("above", Key.DirectionDown, "card1")
    }
}
