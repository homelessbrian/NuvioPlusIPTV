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
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideRenderWindowTest {
    @Test fun replacementScrollUsesGridWidthUntilTheFirstLayout() {
        val slot = 1_800_000L
        val start = 12 * slot
        val expected = requireNotNull(archiveRenderWindow(start, 1800, 900, 5f))
        assertEquals(expected, archiveRenderWindow(start, 1800, 0, 5f, initialWidth = 900))
        assertEquals(expected, archiveRenderWindow(start, 1800, 900, 5f, initialWidth = 1500))
        assertNull(archiveRenderWindow(start, 1800, 0, 5f, initialWidth = -1))
    }

    @Test fun aTimeGivesWayToTheClockForNow() {
        val minute = 60_000L
        val hour = 60 * minute
        assertEquals(false, rulerTimeClear(24 * hour, 24 * hour - 5 * minute, shown = true, dpPerMinute = 5f))
        assertEquals(false, rulerTimeClear(24 * hour, 24 * hour + 8 * minute, shown = true, dpPerMinute = 5f))
        assertEquals(true, rulerTimeClear(24 * hour, 24 * hour + 9 * minute, shown = true, dpPerMinute = 5f))
        assertEquals(true, rulerTimeClear(24 * hour, 24 * hour, shown = false, dpPerMinute = 5f))
    }

    @Test fun archiveKeepsTheSameTitlesReadyAcrossShortSteps() {
        val slot = 1_800_000L
        val start = 12 * slot
        val band = archiveRenderWindow(start, 0, 900, 5f)
        assertEquals((start - slot)..(start + 10 * slot), band)
        assertEquals(band, archiveRenderWindow(start, 450, 900, 5f))
        assertEquals((start + 3 * slot)..(start + 14 * slot), archiveRenderWindow(start, 600, 900, 5f))
        assertEquals(band, archiveRenderWindow(start - 16 * slot, 2400, 900, 5f))
        assertNull(archiveRenderWindow(start, 0, 0, 5f))
    }

    @Test fun archiveDoesNotSwitchBandsWhenASlotIsRoundedDownToPixels() {
        val slot = 1_800_000L
        val start = 30 * slot
        val ppm = 4.18f
        val boundary = (240 * ppm).toInt()
        val range = archiveRenderWindow(start, boundary, 900, ppm)
        assertEquals(range, archiveRenderWindow(start, boundary + 1, 900, ppm))
        assertEquals(range, archiveRenderWindow(start - 16 * slot, (720 * ppm).toInt(), 900, ppm))
    }

    @Test fun archiveIncludesBothVisibleEdgesAtFractionalScale() {
        val start = 86_400_000L
        val ppm = 3.125f
        val width = 831
        for (offset in 0..1500) {
            val window = requireNotNull(archiveRenderWindow(start, offset, width, ppm))
            val left = start + (offset * 60_000.0 / ppm).toLong()
            val right = start + ((offset + width) * 60_000.0 / ppm).toLong()
            assertTrue(left in window && right in window)
            assertTrue(window.last - window.first <= 14 * 1_800_000L)
        }
    }

    @Test fun renderWindowCoversPartialSlotsAndTheirNeighbours() {
        val halfHour = 1_800_000L
        val origin = 11L * halfHour
        assertNull(guideRenderWindow(origin, 0, 0, 5f))
        assertEquals((origin - halfHour)..(origin + 7 * halfHour), guideRenderWindow(origin, 0, 900, 5f))
        assertEquals(origin..(origin + 9 * halfHour), guideRenderWindow(origin, 175, 900, 5f))
        assertEquals(origin..(origin + 9 * halfHour), guideRenderWindow(origin, 176, 900, 5f))
    }
}
