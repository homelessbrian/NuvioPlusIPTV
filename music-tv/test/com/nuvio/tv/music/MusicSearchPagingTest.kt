/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicSearchPagingTest {
    @Before fun setUp() {
        // Coroutines are queued and never run: only the immediate state changes are under test.
        Dispatchers.setMain(StandardTestDispatcher())
        mockkStatic("com.nuvio.tv.music.MusicRuntimeKt")
        every { MusicAccountRepository } returns mockk(relaxed = true)
        every { MusicAddonRegistry } returns mockk(relaxed = true) {
            every { configs } returns MutableStateFlow(emptyList())
        }
    }

    @After fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    @Test fun aNewSearchClearsTheCancelledPageRequest() {
        val viewModel = MusicViewModel(mockk<Context>(relaxed = true))
        @Suppress("UNCHECKED_CAST")
        val state = MusicViewModel::class.java.getDeclaredField("_state")
            .apply { isAccessible = true }.get(viewModel) as MutableStateFlow<MusicUiState>
        state.update {
            it.copy(search = it.search.copy(submitted = true, continuation = "next", loadingMore = true))
        }

        viewModel.submitSearch("another")

        assertFalse(viewModel.state.value.search.loadingMore)
    }
}
