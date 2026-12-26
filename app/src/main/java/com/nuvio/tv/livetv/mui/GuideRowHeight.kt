/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.nuvio.tv.livetv.model.GuideRowCounts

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

/** The counts to offer when [fit] rows are readable (0: not known), keeping the [selected] one listed. */
internal fun guideRowChoices(fit: Int, selected: Int): List<Int> = GuideRowCounts.choices.filter {
    it == GuideRowCounts.AUTO || it == selected || fit <= 0 || it <= fit
}

/** How many readable rows the guide on screen has room for, for the row count menu (0: no guide measured). */
internal object GuideRowFit {
    var rows by mutableIntStateOf(0)
}
