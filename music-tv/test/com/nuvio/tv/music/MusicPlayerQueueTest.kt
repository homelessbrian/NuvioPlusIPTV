/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.view.KeyEvent
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the queue does while the next song is still being looked up, and after the last one. */
@OptIn(ExperimentalCoroutinesApi::class)
class MusicPlayerQueueTest {
    private val main = StandardTestDispatcher()
    private val runtimeJob = Job()
    private val exo = mockk<ExoPlayer>(relaxed = true)
    private val lookups = CountDownLatch(1)
    private var items = 0
    private lateinit var player: MusicPlayerStore

    private fun song(id: String) = Song(id, id, "Artist", null)
    private fun songs(vararg ids: String) = ids.map(::song)
    private val queued get() = player.state.value.queue.map { it.videoId }

    @Before fun setUp() {
        Dispatchers.setMain(main)
        mockkStatic("com.nuvio.tv.music.MusicRuntimeKt")
        every { MusicAddonRegistry } returns mockk(relaxed = true) {
            every { isAddonTrack(any()) } returns false
        }
        // The song lookups don't answer during a test.
        every { MusicStreamResolver } returns mockk(relaxed = true) {
            every { resolve(any()) } answers { lookups.await(); error("no stream") }
        }
        every { MusicSettings } returns mockk(relaxed = true) {
            every { preferAddonSources } returns MutableStateFlow(false)
        }
        every { MusicDownloads } returns mockk(relaxed = true) {
            every { downloadedMediaItem(any()) } returns null
            coEvery { savedFileItem(any()) } returns null
        }
        mockkObject(YtMusicRepository)
        every { exo.mediaItemCount } answers { items }
        every { exo.clearMediaItems() } answers { items = 0 }
        player = MusicPlayerStore(mockk<MusicRuntime> { every { job } returns runtimeJob })
        field("player").set(player, exo)
    }

    @After fun tearDown() {
        runtimeJob.cancel()
        lookups.countDown()
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun field(name: String) =
        MusicPlayerStore::class.java.getDeclaredField(name).apply { isAccessible = true }

    /** Puts [ids] in the queue with the first one playing. */
    private fun playing(vararg ids: String) {
        val list = songs(*ids)
        @Suppress("UNCHECKED_CAST")
        val state = field("_state").get(player) as MutableStateFlow<MusicPlayerStore.State>
        state.value = state.value.copy(song = list.first(), queue = list, index = 0, isPlaying = true)
        field("originalQueue").set(player, list)
        field("shuffleOrder").set(player, list.indices.toList())
        items = 1
    }

    private fun listener() = field("playerListener").get(player) as Player.Listener

    /** Radio answers on a background thread, then goes on with the main one. */
    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end) {
            main.scheduler.runCurrent()
            if (condition()) return
            Thread.sleep(10)
        }
        assertTrue("timed out", condition())
    }

    @Test fun theOldSongIsGoneWhileTheNextOneIsLookedUp() {
        playing("1", "2")
        player.next()
        assertEquals(0, items)
    }

    @Test fun leavingAVideoDuringTheLookupPlaysTheNewSong() {
        playing("1", "2")
        player.jumpTo(1, play = false)
        main.scheduler.runCurrent()
        clearMocks(exo, answers = false)
        player.jumpTo(1, 0L, play = true)
        // Not the song that was loaded before: the lookup starts again, this time to play.
        verify(exactly = 0) { exo.play() }
        verify { exo.stop() }
        assertEquals(false, field("startPaused").get(player))
    }

    @Test fun anEmptyPlayerThatEndsDoesNotSkipTheSong() {
        playing("1", "2", "3")
        player.next()
        listener().onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(1, player.state.value.index)
        items = 1
        listener().onPlaybackStateChanged(Player.STATE_ENDED)
        assertEquals(2, player.state.value.index)
    }

    @Test fun autoplayLeavesOutTheSongThatJustEnded() {
        coEvery { YtMusicRepository.radio("1", any()) } returns Result.success(songs("1", "2", "3"))
        playing("1")
        player.startRadio(song("1"), ended = true)
        waitFor { queued == listOf("2", "3") }
        assertEquals(0, player.state.value.index)
    }

    @Test fun radioOnTheCurrentSongLetsItPlayOn() {
        coEvery { YtMusicRepository.radio("1", any()) } returns Result.success(songs("1", "2", "3"))
        playing("1", "old")
        player.startRadio(song("1"))
        waitFor { queued == listOf("1", "2", "3") }
        verify(exactly = 0) { exo.stop() }
        assertTrue(player.state.value.isPlaying)
    }

    @Test fun autoplayWithNothingToPlayStopsLoading() {
        for (answer in listOf(Result.success(songs("1")), Result.failure(Exception("offline")))) {
            coEvery { YtMusicRepository.radio("1", any()) } returns answer
            playing("1")
            listener().onPlaybackStateChanged(Player.STATE_BUFFERING)
            assertTrue(player.state.value.isBuffering)
            player.startRadio(song("1"), ended = true)
            waitFor { player.state.value.error != null && !player.state.value.isBuffering }
            assertFalse(player.state.value.isPlaying)
        }
    }

    @Test fun autoplayOfflineSaysThereIsNoInternet() {
        coEvery { YtMusicRepository.radio("1", any()) } returns
            Result.failure(java.net.UnknownHostException("Unable to resolve host \"music.youtube.com\""))
        playing("1")
        player.startRadio(song("1"), ended = true)
        waitFor { player.state.value.error != null }
        assertEquals("No internet connection.", player.state.value.error)
    }

    @Test fun mediaKeysBelongToAnOpenVideo() {
        playing("1", "2")
        val pressed = mutableListOf<Int>()
        player.videoMediaKey = { pressed += it; it in VIDEO_MEDIA_KEYS }
        assertTrue(player.handleMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, down = true))
        assertTrue(player.handleMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, down = false))
        assertEquals(listOf(KeyEvent.KEYCODE_MEDIA_NEXT), pressed)
        assertEquals(0, player.state.value.index)
        player.videoMediaKey = null
        assertFalse(player.handleMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, down = true))
    }

    @Test fun pauseKeyDuringALookupStopsIt() {
        playing("1", "2")
        player.next()
        val lookup = field("resolutionJob").get(player) as Job
        assertTrue(player.handleMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, down = true))
        assertTrue(lookup.isCancelled)
        verify(exactly = 0) { exo.play() }
    }

    /** The last song has ended and is still loaded in the player while autoplay looks for more. */
    private fun autoplayLookup(): Job {
        coEvery { YtMusicRepository.radio("1", any()) } coAnswers { awaitCancellation() }
        playing("1")
        every { exo.playbackState } returns Player.STATE_ENDED
        listener().onPlaybackStateChanged(Player.STATE_BUFFERING)
        player.startRadio(song("1"), ended = true)
        return field("radioJob").get(player) as Job
    }

    @Test fun pauseKeysStopTheAutoplayLookup() {
        for (key in listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP)) {
            val lookup = autoplayLookup()
            assertTrue(player.handleMediaKey(key, down = true))
            assertTrue(lookup.isCancelled)
            assertFalse(player.state.value.isBuffering)
        }
    }

    @Test fun pauseFromTheSystemControlsStopsTheAutoplayLookup() {
        val lookup = autoplayLookup()
        listener().onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertTrue(lookup.isCancelled)
        assertFalse(player.state.value.isBuffering)
    }

    @Test fun previousDuringTheAutoplayLookupReplaysTheSong() {
        val lookup = autoplayLookup()
        every { exo.currentPosition } returns 180_000L
        player.previous()
        assertTrue(lookup.isCancelled)
        verify { exo.seekTo(0L) }
    }

    @Test fun theSleepTimerTellsTheVideo() {
        // SystemClock reads 0 in unit tests, so this timer has already run out.
        field("sleepTimerEndsAt").set(player, 0L)
        MusicPlayerStore::class.java.getDeclaredMethod("ensureTicker")
            .apply { isAccessible = true }.invoke(player)
        main.scheduler.runCurrent()
        assertEquals(1, player.sleepTimerEnds.value)
    }
}
