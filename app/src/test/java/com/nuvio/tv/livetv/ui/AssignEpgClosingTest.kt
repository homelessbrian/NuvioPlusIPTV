package com.nuvio.tv.livetv.ui

import androidx.lifecycle.ViewModelStore
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.model.EpgAssignment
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
import io.mockk.verify
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AssignEpgClosingTest {
    @get:Rule val main = MainDispatcherRule()

    @Test fun `a guide picked just before Live TV closes is still applied`() = runTest {
        val h = Harness()
        val saved = CompletableDeferred<Unit>()
        coEvery { h.prefs.setEpgOverride(any(), any()) } coAnswers { saved.await() }
        try {
            h.viewModel.setChannelEpg(h.channel, "guide", "station")
            runCurrent()
            h.store.clear()
            runCurrent()
            verify(exactly = 0) { h.repository.applyEpgChanges(any()) }
            saved.complete(Unit)
            runCurrent()
            verify(exactly = 1) { h.repository.applyEpgChanges(mapOf(h.channel.key to EpgAssignment("guide", "station"))) }
        } finally { h.store.clear() }
    }

    private fun TestScope.until(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        do { runCurrent(); if (condition()) return; Thread.sleep(1) } while (System.nanoTime() < end)
        fail("IO work did not complete")
    }

    private class Harness {
        val store = ViewModelStore()
        val channel = LiveChannel("a", "p", "Playlist", "Channel", null, null, null, "g", "Group", 1, "https://example.invalid/live.ts")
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
            every { playback.playingChannel } returns channel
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
                mockk(relaxed = true), layout, mockk(relaxed = true), recorder, scheduler, mockk(relaxed = true), sports, mockk(relaxed = true), mockk(relaxed = true))
            store.put("recording", viewModel)
        }
    }
}
