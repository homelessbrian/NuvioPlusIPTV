/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import com.nuvio.tv.livetv.model.GuideTimeSlots
import kotlin.math.roundToInt

internal fun guidePixelsPerMinute(timelineWidth: Float, slots: Int): Float {
    if (timelineWidth <= 0f) return 5.5f
    val count = GuideTimeSlots.normalize(slots)
    return if (count == GuideTimeSlots.AUTO) {
        (timelineWidth / 195f).coerceIn(3.4f, 6.5f)
    } else {
        timelineWidth / (count * 30)
    }
}

internal fun guideRescaleOffset(offset: Int, previous: Float, current: Float): Int =
    if (previous > 0f) (offset.toDouble() * current / previous).roundToInt() else offset

private const val HOUR = 3_600_000L
private const val SLOT = HOUR / 2

/**
 * The local half hour at or before [t]. Half hours since 1970 are only local half hours where the clock is a whole
 * number of half hours from UTC: in Nepal, the Chatham Islands and Eucla they fall on :15 and :45.
 */
internal fun guideSlot(t: Long): Long {
    val offset = java.util.TimeZone.getDefault().getOffset(t)
    return Math.floorDiv(t + offset, SLOT) * SLOT - offset
}

internal const val LIVE_LOOKBACK = 2 * HOUR

/** Start on the slot containing the live programme's beginning. Keep the live marker
 * visible with a little room to its right, even on narrow grids and all-day feeds. */
internal fun guideLiveSlot(now: Long, showStart: Long?, visibleMinutes: Int): Long {
    val current = guideSlot(now)
    val earliest = now - (visibleMinutes - 15).coerceAtLeast(0) * 60_000L
    val firstVisibleSlot = guideSlot(earliest + SLOT - 1)
    val start = guideSlot(showStart ?: now)
    return start.coerceIn(maxOf(current - LIVE_LOOKBACK, firstVisibleSlot).coerceAtMost(current), current)
}

/** False while a time on the ruler would sit under the clock for now ([shown]: now is on this page). */
internal fun rulerTimeClear(t: Long, now: Long, shown: Boolean, dpPerMinute: Float): Boolean =
    !shown || kotlin.math.abs((t - now) / 60_000f) * dpPerMinute > 40f

private const val PAGE = 8 * HOUR
private const val SPAN = 2 * PAGE
private const val LEFT_MARGIN = 2 * HOUR
private const val RIGHT_MARGIN = 4 * HOUR

/**
 * Keep the date picker's opening window. Once paging, keep half the previous
 * page for reversals and replace the far half in the direction of travel.
 * The time axis shows about three hours to the right of the selection.
 * Times are elapsed hours. Local midnight can be 23 or 25 hours from the last.
 */
internal data class GuideTimeline(
    val origin: Long,
    val firstEnd: Long,
    val limit: Long,
    val start: Long = origin,
    val end: Long = firstEnd,
) {
    fun needsJumpPage(at: Long, forward: Boolean, earliest: Long, showEnd: Long?): Boolean {
        val target = guideJumpTime(at, forward)
        return if (forward) target >= end && showEnd != null && later(showEnd) != this
        else target < start && start > earliest
    }

    fun earlier(earliest: Long): GuideTimeline {
        if (start <= earliest) return this
        val step = if (start == origin) 6 * HOUR else PAGE
        val from = maxOf(earliest, start - step)
        return copy(start = from, end = minOf(end, from + SPAN))
    }

    /** Explicit Right at the last cell. Keep the focused cell attached during the read. */
    fun later(showEnd: Long): GuideTimeline {
        if (end >= limit) return this
        val nextEnd = minOf(limit, end + if (start == origin) 6 * HOUR else PAGE)
        val nextStart = maxOf(start, guideSlot(nextEnd) - SPAN)
        return if (showEnd <= nextStart) this else copy(start = nextStart, end = nextEnd)
    }

    fun around(showStart: Long, showEnd: Long, earliest: Long = origin): GuideTimeline {
        if (start > earliest && showStart <= start + LEFT_MARGIN) {
            val next = earlier(earliest)
            // A long show can straddle the left edge and leave no focusable cell
            // before it. Keep its successor in reach, but don't require the full
            // prefetch margin. The forward guard below keeps this move stable.
            val clippedLeft = showStart <= start && showEnd < next.end
            return if (next.end == end || showEnd <= next.end - RIGHT_MARGIN || clippedLeft) next else this
        }
        // Leave room to step back once without immediately paging the other way.
        if (end >= limit || showEnd <= end - RIGHT_MARGIN) return this
        val next = later(showEnd)
        // An unusually long broadcast must not cause alternate reads of both edges.
        if (next.start > start && showStart <= next.start + LEFT_MARGIN) return this
        return next
    }

    companion object {
        fun open(origin: Long, dayEnd: Long, now: Long, today: Boolean, daysAhead: Int): GuideTimeline {
            val slot = guideSlot(now)
            val firstEnd = if (today) maxOf(dayEnd, slot + 6 * HOUR) else dayEnd
            val limit = now + daysAhead.coerceAtLeast(1) * 24L * HOUR
            // If clocks went back, a calendar date can start beyond the elapsed-hour
            // limit. Keep the last available slot instead of making a negative-width row.
            val lastSlot = guideSlot(limit - 1)
            return GuideTimeline(minOf(origin, lastSlot), minOf(firstEnd, limit), limit)
        }
    }
}

internal fun guideJumpTime(at: Long, forward: Boolean) = if (forward) at + 2 * HOUR else at - 2 * HOUR
