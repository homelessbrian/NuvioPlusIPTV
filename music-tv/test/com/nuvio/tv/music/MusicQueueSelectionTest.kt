/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import org.junit.Assert.*
import org.junit.Test

class MusicQueueSelectionTest {
    private val online = Song("track", "Song", "Artist", null)

    @Test fun audioOnlySelectionsStartThePickedTrack() {
        for (song in listOf(
            online.copy(localUri = "content://test/song"),
            online.copy(videoId = "local:1"),
            online.copy(videoId = "webdav:2"),
            online.copy(videoId = "navidrome:3")
        )) {
            val started = mutableListOf<Song>()
            selectMusicQueueItem(listOf(online, song), 1) { picked, playAudio ->
                if (playAudio) started.add(picked)
            }
            assertEquals(listOf(song), started)
        }
    }

    @Test fun videoSelectionKeepsAudioPausedForTheHandoff() {
        val video = online.copy(isVideo = true)
        val selected = mutableListOf<Song>()
        selectMusicQueueItem(listOf(online, video), 1) { picked, playAudio ->
            assertFalse(playAudio)
            selected.add(picked)
        }
        assertEquals(listOf(video), selected)
    }

    @Test fun removedQueueEntryIsIgnored() {
        selectMusicQueueItem(listOf(online), 1) { _, _ -> fail("No longer in queue") }
    }
}
