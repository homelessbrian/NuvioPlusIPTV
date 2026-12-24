/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.innertube.Innertube
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MusicCuratorOfflineTest {
    private val liked = listOf(StoredSong(videoId = "v1", title = "Song", artist = "Artist"))

    @Before fun setUp() {
        mockkStatic("com.nuvio.tv.music.MusicRuntimeKt")
        every { MusicListeningStore } returns mockk(relaxed = true) {
            every { topTracks(any()) } returns emptyList()
            every { topArtists(any()) } returns emptyList()
            every { heardIds() } returns emptySet()
        }
        mockkObject(Innertube)
        val down = java.io.IOException("offline")
        coEvery { Innertube.next(any()) } throws down
        coEvery { Innertube.search(any(), any(), any()) } throws down
        coEvery { Innertube.browse(any(), any()) } throws down
    }

    @After fun tearDown() = unmockkAll()

    @Test fun aBuildWithEveryRequestFailingIsMarkedOffline() = runBlocking {
        assertTrue(MusicCurator.build(liked, emptyList(), emptyList()).offline)
    }

    @Test fun oneAnsweredRequestIsEnoughToCountAsOnline() = runBlocking {
        coEvery { Innertube.next(any()) } returns JsonObject(emptyMap())
        assertFalse(MusicCurator.build(liked, emptyList(), emptyList()).offline)
    }
}
