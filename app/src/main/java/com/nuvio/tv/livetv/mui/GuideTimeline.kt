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
 * The first page keeps the usual date-picker window. Read six more hours near
 * either edge, retaining at most a day of forward listings around the cursor.
 * Times are elapsed hours. Local midnight can be 23 or 25 hours from the last.
 */
internal data class GuideTimeline(
    val origin: Long,
    val firstEnd: Long,
    val limit: Long,
    val end: Long = firstEnd,
) {
    val start = maxOf(origin, end / SLOT * SLOT - maxOf(24 * HOUR, firstEnd - origin))

    fun around(showStart: Long, showEnd: Long): GuideTimeline {
        val nextEnd = when {
            start > origin && showStart <= start + 4 * HOUR ->
                maxOf(firstEnd, end - 6 * HOUR)
            end < limit && showEnd >= end - 4 * HOUR ->
                minOf(limit, end + 6 * HOUR)
            else -> end
        }
        if (nextEnd == end) return this
        val next = copy(end = nextEnd)
        // An unusually long broadcast must not cause alternate reads of both edges.
        if (nextEnd > end && next.start > start && showStart <= next.start + 4 * HOUR) return this
        return next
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
