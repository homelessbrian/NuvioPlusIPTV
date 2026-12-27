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

/** How many readable rows the guide on screen has room for, for the row count menu (0: no guide measured). */
internal object GuideRowFit {
    var rows by mutableIntStateOf(0)
}
