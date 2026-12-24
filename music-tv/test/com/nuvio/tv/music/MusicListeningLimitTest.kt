/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicListeningLimitTest {
    private data class Entry(val name: String, val plays: Int, val lastPlayed: Long)

    private fun record(history: List<Entry>, name: String, now: Long): List<Entry> {
        val entry = Entry(name, (history.firstOrNull { it.name == name }?.plays ?: 0) + 1, now)
        val sorted = (history.filterNot { it.name == name } + entry)
            .sortedWith(compareByDescending<Entry> { it.plays }.thenByDescending { it.lastPlayed })
        return keepListens(sorted, 8, entry) { it.lastPlayed }
    }

    @Test fun aNewEntryCanBuildUpPlaysInAFullList() {
        // Eight entries with several plays each; "e0" is the most played.
        var history = (0 until 8).map { Entry("e$it", 10 - it, it.toLong()) }
        history = record(history, "new", 100L)
        history = record(history, "other", 101L)
        history = record(history, "new", 102L)

        assertEquals(8, history.size)
        assertEquals(2, history.first { it.name == "new" }.plays)
        assertTrue(history.any { it.name == "e0" })
    }
}
