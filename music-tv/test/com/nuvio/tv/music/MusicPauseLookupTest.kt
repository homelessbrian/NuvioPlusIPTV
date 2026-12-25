/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicPauseLookupTest {
    private val main = StandardTestDispatcher()
    private val runtimeJob = Job()

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        runtimeJob.cancel()
        Dispatchers.resetMain()
    }

    private fun player() = MusicPlayerStore(mockk<MusicRuntime> { every { job } returns runtimeJob })

    private fun MusicPlayerStore.set(name: String, value: Any?) =
        MusicPlayerStore::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    @Test fun pauseCancelsTheAutoplayLookup() {
        val player = player()
        val lookup = Job()
        player.set("radioJob", lookup)
        player.pause()
        assertTrue(lookup.isCancelled)
    }

    @Test fun sleepTimerCancelsTheAutoplayLookup() {
        val player = player()
        val lookup = Job()
        player.set("radioJob", lookup)
        // SystemClock reads 0 in unit tests, so this timer has already run out.
        player.set("sleepTimerEndsAt", 0L)
        MusicPlayerStore::class.java.getDeclaredMethod("ensureTicker")
            .apply { isAccessible = true }.invoke(player)
        main.scheduler.runCurrent()
        assertTrue(lookup.isCancelled)
    }
}
