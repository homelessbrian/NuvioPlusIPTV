/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingWidthTest {
    @Test fun theArtworkGivesWayToTheButtonsAtBigSizes() {
        // A 960-wide TV at Normal, Large and Extra large, less the page margins.
        assertEquals(320.dp, nowPlayingArtWidth(1010.dp))
        assertEquals(269.dp, nowPlayingArtWidth(877.dp))
        assertEquals(200.dp, nowPlayingArtWidth(759.dp))
    }
}
