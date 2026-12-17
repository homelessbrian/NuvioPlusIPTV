/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.stalker

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A portal may accept a shorter period after returning a successful but empty guide.
 * Only retry a completed response with no usable rows. Never replay partial output. */
internal suspend fun StalkerClient.streamUsableGuide(
    pastHours: Int,
    futureDays: Int,
    accept: (StalkerProgramme) -> Boolean,
    report: (String) -> Unit,
    write: (StalkerProgramme) -> Unit
): Boolean {
    val hours = (pastHours.coerceAtLeast(1).toLong() + futureDays.coerceAtLeast(1) * 24L)
        .coerceAtMost(31L * 24).toInt()
    for (period in listOf(hours, 24, 6).distinct().filter { it <= hours }) {
        currentCoroutineContext().ensureActive()
        var rejected = 0
        var kept = 0
        var complete = false
        try {
            streamGuide(period, { rejected++ }) { p ->
                if (accept(p)) {
                    write(p)
                    kept++
                } else rejected++
            }
            complete = true
        } finally {
            val state = if (complete) "complete" else "incomplete, discarding staged data"
            report("Stalker guide ${period}h: ${kept + rejected} rows, $rejected rejected, $kept usable ($state)")
        }
        if (kept > 0) return true
    }
    return false
}
