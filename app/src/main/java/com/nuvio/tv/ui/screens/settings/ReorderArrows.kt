/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged

/** Use inside a row keyed by its item, so focus can follow the row during a move. */
@Composable
internal fun ReorderArrows(
    index: Int,
    lastIndex: Int,
    onMove: (Int) -> Unit,
    button: @Composable (up: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) -> Unit
) {
    val up = remember { FocusRequester() }
    val down = remember { FocusRequester() }
    var focusedDirection by remember { mutableIntStateOf(0) }
    var boundaryMove by remember { mutableIntStateOf(0) }

    LaunchedEffect(index, lastIndex) {
        val replacement = when {
            boundaryMove == -1 && index == 0 && index < lastIndex -> down
            boundaryMove == 1 && index == lastIndex && index > 0 -> up
            else -> null
        }
        boundaryMove = 0
        // At an end of the list the focused arrow is disabled. Stay on the moved row.
        replacement?.let { runCatching { it.requestFocus() } }
    }

    fun focusModifier(requester: FocusRequester, direction: Int) =
        Modifier.focusRequester(requester).onFocusChanged {
            if (it.isFocused) focusedDirection = direction
            else if (focusedDirection == direction) focusedDirection = 0
        }

    button(true, index > 0, focusModifier(up, -1)) {
        boundaryMove = if (focusedDirection == -1 && index == 1) -1 else 0
        onMove(-1)
    }
    button(false, index < lastIndex, focusModifier(down, 1)) {
        boundaryMove = if (focusedDirection == 1 && index + 1 == lastIndex) 1 else 0
        onMove(1)
    }
}
