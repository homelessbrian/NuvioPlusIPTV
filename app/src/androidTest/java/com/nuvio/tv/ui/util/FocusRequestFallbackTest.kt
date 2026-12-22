/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.ui.util

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class FocusRequestFallbackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dpadUsesFallbackWhenPrimaryDeclinesFocus() {
        checkDpadPath(primaryCanFocus = false, expected = "fallback")
    }

    @Test fun dpadKeepsThePrimaryWhenItAcceptsFocus() {
        checkDpadPath(primaryCanFocus = true, expected = "primary")
    }

    private fun checkDpadPath(primaryCanFocus: Boolean, expected: String) {
        val from = FocusRequester()
        val primary = FocusRequester()
        val fallback = FocusRequester()
        compose.setContent {
            Column {
                Box(
                    Modifier.size(64.dp).testTag("from").focusRequester(from)
                        .onPreviewKeyEvent {
                            if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                            if (it.type == KeyEventType.KeyDown && !primary.tryRequestFocus()) {
                                fallback.tryRequestFocus()
                            }
                            true
                        }.focusable()
                )
                Box(
                    Modifier.size(64.dp).testTag("primary").focusRequester(primary)
                        .focusProperties { canFocus = primaryCanFocus }.focusable()
                )
                Box(Modifier.size(64.dp).testTag("fallback").focusRequester(fallback).focusable())
            }
        }
        compose.runOnIdle { from.requestFocus() }
        compose.onNodeWithTag("from").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag(expected).assertIsFocused()
    }
}
