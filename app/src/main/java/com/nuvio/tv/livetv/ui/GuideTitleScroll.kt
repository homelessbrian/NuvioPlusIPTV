/*
 * Contributed by ghbarker (2026) for Nuvio + IPTV.
 * https://github.com/homelessbrian/NuvioPlusIPTV/pull/376
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Reveal just the clipped end, leave time to read it, then rest at the start. */
@Composable
internal fun Modifier.revealGuideTitle(): Modifier {
    var overflow by remember { mutableIntStateOf(0) }
    val distance = overflow
    val pxPerSecond = with(LocalDensity.current) { 30.dp.toPx() }
    val offset = remember(distance, pxPerSecond) { mutableFloatStateOf(0f) }
    if (distance > 0) {
        LaunchedEffect(distance, pxPerSecond) {
            delay(1_200)
            val start = withFrameNanos { it }
            do {
                val elapsed = withFrameNanos { it } - start
                // Round to a 30 Hz step. A delayed frame catches up without slowing the title.
                val step = (elapsed * 30L + 500_000_000L) / 1_000_000_000L
                val progress = step * pxPerSecond / 30f
                offset.floatValue = progress.coerceAtMost(distance.toFloat())
            } while (progress < distance)
            delay(2_500)
            offset.floatValue = 0f
        }
    }

    // Only the text layer observes the animated offset. Measure the full single line once.
    return clipToBounds().layout { measurable, constraints ->
        val child = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
        val width = constraints.constrainWidth(child.width)
        overflow = if (width > 0) (child.width - width).coerceAtLeast(0) else 0
        val direction = if (layoutDirection == LayoutDirection.Rtl) 1f else -1f
        layout(width, child.height) {
            child.placeRelativeWithLayer(0, 0) { translationX = direction * offset.floatValue }
        }
    }
}
