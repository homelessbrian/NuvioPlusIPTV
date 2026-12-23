/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.lyrics.BetterLyrics
import com.music.bitchord.data.lyrics.BiniLyrics
import com.music.bitchord.data.lyrics.LrcLib
import com.music.bitchord.data.lyrics.LyricLine
import com.music.bitchord.data.lyrics.LyricWord
import com.music.bitchord.data.lyrics.YouTubeMusicLyrics
import com.music.bitchord.data.lyrics.YouTubeTranscriptLyrics
import com.music.bitchord.data.model.Song
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MusicLyricsWaitTest {
    private val release = CountDownLatch(1)

    @After fun tearDown() {
        release.countDown()
        unmockkAll()
    }

    @Test fun theBestAnswerIsNotHeldBackBySlowerSources() = runBlocking {
        val line = LyricLine(1_000L, "word", words = listOf(mockk<LyricWord>(relaxed = true)))
        val match = mockk<BiniLyrics.Match>(relaxed = true) { every { lines } returns listOf(line) }
        mockkObject(BiniLyrics, BetterLyrics, LrcLib, YouTubeMusicLyrics, YouTubeTranscriptLyrics)
        coEvery { BiniLyrics.lyrics(any(), any(), any(), any(), any()) } returns match
        // A blocking request, like the real ones: cancelling it does not stop the thread.
        coEvery { BetterLyrics.lyrics(any(), any(), any(), any()) } coAnswers {
            withContext(Dispatchers.IO) { release.await(20, TimeUnit.SECONDS) }
            null
        }
        coEvery { LrcLib.lyrics(any(), any(), any()) } returns null
        coEvery { YouTubeMusicLyrics.lyrics(any()) } returns null
        coEvery { YouTubeTranscriptLyrics.lyrics(any()) } returns null

        val started = System.nanoTime()
        val lyrics = MusicLyricsRepository.lyrics(Song("lyricswait1", "Title", "Artist", null))

        assertEquals("Apple Music · BiniLyrics", lyrics?.source)
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 10)
    }
}
