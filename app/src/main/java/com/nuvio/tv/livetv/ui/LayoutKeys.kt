package com.nuvio.tv.livetv.ui

import androidx.compose.ui.input.key.Key

/**
 * Left and Right as the screen is laid out. In Arabic and Hebrew the panels, button rows and seek
 * line are mirrored, so a key handled by hand swaps with them: every handler can go on reading
 * Left as "back toward the start" and Right as "onward".
 */
internal fun Key.forLayout(rtl: Boolean): Key = when {
    !rtl -> this
    this == Key.DirectionLeft -> Key.DirectionRight
    this == Key.DirectionRight -> Key.DirectionLeft
    else -> this
}
