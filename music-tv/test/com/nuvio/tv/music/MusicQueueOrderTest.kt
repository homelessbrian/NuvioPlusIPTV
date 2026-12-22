/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.music

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class MusicQueueOrderTest {
    @Test fun shuffleKeepsEveryOccurrenceAndTheSelectedEntry() {
        val songs = listOf("a", "b", "a", "c")
        val shuffled = shuffleKeepingEntry(songs, 2, Random(7))
        assertEquals("a", shuffled.first())
        assertEquals(songs.groupingBy { it }.eachCount(), shuffled.groupingBy { it }.eachCount())
    }

    @Test fun shuffleTracksOriginalOccurrencesEvenWhenSongsRepeat() {
        val order = shuffleEntryOrder(4, 2, Random(7))
        assertEquals(2, order.first())
        assertEquals((0..3).toSet(), order.toSet())
        val removed = order.indexOf(0)
        val remaining = order.toMutableList().apply { removeAt(removed) }.map { if (it > 0) it - 1 else it }
        assertEquals(1, remaining.first())
    }

    @Test fun removalTargetsOnlyTheRequestedUpcomingOccurrence() {
        val songs = listOf("a", "b", "a", "c")
        assertEquals(2, upcomingIndex(songs, 1, "a") { it })
        assertEquals(-1, upcomingIndex(songs, 2, "a") { it })
    }
    @Test fun restoredShuffleTracksOccurrences() {
        assertEquals(listOf(1, 0, 2), recoverShuffleOrder(listOf("A", "B", "A"), listOf("B", "A", "A")))
    }
}
