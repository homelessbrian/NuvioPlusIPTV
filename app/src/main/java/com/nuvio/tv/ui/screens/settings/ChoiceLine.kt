package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.Dp

/**
 * For a row that uses Left and Right itself (a slider): moves focus to the button beside it.
 * Null where there is no button.
 */
internal val LocalChoiceButtonJump = compositionLocalOf<(() -> Unit)?> { null }

/** True while the remote is on the row or the button beside it, so the row keeps its size between the two. */
internal val LocalChoiceLineFocused = compositionLocalOf { false }

/**
 * A settings row with a button beside it. The button can only be reached from its own row, so Up
 * and Down always go from one setting to the next and never down the column of buttons.
 */
@Composable
internal fun ChoiceLine(
    gap: Dp,
    button: (@Composable (Modifier) -> Unit)?,
    row: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // Lags [focused] by a frame: moving from the row to its button drops the line's focus for a
    // moment, and a button that stopped being focusable right then would refuse the focus.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(focused) { held = focused }
    val requester = remember { FocusRequester() }
    val jump: (() -> Unit)? = if (button == null) null else ({ requester.requestFocus() })
    Row(Modifier.onFocusChanged { focused = it.hasFocus }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalChoiceButtonJump provides jump, LocalChoiceLineFocused provides (focused || held), content = row)
        }
        if (button != null) {
            Spacer(Modifier.width(gap))
            button(Modifier.focusRequester(requester).focusProperties { canFocus = focused || held })
        }
    }
}
