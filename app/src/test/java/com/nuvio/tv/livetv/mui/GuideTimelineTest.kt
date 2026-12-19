/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideTimelineTest {
    private val hour = 3_600_000L
    private val now = 16 * hour + 12 * 60_000L

    @Test fun todayStartsSmallThenCrossesMidnightBeforeTheLastShow() {
        val opening = GuideTimeline.open(15 * hour, 24 * hour, now, today = true, daysAhead = 3)
        assertEquals(24 * hour, opening.end)
        assertEquals(opening, opening.around(16 * hour, 17 * hour))
        val evening = opening.around(20 * hour, 21 * hour)
        assertTrue(evening.end > 24 * hour)
        assertEquals(opening.start, evening.start)
        assertEquals(evening, evening.around(23 * hour, 25 * hour))
    }

    @Test fun forwardAndReverseKeepTheSelectedShowAndBoundEachRead() {
        for (days in listOf(1, 3, 14)) {
            val opening = GuideTimeline.open(15 * hour, 24 * hour, now, today = true, daysAhead = days)
            var window = opening
            val last = 16 + days * 24
            fun focus(index: Int) {
                val at = index * hour
                assertTrue(at in window.start until window.end)
                window = window.around(at, at + hour)
                assertTrue(at in window.start until window.end)
                assertTrue(window.end - window.start < 25 * hour)
                assertEquals(0L, window.start % (hour / 2))
                assertEquals(window, window.around(at, at + hour))
            }
            for (i in 16..last) focus(i)
            assertEquals(now + days * 24 * hour, window.end)
            for (i in last downTo 16) focus(i)
            assertEquals(opening.origin, window.start)
        }
    }

    @Test fun pickedDateKeepsBothLocalMidnightsAcrossClockChanges() {
        val zone = ZoneId.of("America/New_York")
        for ((date, length) in listOf("2026-03-08" to 23, "2026-11-01" to 25)) {
            val day = LocalDate.parse(date)
            val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val stop = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val page = GuideTimeline.open(start, stop, start - hour, today = false, daysAhead = 3)
            assertEquals(length * hour, page.end - page.start)
            assertTrue(page.around(stop - hour, stop).end > stop)
        }
    }

    @Test fun lateOpeningAndFinalPartialDayStayWithinTheRequestedHorizon() {
        val late = GuideTimeline.open(22 * hour, 24 * hour, 23 * hour, today = true, daysAhead = 1)
        assertEquals(29 * hour, late.end)
        val final = GuideTimeline.open(72 * hour, 96 * hour, now, today = false, daysAhead = 3)
        assertEquals(now + 72 * hour, final.end)
        assertEquals(final, final.around(88 * hour, 89 * hour))
    }

    @Test fun clockRollbackCanPutTheRequestedMidnightBeyondTheLastAvailableHour() {
        val zone = ZoneId.of("America/New_York")
        val day = LocalDate.parse("2026-11-01")
        val at = day.atTime(0, 15).atZone(zone).toInstant().toEpochMilli()
        val midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val page = GuideTimeline.open(midnight, midnight + 24 * hour, at, today = false, daysAhead = 1)
        assertEquals(at + 24 * hour, page.end)
        assertTrue(page.start < page.end && page.end < midnight)
    }

    @Test fun aDayLongListingDoesNotTriggerAnEndlessSeriesOfWindowShifts() {
        val page = GuideTimeline.open(0, 24 * hour, now, today = true, daysAhead = 3)
        assertEquals(page, page.around(0, 24 * hour))
    }

    @Test fun catchupReusesTheWindowAndClampsTheLastPartialPage() {
        val origin = 7 * 24 * hour
        val page = GuideTimeline.open(origin, origin + 24 * hour, origin + hour, today = true, daysAhead = 3)
        val earliest = origin - 17 * hour
        val first = page.earlier(earliest)
        assertEquals(origin - 6 * hour, first.start)
        val next = first.around(first.start + 2 * hour, first.start + 3 * hour, earliest)
        assertEquals(first.start - 8 * hour, next.start)
        assertEquals(16 * hour, next.end - next.start)
        assertEquals(first.start + 8 * hour, next.end)
        assertEquals(next, next.around(first.start + 3 * hour, first.start + 4 * hour, earliest))
        val last = next.earlier(earliest)
        assertEquals(earliest, last.start)
        assertEquals(last, last.earlier(earliest))
    }

    @Test fun reversingDropsTheOppositeEdgeWithoutReopeningThePreviousPage() {
        val origin = 100 * hour
        val page = GuideTimeline.open(origin, origin + 9 * hour, origin + hour, today = true, daysAhead = 3)
        val limit = origin - 70 * hour
        val middle = page.earlier(limit).earlier(limit)
        val older = middle.around(middle.start + 2 * hour, middle.start + 3 * hour, limit)
        assertEquals(middle.start - 8 * hour, older.start)
        assertEquals(middle.end - 8 * hour, older.end)
        val later = older.around(older.end - 4 * hour, older.end - 3 * hour, limit)
        assertEquals(middle, later)
        assertEquals(later, later.around(older.end - 5 * hour, older.end - 4 * hour, limit))
    }

    @Test fun catchupSlidesWithoutLosingTheSelectionAndCanReturnThroughNow() {
        val origin = 7 * 24 * hour
        val page = GuideTimeline.open(origin, origin + 24 * hour, origin + hour, today = true, daysAhead = 3)
        val earliest = origin - 72 * hour
        var window = page.earlier(earliest)
        fun focus(at: Long) {
            assertTrue(at in window.start until window.end)
            val stop = at + hour
            window = window.around(at, stop, if (at < origin) earliest else origin)
            assertTrue(at in window.start until window.end)
            assertTrue(window.end - window.start <= 24 * hour)
            assertTrue(window.start >= earliest)
        }
        for (i in 1..72) focus(origin - i * hour)
        assertEquals(earliest, window.start)
        assertEquals(window, window.earlier(earliest))
        for (i in -72..60) focus(origin + i * hour)
        assertTrue(window.start > origin)
    }
}
