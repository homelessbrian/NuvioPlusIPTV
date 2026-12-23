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
import java.io.IOException

class MusicScrobbleRetryTest {
    private fun play(name: String, timestamp: Long = 1_000_000L) =
        LastFmPlay("listener", "Artist", name, timestamp, 200L)

    private fun run(plays: List<LastFmPlay>, fail: (LastFmPlay) -> Exception?): List<String> {
        val waiting = plays.toMutableList()
        sendLastFmPlays(
            next = { waiting.firstOrNull() },
            send = { play -> fail(play)?.let { throw it } },
            remove = { waiting.remove(it) }
        )
        return waiting.map { it.track }
    }

    @Test fun playsStayWhenThereIsNoConnection() {
        assertEquals(listOf("a", "b"), run(listOf(play("a"), play("b"))) { IOException("offline") })
    }

    @Test fun playsStayWhileLastFmIsDown() {
        assertEquals(listOf("a"), run(listOf(play("a"))) { LastFmException("offline", 11) })
    }

    @Test fun sentAndRefusedPlaysAreRemoved() {
        val left = run(listOf(play("bad"), play("good"))) {
            if (it.track == "bad") LastFmException("invalid", 6) else null
        }
        assertEquals(emptyList<String>(), left)
    }

    @Test fun playsOlderThanTwoWeeksAreDropped() {
        val now = 2_000_000L
        val kept = keptLastFmPlays(listOf(play("old", now - 15 * 86_400L), play("new", now - 60L)), now)
        assertEquals(listOf("new"), kept.map { it.track })
    }
}
