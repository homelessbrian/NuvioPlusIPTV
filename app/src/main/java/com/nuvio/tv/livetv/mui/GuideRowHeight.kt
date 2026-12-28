/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.model.GuideRowCounts
import com.nuvio.tv.livetv.model.LiveTvSettings

/** The shortest row (in dp, at the normal font size) with the standard layout; shorter ones are [GuideTightRows]. */
internal const val GUIDE_MIN_ROW_DP = 52

/**
 * A channel row's height in pixels when [rows] of them fill [areaPx], or null for the standard height (Auto,
 * or the guide not measured yet). Rounded down, so the last row is whole.
 */
internal fun guideRowHeightPx(areaPx: Int, rows: Int): Int? {
    val count = GuideRowCounts.normalize(rows)
    if (count == GuideRowCounts.AUTO || areaPx <= 0) return null
    return (areaPx / count).coerceAtLeast(1)
}

/** How much text [needPx] high has to shrink to fit in [roomPx]: never bigger than it is (1). */
internal fun guideTextScale(roomPx: Float, needPx: Float): Float =
    if (needPx <= 0f) 1f else (roomPx / needPx).coerceIn(0.3f, 1f)

/**
 * Rows too short for the standard layout, because more were picked than fit that way: no spare space around the
 * text, the channel's number beside its name, a smaller logo, and smaller text only when it doesn't fit even so.
 */
@Immutable
internal data class GuideTightRows(
    val row: Dp,
    /** The channel logo's height next to a name. */
    val logo: Dp,
    /** The text size in the rows (1: the usual one). */
    val textScale: Float,
    /** The text size for a show with a line under its title. */
    val underTitleScale: Float,
)

/** Set around the guide's lists while their rows are tight; null with the standard layout. */
internal val LocalGuideTightRows = compositionLocalOf<GuideTightRows?> { null }

/** The tight layout for rows [rowPx] high, or null when the standard one fits. [insetPx]: the space around a tile. */
@Composable
internal fun rememberGuideTightRows(rowPx: Int?, insetPx: Int, s: LiveTvSettings): GuideTightRows? {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.copy(lineHeight = TextUnit.Unspecified)
    val twoLineNames = s.showChannelNames && !s.detailedGuideRows && s.twoLineChannelNames
    val detailed = s.showChannelNames && s.detailedGuideRows
    return remember(rowPx, insetPx, density, style, measurer, twoLineNames, detailed, s.twoLineProgramTitles, s.showProgramTimes) {
        val min = with(density) { (GUIDE_MIN_ROW_DP.dp * density.fontScale.coerceAtLeast(1f)).roundToPx() }
        if (rowPx == null || rowPx >= min) return@remember null
        fun line(size: Int) = measurer.measure("Ag", style.copy(fontSize = size.sp), maxLines = 1, density = density).size.height.toFloat()
        val tile = (rowPx - 2 * insetPx).coerceAtLeast(1)
        val room = tile - with(density) { 2.dp.toPx() }
        val underTitle = line(17) + line(13)
        val need = listOfNotNull(
            line(17),
            (line(17) * 2).takeIf { s.twoLineProgramTitles },
            underTitle.takeIf { s.showProgramTimes },
            (line(16) * 2).takeIf { twoLineNames },
            (line(16) + line(13)).takeIf { detailed },
        ).max()
        with(density) {
            GuideTightRows(
                row = rowPx.toDp(), logo = (tile * 0.82f).toDp().coerceAtMost(44.dp),
                textScale = guideTextScale(room, need), underTitleScale = guideTextScale(room, underTitle),
            )
        }
    }
}

/** Draws the text of [content] at a guide's tight rows' size and line height; as it is with the standard layout. */
@Composable
internal fun GuideRowText(tight: GuideTightRows?, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val style = LocalTextStyle.current
    CompositionLocalProvider(
        LocalGuideTightRows provides tight,
        LocalDensity provides if (tight == null) density else Density(density.density, density.fontScale * tight.textScale),
        LocalTextStyle provides if (tight == null) style else style.copy(lineHeight = TextUnit.Unspecified),
        content = content,
    )
}
