package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingSchedulerFixesTest {
    @get:Rule val files = TemporaryFolder()

    private val channel = LiveChannel(
        "news", "playlist", "Playlist", "News Channel", null, null, null,
        "news-group", "News", 1, "https://example.invalid/news.ts"
    )
    private val now = System.currentTimeMillis()
    private val recordings = MutableStateFlow<List<LiveTvRecording>>(emptyList())
    private val recorder = mockk<LiveTvRecorder>(relaxUnitFun = true)
    private val repository = mockk<LiveTvRepository>()
    private lateinit var scheduler: LiveTvRecordingScheduler
    private lateinit var schedulerScope: CoroutineScope

    @Before fun createScheduler() {
        val context = mockk<Context> {
            every { filesDir } returns files.root
            every { getString(any(), *anyVararg()) } returns "Recording status"
            every { getString(any()) } returns "Recording status"
            every { getString(R.string.iptv_rec_recording_on_channel, *anyVararg()) } returns "Recording on channel"
            every { getSystemService(Context.ALARM_SERVICE) } returns null
        }
        every { repository.channels } returns MutableStateFlow(listOf(channel))
        coEvery { repository.upcomingListings(any(), 7) } returns emptyList()
        coEvery { repository.recordingProgramDetails(any(), any()) } returns null
        every { recorder.recordings } returns recordings
        every { recorder.activeFor(any()) } returns null
        val prefs = mockk<LiveTvPreferences>()
        coEvery { prefs.currentSettings() } returns LiveTvSettings()
        scheduler = LiveTvRecordingScheduler(context, recorder, repository, prefs)
        val scopeField = LiveTvRecordingScheduler::class.java.getDeclaredField("scope").apply { isAccessible = true }
        schedulerScope = scopeField.get(scheduler) as CoroutineScope
    }

    @After fun closeScheduler() {
        if (::schedulerScope.isInitialized) schedulerScope.cancel()
    }

    @Test fun `a show picked while the one before is still recording is kept and started later`() {
        val earlier = recording(programStartMs = now - 3_600_000L, stopAtMs = now + 300_000L)
        every { recorder.activeFor(any()) } returns earlier
        startReturns(earlier)
        val program = EpgProgram(startMs = now - 60_000L, stopMs = now + 3_600_000L, title = "Late News")

        scheduler.add(channel, program)
        awaitScheduledWork()

        val waiting = scheduler.schedules.value.single()
        assertEquals(program.startMs, waiting.startMs)
        assertEquals(earlier.stopAtMs, waiting.nextTryMs)
    }

    @Test fun `an earlier show in its extra time ends it for the next show`() {
        val earlier = recording(programStartMs = now - 3_600_000L, stopAtMs = now + 240_000L, programStopMs = now - 60_000L)
        every { recorder.activeFor(any()) } returns earlier
        startReturns(earlier)
        val before = System.currentTimeMillis()

        scheduler.add(channel, EpgProgram(startMs = now - 60_000L, stopMs = now + 3_600_000L, title = "Late News"))
        awaitScheduledWork()

        val ends = slot<Long>()
        verify(exactly = 1) { recorder.extend("rec1", capture(ends)) }
        val after = System.currentTimeMillis()
        assertTrue(ends.captured in before..after)
        // The retry is counted from a moment later, which can be the next millisecond.
        assertTrue(scheduler.schedules.value.single().nextTryMs in ends.captured + 5_000L..after + 5_000L)
    }

    @Test fun `the next show starts as the earlier one ends, not at the retry`() {
        val earlier = recording(programStartMs = now - 3_600_000L, stopAtMs = now + 240_000L, programStopMs = now - 60_000L)
        val program = EpgProgram(startMs = now - 60_000L, stopMs = now + 3_600_000L, title = "Late News")
        recordings.value = listOf(earlier)
        every { recorder.activeFor(any()) } returns earlier
        startReturns(earlier)

        scheduler.add(channel, program)
        runBlocking { withTimeout(10_000L) { while ((scheduler.schedules.value.singleOrNull()?.nextTryMs ?: 0L) == 0L) delay(20) } }

        // The earlier one has closed: the channel is free.
        every { recorder.activeFor(any()) } returns null
        startReturns(recording(programStartMs = program.startMs, stopAtMs = program.stopMs).copy(id = "rec2"))
        val ended = System.currentTimeMillis()
        recordings.value = emptyList()
        awaitScheduledWork()

        assertTrue(scheduler.schedules.value.isEmpty())
        assertTrue(System.currentTimeMillis() - ended < 4_000L)
    }

    @Test fun `an earlier show still on keeps all of itself`() {
        val earlier = recording(programStartMs = now - 3_600_000L, stopAtMs = now + 360_000L, programStopMs = now + 60_000L)
        every { recorder.activeFor(any()) } returns earlier
        startReturns(earlier)

        scheduler.add(channel, EpgProgram(startMs = now + 60_000L, stopMs = now + 3_600_000L, title = "Late News"))
        awaitScheduledWork()

        verify(exactly = 1) { recorder.extend("rec1", now + 60_000L) }
        assertEquals(now + 65_000L, scheduler.schedules.value.single().nextTryMs)
    }

    @Test fun `an earlier show keeps the extra time the next one does not need`() {
        val earlier = recording(programStartMs = now - 3_600_000L, stopAtMs = now + 200_000L, programStopMs = now - 100_000L)
        every { recorder.activeFor(any()) } returns earlier
        startReturns(earlier)

        scheduler.add(channel, EpgProgram(startMs = now + 90_000L, stopMs = now + 3_600_000L, title = "Late News"))
        awaitScheduledWork()

        verify(exactly = 1) { recorder.extend("rec1", now + 90_000L) }
    }

    @Test fun `a stop time picked by hand is left alone`() {
        val earlier = recording(programStartMs = now - 3_600_000L, stopAtMs = now + 1_740_000L, programStopMs = now - 60_000L)
        every { recorder.activeFor(any()) } returns earlier
        startReturns(earlier)

        scheduler.add(channel, EpgProgram(startMs = now - 60_000L, stopMs = now + 3_600_000L, title = "Late News"))
        awaitScheduledWork()

        verify(exactly = 0) { recorder.extend(any(), any()) }
        assertEquals(earlier.stopAtMs, scheduler.schedules.value.single().nextTryMs)
    }

    @Test fun `a show that is already being recorded is not set a second time`() {
        val program = EpgProgram(startMs = now - 60_000L, stopMs = now + 3_600_000L, title = "Late News")
        every { recorder.activeFor(any()) } returns recording(programStartMs = program.startMs, stopAtMs = program.stopMs)

        scheduler.add(channel, program)
        awaitScheduledWork()

        assertTrue(scheduler.schedules.value.isEmpty())
    }

    @Test fun `a start that fails is not announced as recording`() {
        val failed = recording(programStartMs = now + 30_000L, stopAtMs = now + 3_600_000L)
            .copy(status = RecordingStatus.FAILED)
        startReturns(failed)
        LiveTvNotice.show("Not enough space")

        // Starts within its early minutes, so it fires as soon as it is saved.
        scheduler.add(channel, EpgProgram(startMs = now + 30_000L, stopMs = now + 3_600_000L, title = "Late News"))
        awaitScheduledWork()

        assertNotEquals("Recording on channel", LiveTvNotice.current.value?.text)
        coVerifyOrder {
            recorder.awaitSettings()
            recorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test fun `a series episode the guide moves is recorded at its new time only`() {
        val old = EpgProgram(startMs = now + 3_600_000L, stopMs = now + 5_400_000L, title = "The Show", episode = "S1 E1")
        coEvery { repository.upcomingListings(any(), 7) } returns listOf(old)
        scheduler.addSeries(channel, old)
        awaitScheduledWork()
        val series = scheduler.series.value.single().id
        assertEquals(old.startMs, scheduler.schedules.value.single().startMs)

        val special = EpgProgram(startMs = now + 3_000_000L, stopMs = now + 7_200_000L, title = "Special Report")
        val moved = old.copy(startMs = now + 7_200_000L, stopMs = now + 9_000_000L)
        coEvery { repository.upcomingListings(any(), 7) } returns listOf(special, moved)
        scheduler.setNewOnly(series, false)
        awaitScheduledWork()

        assertEquals(listOf(moved.startMs), scheduler.schedules.value.map { it.startMs })
    }

    private fun startReturns(result: LiveTvRecording) {
        every {
            recorder.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns result
    }

    private fun recording(programStartMs: Long, stopAtMs: Long, programStopMs: Long = 0L) = LiveTvRecording(
        id = "rec1", channelKey = channel.key, channelName = channel.name, channelLogo = null, title = "Evening News",
        programStartMs = programStartMs, programStopMs = programStopMs, startedAtMs = now - 1_000L, stopAtMs = stopAtMs, dir = ""
    )

    /** Waits for the scheduler's queued work, including work that work itself queues. */
    private fun awaitScheduledWork() = runBlocking {
        withTimeout(10_000L) {
            val job = requireNotNull(schedulerScope.coroutineContext[Job])
            while (true) {
                val running = job.children.toList()
                if (running.isEmpty()) break
                running.joinAll()
            }
        }
    }
}
