/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideRenderWindowTest {
    @Test fun renderWindowCoversPartialSlotsAndTheirNeighbours() {
        val halfHour = 1_800_000L
        val origin = 11L * halfHour
        assertNull(guideRenderWindow(origin, 0, 0, 5f))
        assertEquals((origin - halfHour)..(origin + 7 * halfHour), guideRenderWindow(origin, 0, 900, 5f))
        assertEquals(origin..(origin + 9 * halfHour), guideRenderWindow(origin, 175, 900, 5f))
        assertEquals(origin..(origin + 9 * halfHour), guideRenderWindow(origin, 176, 900, 5f))
    }
}
