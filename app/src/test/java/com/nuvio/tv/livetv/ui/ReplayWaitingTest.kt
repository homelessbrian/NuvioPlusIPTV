package com.nuvio.tv.livetv.ui

import androidx.lifecycle.ViewModelStore
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.record.LiveTvRecorder
import com.nuvio.tv.livetv.record.LiveTvRecording
import com.nuvio.tv.livetv.record.LiveTvRecordingScheduler
import com.nuvio.tv.livetv.sports.SportsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ReplayWaitingTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun `a past show that has to wait for the time zone plays once it is known`() = runTest {
        val h = Harness()
        try {
            assertTrue(h.viewModel.playCatchup(h.channel, h.past))
            runCurrent()
            assertTrue(h.viewModel.replayWaiting)
            assertNull(h.viewModel.catchup.value)
            h.zone.complete("UTC")
            runCurrent()
            assertEquals(h.past.title, h.viewModel.catchup.value?.program?.title)
            assertFalse(h.viewModel.replayWaiting)
        } finally { h.store.clear() }
    }

    @Test fun `a channel picked while a past show waits is not replaced by it`() = runTest {
        val h = Harness()
        try {
            h.viewModel.playCatchup(h.channel, h.past)
            runCurrent()
            // The channel already playing: nothing else about the player tells the two apart.
            h.viewModel.preview(h.channel)
            h.zone.complete("UTC")
            runCurrent()
            assertNull(h.viewModel.catchup.value)
        } finally { h.store.clear() }
    }

    @Test fun `a channel another screen starts while a past show waits is not replaced by it`() = runTest {
        val h = Harness()
        try {
            h.viewModel.playCatchup(h.channel, h.past)
            runCurrent()
            h.playingChannel = h.channel.copy(key = "b")
            h.zone.complete("UTC")
            runCurrent()
            assertNull(h.viewModel.catchup.value)
        } finally { h.store.clear() }
    }

    @Test fun `only the channel as it airs counts as playing live`() {
        assertTrue(LivePlaybackState(channelKey = "a").playsLive("a"))
        assertFalse(LivePlaybackState(channelKey = "a").playsLive("b"))
        assertFalse(LivePlaybackState(channelKey = "a", catchupTitle = "Earlier").playsLive("a"))
    }

    private class Harness {
        val store = ViewModelStore()
        val channel = LiveChannel("a", "p", "Playlist", "Channel", null, null, null, "g", "Group", 1, "https://example.invalid/live/user/pass/1.ts",
            catchup = com.nuvio.tv.livetv.model.CatchupInfo("xc", null, 7))
        val past = EpgProgram(System.currentTimeMillis() - 7_200_000L, System.currentTimeMillis() - 3_600_000L, "Earlier")
        val zone = CompletableDeferred<String?>()
        var playingChannel: LiveChannel? = channel
        val messages = mutableListOf<String>()
        val storage = LiveTvRecorder.PreparedStorage("rec1", 1, File("unused-test-recording"), false, true)
        val recording = LiveTvRecording("rec1", channel.key, channel.name, null, "Channel", startedAtMs = 1, stopAtMs = Long.MAX_VALUE, dir = "unused-test-recording")
        val recorder = mockk<LiveTvRecorder>(relaxed = true)
        val playback = mockk<LiveTvPlaybackController>(relaxed = true)
        val repository = mockk<LiveTvRepository>(relaxed = true)
        val settings = MutableStateFlow(LiveTvSettings())
        val programs = MutableStateFlow<Map<String, List<EpgProgram>>>(emptyMap())
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val viewModel: LiveTvViewModel

        init {
            every { prefs.settings } returns settings
            every { prefs.activeProfileId } returns MutableStateFlow(1)
            every { prefs.activeProfileReady } returns MutableStateFlow(true)
            every { prefs.userState } returns MutableStateFlow(LiveUserState())
            every { prefs.pictureShapes } returns MutableStateFlow(emptyMap())
            every { prefs.playlists } returns MutableStateFlow(emptyList())
            coEvery { prefs.currentSettings() } returns LiveTvSettings()
            coEvery { prefs.collapsedPlaylists() } returns emptySet()
            every { repository.status } returns MutableStateFlow(LiveTvStatus())
            every { repository.channels } returns MutableStateFlow(emptyList())
            every { repository.programs } returns programs
            every { repository.guideIsPartial } returns MutableStateFlow(false)
            every { repository.epgSources } returns MutableStateFlow(emptyList())
            every { repository.epgListsLoading } returns MutableStateFlow(false)
            every { repository.guideGeneration } returns MutableStateFlow(0)
            every { repository.autoMatches } returns MutableStateFlow(emptyMap())
            coEvery { repository.learnServerZone(any()) } coAnswers { zone.await() }
            val hooks = mockk<com.nuvio.tv.livetv.player.LiveTvPlayerHooks>(relaxed = true) {
                every { catchupForms } returns java.util.concurrent.ConcurrentHashMap()
            }
            val channels = mockk<LiveTvChannelStore> { every { displayChannels } returns MutableStateFlow(emptyList()) }
            val layout = mockk<LayoutPreferenceDataStore> {
                every { modernSidebarEnabled } returns MutableStateFlow(false)
                every { modernSidebarGlass } returns MutableStateFlow(com.nuvio.tv.domain.model.SidebarGlass.NONE)
            }
            val scheduler = mockk<LiveTvRecordingScheduler>(relaxed = true)
            every { scheduler.schedules } returns MutableStateFlow(emptyList())
            every { scheduler.series } returns MutableStateFlow(emptyList())
            every { playback.state } returns MutableStateFlow(LivePlaybackState(channelKey = channel.key))
            every { playback.sleepAtMs } returns MutableStateFlow(null)
            every { playback.playingChannel } answers { playingChannel }
            every { playback.liveUrlFor(channel) } returns channel.url
            val recordingContext = mockk<android.content.Context>(relaxed = true)
            every { recordingContext.getString(any(), *anyVararg()) } answers {
                // Keep the reported storage error in the result regardless of locale.
                secondArg<Array<out Any>>().joinToString(" ")
            }
            every { recorder.appContext } returns recordingContext
            every { recorder.recordings } returns MutableStateFlow(emptyList())
            every { recorder.activeFor(any()) } returns null
            every { recorder.prepareStorage(any()) } returns storage
            every { recorder.freeBytes() } returns Long.MAX_VALUE
            every { recorder.playlistFile(any()) } returns File("unused-test-recording/index.m3u8")
            every { recorder.start(channel = any(), url = any(), title = any(), episode = any(), description = any(),
                programStartMs = any(), programStopMs = any(), stopAtMs = any(), startDelayMs = any(), preparedStorage = any()) } returns recording
            val sports = mockk<SportsRepository> {
                every { this@mockk.settings } returns MutableStateFlow(com.nuvio.tv.livetv.sports.SportsSettings())
                every { known } returns MutableStateFlow(emptyList())
                every { matches } returns MutableStateFlow(emptyMap())
            }
            viewModel = LiveTvViewModel(repository, prefs, playback, LiveTvSession(repository, prefs), channels, mockk(relaxed = true),
                mockk(relaxed = true), layout, mockk(relaxed = true), recorder, scheduler, mockk(relaxed = true), sports, hooks, mockk(relaxed = true))
            store.put("recording", viewModel)
        }
    }
}
