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

    @Test fun returningToLiveUsesTheProgrammesStartingSlot() {
        val minute = 60_000L
        val start = 12 * hour + 30 * minute
        assertEquals(start, guideLiveSlot(start + 15 * minute, start, 195))
        assertEquals(start, guideLiveSlot(start + 55 * minute, start, 195))
        assertEquals(start, guideLiveSlot(start + 55 * minute, start + 5 * minute, 195))
        assertEquals(13 * hour, guideLiveSlot(start + 55 * minute, null, 195))
        assertEquals(23 * hour + 30 * minute, guideLiveSlot(24 * hour + 10 * minute, 23 * hour + 30 * minute, 195))
    }

    @Test fun slotsStartOnTheLocalHalfHourWhereTheClockIsAQuarterHourOff() {
        val before = java.util.TimeZone.getDefault()
        try {
            for (id in listOf("Asia/Kathmandu", "Asia/Kolkata", "Pacific/Chatham", "America/New_York")) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(id))
                val zone = ZoneId.of(id)
                val at = LocalDate.of(2026, 7, 14).atTime(20, 10).atZone(zone).toInstant().toEpochMilli()
                val slot = LocalDate.of(2026, 7, 14).atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
                assertEquals(id, slot, guideLiveSlot(at, null, 195))
                assertEquals(id, slot - 24 * hour, guideHistoryStart(at, 1, 24))
                // Paging on keeps the left edge on a local half hour too.
                val midnight = LocalDate.of(2026, 7, 15).atStartOfDay(zone).toInstant().toEpochMilli()
                var window = GuideTimeline.open(slot - 2 * hour, midnight, at, today = true, daysAhead = 3)
                repeat(4) { window = window.later(window.end) }
                assertTrue(id, window.start > slot)
                assertEquals(id, 0, java.time.Instant.ofEpochMilli(window.start).atZone(zone).minute % 30)
            }
        } finally {
            java.util.TimeZone.setDefault(before)
        }
    }

    @Test fun longBroadcastsKeepNowInViewAndDoNotExpandTheArchive() {
        val at = 13 * hour + 25 * 60_000L
        assertEquals(11 * hour, guideLiveSlot(at, 2 * hour, 195))
        assertEquals(12 * hour + hour / 2, guideLiveSlot(at, 2 * hour, 90))
        assertEquals(13 * hour, guideLiveSlot(at, 2 * hour, 0))
    }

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

    @Test fun returningThroughAfternoonFootballCanStillReachLive() {
        val morning = 4 * hour + 50 * 60_000L
        val kickoff = 13 * hour
        val finish = 19 * hour + hour / 2
        val opening = GuideTimeline.open(4 * hour, 24 * hour, morning, today = true, daysAhead = 3)
        // Travel right past the game and then back to the first cell on the 2 PM page.
        val afternoon = opening.around(20 * hour, 21 * hour)
        assertEquals(14 * hour, afternoon.start)
        val earlier = afternoon.around(kickoff, finish)
        assertTrue("The preceding programme ends at 1 PM", earlier.start < kickoff)
        assertTrue(earlier.end > finish)
        assertEquals(earlier, earlier.around(kickoff, finish))
        var page = earlier
        for (i in 12 downTo 4) {
            assertTrue(i * hour in page.start until page.end)
            page = page.around(i * hour, (i + 1) * hour)
        }
        assertEquals(opening.origin, page.start)
        assertTrue(morning in page.start until page.end)
    }

    @Test fun rightCrossesAnEdgeWhereLongShowPrefetchWouldReverse() {
        val opening = GuideTimeline.open(4 * hour, 24 * hour, 5 * hour, today = true, daysAhead = 3)
        val kickoff = 13 * hour
        val finish = 25 * hour
        // Auto-paging this cell in either direction would immediately request the other page.
        assertEquals(opening, opening.around(kickoff, finish))
        val next = opening.later(finish)
        assertTrue(next.start < finish && finish < next.end)
        assertEquals(next, next.around(kickoff, finish))
        assertEquals(opening, opening.later(10 * hour))
        var page = next
        while (page.end < page.limit) {
            val after = page.later(page.end)
            assertTrue(after.start < page.end && after.end > page.end)
            assertTrue(after.end - after.start < 17 * hour)
            page = after
        }
        assertEquals(page, page.later(page.end))
    }

    @Test fun historyPagesReachTheConfiguredDayAndStopAtItsFirstSlot() {
        val morning = 52 * hour + 50 * 60_000L
        val opening = GuideTimeline.open(52 * hour, 72 * hour, morning, today = true, daysAhead = 3)
        for (hours in listOf(1, 6, 24, 48)) {
            val start = guideHistoryStart(morning, 3, hours)
            assertEquals((52 - hours) * hour + hour / 2, start)
            var page = opening
            repeat(8) {
                val prior = page.earlier(start)
                assertTrue(prior.start <= page.start && prior.end > page.start)
                page = prior
            }
            assertEquals(start, page.start)
            assertEquals(page, page.earlier(start))
        }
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

    @Test fun timelineSlotsFillTheAvailableWidthWithHalfHourColumns() {
        for (width in listOf(660f, 920f, 1500f)) {
            for (slots in 3..6) {
                val halfHour = guidePixelsPerMinute(width, slots) * 30
                assertEquals(width / slots, halfHour, 0.001f)
            }
        }
        assertEquals(4f, guidePixelsPerMinute(780f, 0), 0.001f)
        assertEquals(4f, guidePixelsPerMinute(780f, -1), 0.001f)
        assertEquals(5.5f, guidePixelsPerMinute(0f, 4), 0.001f)
    }

    @Test fun changingSlotsKeepsTheSameTimeAtTheLeftEdge() {
        val fullWidth = 900f
        val standard = guidePixelsPerMinute(fullWidth, 6)
        val spacious = guidePixelsPerMinute(fullWidth, 3)
        val initialOffset = (150 * standard).toInt()
        val newOffset = guideRescaleOffset(initialOffset, standard, spacious)
        assertEquals(150f, newOffset / spacious, 0.001f)
        assertEquals(initialOffset, guideRescaleOffset(newOffset, spacious, standard))
        assertEquals(initialOffset, guideRescaleOffset(initialOffset, 0f, standard))
    }
}
