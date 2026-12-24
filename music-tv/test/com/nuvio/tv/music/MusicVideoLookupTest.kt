/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicVideoLookupTest {
    private fun song(id: String) = Song(id, id, "Artist", null)

    @Test fun earlierResultCannotReplaceALaterSelection() = runTest {
        val lookup = MusicVideoLookup(this)
        val slow = CompletableDeferred<Song>()
        val seen = mutableListOf<Song>()
        lookup.select(song("first"), { withContext(NonCancellable) { slow.await() } }, seen::add)
        yield()
        lookup.select(song("second"), { song("second video") }, seen::add)
        yield()
        slow.complete(song("first video"))
        yield()
        assertEquals(listOf(song("second video")), seen)
    }

    @Test fun closeOrAudioOnlyPickDoesNotReopenVideo() = runTest {
        val lookup = MusicVideoLookup(this)
        val slow = CompletableDeferred<Song>()
        val seen = mutableListOf<Song>()
        lookup.select(song("first"), { withContext(NonCancellable) { slow.await() } }, seen::add)
        yield()
        lookup.cancel()
        slow.complete(song("stale"))
        yield()
        assertEquals(emptyList<Song>(), seen)
    }

    @Test fun directVideoAndMissingMatchKeepTheOriginalTrack() = runTest {
        val lookup = MusicVideoLookup(this)
        val seen = mutableListOf<Song>()
        val video = song("video").copy(isVideo = true)
        lookup.select(video, { error("Already a video") }, seen::add)
        yield()
        lookup.select(song("track"), { null }, seen::add)
        yield()
        assertEquals(listOf(video, song("track")), seen)
    }

    @Test fun failedLookupKeepsTheOriginalTrack() = runTest {
        val lookup = MusicVideoLookup(this)
        val seen = mutableListOf<Song>()
        lookup.select(song("track"), { throw NullPointerException() }, seen::add)
        yield()
        assertEquals(listOf(song("track")), seen)
    }
}
