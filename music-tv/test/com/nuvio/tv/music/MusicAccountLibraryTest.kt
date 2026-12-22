/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicAccountLibraryTest {
    private val tracks = listOf(Song("v1", "Title", "Artist", null))
    private val mixes = listOf(MusicAccountPlaylist("PL1", "Liked road trips", null))

    @Test fun loadsMusicLikesWithoutHomeOrAnEnglishLabel() {
        val calls = java.util.Collections.synchronizedList(mutableListOf<String>())
        val result = readAccountLibrary(
            playlists = { calls.add("list"); mixes },
            playlist = { calls.add(it); tracks },
            card = { calls.add("card"); null },
            shelf = { calls.add("home"); null },
            recover = { calls.add("recover"); false }
        )
        // The playlist list loads alongside the likes, so only the set of calls is fixed.
        assertEquals(setOf("list", "LM"), calls.toSet())
        assertEquals(2, calls.size)
        assertEquals(tracks, result.liked)
        assertEquals(mixes, result.playlists)
    }

    @Test fun resolvesBrowseIdsEvenWithOpaqueReloadKeys() {
        assertEquals("LM", musicPlaylistId("VLLM", null, null))
        assertEquals("LM", musicPlaylistId(null, "opaque", "VLLM"))
        assertEquals("PL2", musicPlaylistId(null, "VLPL2", null))
        assertEquals("LL", musicPlaylistId("LL", null, null))
        assertNull(musicPlaylistId(null, "opaque", "UC1"))
    }

    @Test fun recognizesLocalizedShelvesAndExcludesOtherPlaylists() {
        assertTrue(isLikedMusicShelf("VLLM", null, "Favoritos"))
        assertTrue(isLikedMusicShelf(null, "FEmusic_liked_videos", null))
        assertTrue(isLikedMusicShelf(null, null, "Liked Music"))
        assertFalse(isLikedMusicShelf("VLPL1", null, "Liked Music"))
        assertFalse(isLikedMusicShelf(null, null, "Liked road trips"))
    }

    @Test fun untitledContinuationUsesTrackPlaylistIdentity() {
        assertTrue(isLikedMusicShelf(null, null, null, "LM"))
        assertTrue(isLikedMusicShelf(null, null, null, "VLLM"))
        assertFalse(isLikedMusicShelf(null, null, null, null))
        assertFalse(isLikedMusicShelf(null, null, "Liked Music", "PL1"))
    }

    @Test fun filtersOnlyBuiltInLikesRegardlessOfLanguageOrCustomName() {
        val personal = MusicAccountPlaylist("PL2", "Liked Music", null)
        val builtIn = MusicAccountPlaylist("LM", "Favoritos", null)
        val result = readAccountLibrary({ listOf(personal, builtIn) }, { tracks }, { null }, { null }, { false })
        assertEquals(listOf(personal), result.playlists)
    }

    @Test fun emptyDirectResultFallsBackToAccountCardBeforeHome() {
        var homeCalls = 0
        val result = readAccountLibrary({ mixes }, { emptyList() }, { tracks }, { homeCalls++; null }, { false })
        assertEquals(0, homeCalls)
        assertEquals(tracks, result.liked)
    }

    @Test fun shelfStillWorksWhenDirectAndCardFail() {
        val result = readAccountLibrary({ mixes }, { null }, { error("card") }, { tracks }, { false })
        assertEquals(tracks, result.liked)
    }

    @Test fun playlistFailureDoesNotHideLikes() {
        val result = readAccountLibrary({ error("list") }, { tracks }, { null }, { null }, { false })
        assertEquals(tracks, result.liked)
        assertTrue(result.playlists.isEmpty())
    }

    @Test fun missingLikesAndBrokenHomeDoNotHidePlaylists() {
        val result = readAccountLibrary({ mixes }, { error("LM") }, { null }, { error("home") }, { false })
        assertEquals(mixes, result.playlists)
        assertTrue(result.liked.isEmpty())
    }

    @Test fun genuinelyEmptyLibraryIsValid() {
        val result = readAccountLibrary({ emptyList() }, { emptyList() }, { null }, { null }, { false })
        assertTrue(result.liked.isEmpty())
        assertTrue(result.playlists.isEmpty())
    }

    @Test fun renewsOnceAndRetriesMusicLikes() {
        var attempts = 0
        var renewals = 0
        val result = readAccountLibrary(
            { mixes }, { if (++attempts == 1) null else tracks }, { null }, { null }, { renewals++; true }
        )
        assertEquals(1, renewals)
        assertEquals(2, attempts)
        assertEquals(tracks, result.liked)
    }

    @Test fun totalFailureIsReportedAfterOnlyOneRenewal() {
        var renewals = 0
        val result = runCatching {
            readAccountLibrary({ error("list") }, { null }, { null }, { null }, { renewals++; true })
        }
        assertEquals(1, renewals)
        assertEquals("list", result.exceptionOrNull()?.message)
    }

    @Test fun failedLikesAndPlaylistsAreMarkedIncomplete() {
        val missingLikes = readAccountLibrary({ mixes }, { error("offline") }, { null }, { null }, { false })
        assertFalse(missingLikes.complete)
        val missingLists = readAccountLibrary({ error("offline") }, { tracks }, { null }, { null }, { false })
        assertFalse(missingLists.complete)
        val empty = readAccountLibrary({ emptyList() }, { emptyList() }, { null }, { null }, { false })
        assertTrue(empty.complete)
    }
}
