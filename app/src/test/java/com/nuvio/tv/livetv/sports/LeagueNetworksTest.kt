/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LeagueNetworksTest {
    @Test fun `a refreshed network has the current stream and group even without a name change`() = runBlocking {
        val old = LiveChannel("n", "p", "Fixture", "NFL Network", null, null, null,
            "sports", "Sports", 1, "https://example.invalid/old")
        val other = old.copy(key = "other", name = "News")
        val fresh = old.copy(url = "https://example.invalid/new")
        val moved = fresh.copy(groupId = "restricted")
        val updates = LeagueNetworks.updates(flowOf(
            listOf(old, other), listOf(old, other.copy(name = "Local news")),
            listOf(fresh, other), listOf(moved, other), listOf(other)
        )).toList()
        assertEquals(listOf(old, fresh, moved, null), updates.map { it["nfl"]?.single() })
    }
}
