/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MusicPicksTest {
    private fun song(id: String) = Song(id, id, "Artist", null)

    @After fun tearDown() = unmockkAll()

    @Test fun aTrackWithoutAVideoIsRememberedAsSuch() = runTest {
        mockkObject(YtMusicRepository)
        coEvery { YtMusicRepository.search(any(), SearchFilter.VIDEOS) } returns Result.success(emptyList())
        assertNull(YtMusicRepository.resolveVideo(song("no-video")))
        assertNull(YtMusicRepository.resolveVideo(song("no-video")))
        // The second answer needs no searches of its own.
        val searches = TrackMatcher.queries(TrackMatcher.targetOf(song("no-video"))).size
        coVerify(exactly = searches) { YtMusicRepository.search(any(), SearchFilter.VIDEOS) }
    }

    @Test fun aFailedSearchIsNotRememberedAsNoVideo() = runTest {
        mockkObject(YtMusicRepository)
        coEvery { YtMusicRepository.search(any(), SearchFilter.VIDEOS) } returns Result.failure(java.io.IOException())
        assertNull(YtMusicRepository.resolveVideo(song("offline")))
        val match = song("offline").copy(videoId = "video", isVideo = true)
        coEvery { YtMusicRepository.search(any(), SearchFilter.VIDEOS) } returns
            Result.success(listOf(SearchResult.Track(match)))
        assertEquals(match, YtMusicRepository.resolveVideo(song("offline")))
    }

    @Test fun aSongPickedWhileTypingPlaysFromTheSongsShown() {
        val old = MusicSearchState(
            query = "new",
            submitted = false,
            rows = listOf(SearchResult.Track(song("old"))),
            typeahead = listOf(SearchResult.Track(song("a")), SearchResult.Track(song("b"))),
        )
        assertEquals(listOf(song("a"), song("b")) to 1, old.queueFrom(song("b")))
        assertEquals(listOf(song("old")) to 0, old.copy(submitted = true).queueFrom(song("old")))
        assertEquals(listOf(song("gone")) to 0, old.queueFrom(song("gone")))
    }
}
