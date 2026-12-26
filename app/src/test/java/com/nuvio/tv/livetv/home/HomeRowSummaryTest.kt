/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.home

import com.nuvio.tv.R
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeRowSummaryTest {
    private val english = mapOf(
        R.string.home_rows_type_live to "Live TV",
        R.string.home_rows_type_sports to "Sports",
        R.string.home_rows_type_vod to "On Demand",
        R.string.home_rows_pick_sports_all_hint to "On now, then starting soon",
        R.string.home_rows_limit_all to "All",
        R.string.home_rows_desc_channels to "%1\$s · up to %2\$d channels",
        R.string.home_rows_desc_sports to "%1\$s · up to %2\$d games",
        R.string.home_rows_desc_vod to "%1\$s · up to %2\$d titles",
    )

    private fun summary(row: HomeLiveRow) = homeRowSummary(row) { id, args -> english.getValue(id).format(*args) }

    @Test fun aRowWithoutALimitSaysAll() {
        assertEquals("Live TV · All", summary(HomeLiveRow.channels("favorites")))
        assertEquals("On now, then starting soon · All", summary(HomeLiveRow.sports()))
        assertEquals("Sports · All", summary(HomeLiveRow.sports().copy(startingSoon = false)))
        assertEquals("On Demand · All", summary(HomeLiveRow.vod(HomeLiveRow.VOD_RECENT_MOVIES)))
    }

    @Test fun aLimitedRowSaysHowMany() {
        assertEquals("Live TV · up to 20 channels", summary(HomeLiveRow.channels("favorites").copy(limit = 20)))
        assertEquals("Sports · up to 5 games", summary(HomeLiveRow.sports().copy(startingSoon = false, limit = 5)))
        assertEquals("On Demand · up to 30 titles", summary(HomeLiveRow.vod(HomeLiveRow.VOD_RECENT_MOVIES).copy(limit = 30)))
    }
}
