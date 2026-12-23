package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingKeepLastSchedulerTest {
    @get:Rule val files = TemporaryFolder()

    private val channel = LiveChannel(
        "sports", "playlist", "Playlist", "Sports Channel", null, null, null,
        "sports-group", "Sports", 1, "https://example.invalid/sports.ts"
    )
    private val recordings = MutableStateFlow<List<LiveTvRecording>>(emptyList())
    private val recorder = mockk<LiveTvRecorder>(relaxUnitFun = true)
    private lateinit var scheduler: LiveTvRecordingScheduler
    private lateinit var schedulerScope: CoroutineScope

    @Before fun createScheduler() {
        val context = mockk<Context> {
            every { filesDir } returns files.root
            every { getString(any(), *anyVararg()) } returns "Recording status"
            every { getString(any()) } returns "Recording status"
            every { getSystemService(Context.ALARM_SERVICE) } returns null
        }
        val repository = mockk<LiveTvRepository>()
        every { repository.channels } returns MutableStateFlow(listOf(channel))
        coEvery { repository.upcomingListings(any(), 7) } returns emptyList()
        every { recorder.recordings } returns recordings
        val prefs = mockk<LiveTvPreferences>()
        coEvery { prefs.currentSettings() } returns LiveTvSettings()
        scheduler = LiveTvRecordingScheduler(context, recorder, repository, prefs)
        val scopeField = LiveTvRecordingScheduler::class.java.getDeclaredField("scope").apply { isAccessible = true }
        schedulerScope = scopeField.get(scheduler) as CoroutineScope
    }

    @After fun closeScheduler() {
        if (::schedulerScope.isInitialized) schedulerScope.cancel()
    }

    @Test fun `a failed episode does not push a good one out of keep last`() = runBlocking {
        scheduler.addKeyword(channel, "Cup Match")
        awaitScheduledWork()
        val series = scheduler.series.value.single().id
        recordings.value = listOf(
            recording("failed", series, startMs = 3_000L).copy(status = RecordingStatus.FAILED),
            recording("new", series, startMs = 2_000L).copy(status = RecordingStatus.DONE),
            recording("old", series, startMs = 1_000L).copy(status = RecordingStatus.DONE),
        )

        scheduler.setKeep(series, 1)
        awaitScheduledWork()

        verify(exactly = 1) { recorder.delete(any()) }
        verify { recorder.delete("old") }
    }

    private fun recording(id: String, seriesId: String, startMs: Long) = LiveTvRecording(
        id = id, channelKey = channel.key, channelName = channel.name, channelLogo = null, title = "Cup Match",
        programStartMs = startMs, startedAtMs = startMs, stopAtMs = startMs + 1, seriesId = seriesId, dir = ""
    )

    private suspend fun awaitScheduledWork() {
        withTimeout(5_000L) { requireNotNull(schedulerScope.coroutineContext[Job]).children.toList().joinAll() }
    }
}
