/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.mui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayScoreTextTest {

    @Test
    fun `the score reads as it is on a left to right page`() {
        assertEquals("10–7", playScoreText("10–7", rightToLeft = false))
    }

    @Test
    fun `the first side's number is on the right on a right to left page`() {
        assertEquals("7–10", playScoreText("10–7", rightToLeft = true))
        assertEquals("161/7–191/8", playScoreText("191/8–161/7", rightToLeft = true))
    }
}
