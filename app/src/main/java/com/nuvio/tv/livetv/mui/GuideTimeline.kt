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

/**
 * The first page keeps the usual date-picker window. Retain about a day of
 * listings around the cursor, with a shorter window for catch-up.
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
        // Keep the first request small. After that, reuse the 18-hour archive
        // window for longer between shifts, with ten hours of overlap.
        val step = if (start < origin) 8 * HOUR else 6 * HOUR
        val from = maxOf(earliest, start - step)
        // While in catch-up keep enough overlap to reverse direction without
        // retaining every show from the archive back to tonight.
        val span = if (from < origin) 18 * HOUR else maxOf(24 * HOUR, firstEnd - origin)
        return copy(start = from, end = minOf(end, from + span))
    }

    fun around(showStart: Long, showEnd: Long, earliest: Long = origin): GuideTimeline {
        if (start > earliest && showStart <= start + 4 * HOUR) {
            val next = earlier(earliest)
            return if (next.end == end || showEnd < next.end - 4 * HOUR) next else this
        }
        if (end >= limit || showEnd < end - 4 * HOUR) return this
        val nextEnd = minOf(limit, end + 6 * HOUR)
        val nextStart = maxOf(start, nextEnd / SLOT * SLOT - maxOf(24 * HOUR, firstEnd - origin))
        // An unusually long broadcast must not cause alternate reads of both edges.
        if (nextStart > start && showStart <= nextStart + 4 * HOUR) return this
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
