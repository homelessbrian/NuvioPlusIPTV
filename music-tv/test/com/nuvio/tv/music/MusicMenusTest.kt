/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class MusicMenusTest {
    @get:Rule val folder = TemporaryFolder()
    private val runtimeJob = Job()
    private val accounts = mockk<MusicAccountRepositoryStore>(relaxed = true)

    private fun song(id: String) = Song(id, id, "Artist", null)
    private fun songs(vararg ids: String) = ids.map(::song)

    @Before fun setUp() {
        // Coroutines on Main are queued and never run: only the immediate changes are under test.
        Dispatchers.setMain(StandardTestDispatcher())
        mockkStatic("com.nuvio.tv.music.MusicRuntimeKt")
        every { MusicAccountRepository } returns accounts
        every { MusicPlayer } returns mockk(relaxed = true)
        every { MusicStreamResolver } returns mockk(relaxed = true)
        mockkObject(MusicCurator)
        every { MusicCurator.loadCached(any()) } returns null
        every { MusicAddonRegistry } returns mockk(relaxed = true) {
            every { configs } returns MutableStateFlow(emptyList())
        }
    }

    @After fun tearDown() {
        runtimeJob.cancel()
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun player() = MusicPlayerStore(mockk<MusicRuntime> { every { job } returns runtimeJob })

    // ---- hold OK ----

    @Test fun aMixCardHasTheMixsMenuNotItsCoverSongs() {
        assertEquals(ShelfHoldKind.MIX, shelfHoldKind("cover", "mix-1", isMix = true))
        assertEquals(ShelfHoldKind.COLLECTION, shelfHoldKind("preview", "RDCLAK5uy_1", isMix = false))
        assertEquals(ShelfHoldKind.SONG, shelfHoldKind("song", null, isMix = false))
        assertEquals(ShelfHoldKind.NONE, shelfHoldKind(null, "UC123", isMix = false))
    }

    @Test fun downloadAllReadsEveryPageOfAPlaylist() = runBlocking {
        mockkObject(YtMusicRepository)
        coEvery { YtMusicRepository.browseSongs(any()) } returns
            Result.success(YtMusicRepository.SongPage(songs("1"), continuation = "more"))
        coEvery { YtMusicRepository.allSongs("VLPL1") } returns Result.success(songs("1", "2", "3"))
        assertEquals(songs("1", "2", "3"), musicBrowseSongs("PL1"))
    }

    // ---- the rest of a long list ----

    @Test fun laterPagesJoinTheQueueTheyBelongTo() {
        val player = player()
        player.playQueue(songs("1", "2"))
        player.appendToQueue(player.queueId, songs("3", "4"))
        assertEquals(songs("1", "2", "3", "4"), player.state.value.queue)
        assertEquals(0, player.state.value.index)
    }

    @Test fun laterPagesDoNotJoinAnotherQueue() {
        val player = player()
        player.playQueue(songs("1", "2"))
        val old = player.queueId
        player.playQueue(songs("x"))
        player.appendToQueue(old, songs("3"))
        assertEquals(songs("x"), player.state.value.queue)

        val cleared = player.queueId
        player.clearUpcoming()
        player.appendToQueue(cleared, songs("3"))
        assertEquals(songs("x"), player.state.value.queue)
    }

    // ---- search ----

    @Test fun typingDuringASearchStopsTheSpinner() {
        val viewModel = MusicViewModel(mockk<Context>(relaxed = true))
        viewModel.submitSearch("first")
        viewModel.onSearchQueryChanged("first song")
        assertFalse(viewModel.state.value.search.loading)
    }

    // ---- saved account library ----

    @Test fun openingMusicKeepsTheSavedLibrary() {
        every { accounts.isSignedIn() } returns true
        MusicViewModel(mockk<Context>(relaxed = true)).reloadForAccount("7")
        verify(exactly = 0) { accounts.forgetSavedLibrary() }
        verify { accounts.keepSavedLibraryOf("7") }
    }

    @Test fun switchingAccountStillDropsTheSavedLibrary() {
        every { accounts.isSignedIn() } returns true
        MusicViewModel(mockk<Context>(relaxed = true)).reloadForAccount()
        verify { accounts.forgetSavedLibrary() }
    }

    @Test fun theSavedLibraryIsOnlyShownToItsOwnAccount() {
        val store = MusicAccountRepositoryStore(mockk(relaxed = true) {
            every { job } returns runtimeJob
            every { name(any()) } returns "library.json"
        })
        MusicAccountRepositoryStore::class.java.getDeclaredField("appContext")
            .apply { isAccessible = true }
            .set(store, mockk<Context> { every { filesDir } returns folder.root })
        val library = MusicAccountRepositoryStore.Library(songs("1"), emptyList())
        store.saveLibrary(library, "7")

        store.keepSavedLibraryOf("7")
        assertEquals(songs("1"), store.savedLibrary()?.liked)

        store.keepSavedLibraryOf("8")
        assertNull(store.savedLibrary())
        assertFalse(File(folder.root, "library.json").exists())
    }
}
