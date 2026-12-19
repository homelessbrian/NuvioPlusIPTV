/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

private const val HOUR = 3_600_000L
private const val SLOT = HOUR / 2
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
    fun earlier(earliest: Long): GuideTimeline {
        if (start <= earliest) return this
        val step = if (start == origin) 6 * HOUR else PAGE
        val from = maxOf(earliest, start - step)
        return copy(start = from, end = minOf(end, from + SPAN))
    }

    fun around(showStart: Long, showEnd: Long, earliest: Long = origin): GuideTimeline {
        if (start > earliest && showStart <= start + LEFT_MARGIN) {
            val next = earlier(earliest)
            return if (next.end == end || showEnd <= next.end - RIGHT_MARGIN) next else this
        }
        // Leave room to step back once without immediately paging the other way.
        if (end >= limit || showEnd <= end - RIGHT_MARGIN) return this
        val nextEnd = minOf(limit, end + if (start == origin) 6 * HOUR else PAGE)
        val nextStart = maxOf(start, nextEnd / SLOT * SLOT - SPAN)
        // An unusually long broadcast must not cause alternate reads of both edges.
        if (nextStart > start && showStart <= nextStart + LEFT_MARGIN) return this
        return copy(start = nextStart, end = nextEnd)
    }

    companion object {
        fun open(origin: Long, dayEnd: Long, now: Long, today: Boolean, daysAhead: Int): GuideTimeline {
            val slot = now / SLOT * SLOT
            val firstEnd = if (today) maxOf(dayEnd, slot + 6 * HOUR) else dayEnd
            val limit = now + daysAhead.coerceAtLeast(1) * 24L * HOUR
            // If clocks went back, a calendar date can start beyond the elapsed-hour
            // limit. Keep the last available slot instead of making a negative-width row.
            val lastSlot = (limit - 1) / SLOT * SLOT
            return GuideTimeline(minOf(origin, lastSlot), minOf(firstEnd, limit), limit)
        }
    }
}
