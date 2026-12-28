/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.tv.livetv.model.GuideRowCounts
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.modern.ModernPrefs
import kotlin.math.roundToInt

/** The shortest row (in dp, at the normal font size) that still shows a channel's name and number. */
internal const val GUIDE_MIN_ROW_DP = 52

/**
 * A channel row's height in pixels when [rows] of them fill [areaPx], or null for the standard height (Auto,
 * or the guide not measured yet). Rounded down, so the last row is whole. A count that would make rows
 * unreadably short shows as many as stay readable.
 */
internal fun guideRowHeightPx(areaPx: Int, rows: Int, minPx: Int): Int? {
    val count = GuideRowCounts.normalize(rows)
    if (count == GuideRowCounts.AUTO || areaPx <= 0) return null
    return areaPx / count.coerceAtMost((areaPx / minPx.coerceAtLeast(1)).coerceAtLeast(1))
}

/**
 * The count the guide really uses for the [saved] one when [fit] rows are readable (0: not known). The saved count
 * is kept, so it comes back when it fits again.
 */
internal fun guideRowShown(fit: Int, saved: Int): Int =
    if (saved == GuideRowCounts.AUTO || fit <= 0) saved else saved.coerceAtMost(fit)

/** The counts to offer when [fit] rows are readable (0: not known), with the one in use always listed. */
internal fun guideRowChoices(fit: Int, shown: Int): List<Int> {
    val offered = GuideRowCounts.choices.filter { it == GuideRowCounts.AUTO || fit <= 0 || it <= fit }
    return if (shown in offered) offered else offered + shown
}

/** The height (in dp) of the times row over the channel rows. */
internal fun guideRulerDp(smallHeader: Boolean): Int = if (smallHeader) 42 else 46

/** The height (in dp) of what changes with the guide's settings over the channel rows: the info panel and the times. */
internal fun guideHeaderDp(smallHeader: Boolean, details: Boolean, preview: Boolean): Int =
    guideRulerDp(smallHeader) + if (!details && !preview) 4 else (if (smallHeader) 104 else 156) + 6

/**
 * The guide as it was last measured. [areaPx]: the channel rows' space on a page [pagePx] high, of which [fixedPx]
 * at the top doesn't follow the Interface size; [density], [fontScale], [sizeFactor] and [headerDp] as they were then.
 */
internal data class GuideRowsMeasured(
    val areaPx: Int,
    val pagePx: Int,
    val fixedPx: Int,
    val density: Float,
    val fontScale: Float,
    val sizeFactor: Float,
    val headerDp: Int,
) {
    /** How many readable rows fit with this Interface size and header, without the guide being open to measure it. */
    fun rows(sizeFactor: Float, headerDp: Int): Int {
        val ratio = sizeFactor / this.sizeFactor
        val rest = pagePx - fixedPx - areaPx - this.headerDp * density
        val area = pagePx - fixedPx - rest * ratio - headerDp * density * ratio
        val minRow = (GUIDE_MIN_ROW_DP * density * ratio * fontScale.coerceAtLeast(1f)).roundToInt().coerceAtLeast(1)
        return (area.roundToInt() / minRow).coerceAtLeast(1)
    }
}

/** How many readable rows the guide has room for, for the row count menu. */
internal object GuideRowFit {
    var measured by mutableStateOf<GuideRowsMeasured?>(null)

    /** Follows the settings right away, also while the guide is closed (0: no guide measured yet). */
    fun rows(s: LiveTvSettings): Int = measured?.rows(
        ModernPrefs.sizeFactor, guideHeaderDp(s.smallHeader, s.showProgramDetails, s.showPreview),
    ) ?: 0
}
