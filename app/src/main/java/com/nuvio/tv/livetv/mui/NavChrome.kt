package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.mutableIntStateOf

/**
 * What the app's navigation chrome measured about itself, so the redesigned screens can sit beside
 * it instead of guessing. Written by MainActivity's floating pill, read in the layout phase (no
 * recomposition) by the Live TV and Sports top bars.
 */
object NavChrome {
    /** Right edge of the floating pill in real pixels from the window's left edge; 0 when there is no pill. */
    val pillEndPx = mutableIntStateOf(0)
    /** Bottom edge of the pill in real pixels. */
    val pillBottomPx = mutableIntStateOf(0)
    /** Vertical centre of the pill in real pixels from the window's top; 0 when there is no pill. */
    val pillCenterYPx = mutableIntStateOf(0)
}
