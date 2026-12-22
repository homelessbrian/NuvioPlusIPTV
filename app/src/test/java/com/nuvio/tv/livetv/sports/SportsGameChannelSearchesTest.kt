/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsGameChannelSearchesTest {
    @Test fun manualSearchStopsAutomaticScanBeforeReadingAndBlocksAnotherAutomaticScan() = runTest {
        val searches = SportsGameChannelSearches()
        val steps = mutableListOf<String>()
        backgroundScope.launch {
            searches.searchAutomatically("game") {
                steps += "automatic started"
                try {
                    awaitCancellation()
                } finally {
                    steps += "automatic stopped"
                }
            }
            delay(60_000)
            searches.searchAutomatically("game") { steps += "automatic retry"; false }
        }
        runCurrent()

        val result = searches.searchManually("game") {
            steps += "manual started"
            assertFalse(searches.searchAutomatically("game") { steps += "duplicate automatic scan"; true })
            runCurrent()
            3
        }

        assertEquals(3, result)
        assertEquals(listOf("automatic started", "automatic stopped", "manual started"), steps)
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("automatic retry", steps.last())
    }

    @Test fun concurrentManualSearchesForSameGameShareOneResult() = runTest {
        val searches = SportsGameChannelSearches()
        val finish = CompletableDeferred<Unit>()
        var scans = 0
        val first = async {
            searches.searchManually("game") {
                scans++
                finish.await()
                4
            }
        }
        runCurrent()
        val second = async { searches.searchManually("game") { scans++; 9 } }
        runCurrent()
        finish.complete(Unit)

        assertEquals(4, first.await())
        assertEquals(4, second.await())
        assertEquals(1, scans)
    }

    @Test fun cancellationAllowsAnotherSearchAndLeavesOtherGamesAlone() = runTest {
        val searches = SportsGameChannelSearches()
        var otherStopped = false
        backgroundScope.launch {
            searches.searchAutomatically("other") {
                try {
                    awaitCancellation()
                } finally {
                    otherStopped = true
                }
            }
        }
        val pending = async { searches.searchManually("game") { awaitCancellation() } }
        runCurrent()
        pending.cancelAndJoin()

        assertEquals(1, searches.searchManually("game") { 1 })
        assertFalse(otherStopped)
    }
}
