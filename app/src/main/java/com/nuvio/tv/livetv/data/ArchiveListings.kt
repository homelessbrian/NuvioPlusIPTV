/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel

/** Include the shows straddling the window. Only completed, in-range shows need replay IDs. */
internal fun archiveCovers(rows: List<EpgProgram>, channel: LiveChannel, from: Long, now: Long): Boolean {
    var through = from
    for (p in rows.sortedBy { it.startMs }) {
        if (p.stopMs <= through || EpgDatabase.isEmptyListing(p)) continue
        if (p.startMs > through) return false
        if (p.startMs >= from && p.stopMs <= now && !CatchupUrlBuilder.isAvailable(channel, p, now)) return false
        through = p.stopMs
        if (through >= now) return true
    }
    return false
}

/** An archive may fill holes but must never replace a programme on a shared guide. */
internal fun archiveGaps(sorted: List<EpgProgram>, existing: List<EpgProgram>): List<EpgProgram> {
    val saved = existing.sortedBy { it.startMs }
    var i = 0
    val additions = ArrayList<EpgProgram>()
    for (p in sorted) {
        if (EpgDatabase.isEmptyListing(p) || (additions.lastOrNull()?.stopMs ?: Long.MIN_VALUE) > p.startMs) continue
        while (i < saved.size && saved[i].stopMs <= p.startMs) i++
        if (i == saved.size || saved[i].startMs >= p.stopMs) additions.add(p)
    }
    return additions
}
