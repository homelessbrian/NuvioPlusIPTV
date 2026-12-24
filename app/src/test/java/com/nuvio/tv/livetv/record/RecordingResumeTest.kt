package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.CatchupInfo
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.player.LiveHttp
import com.nuvio.tv.livetv.stalker.StalkerGateway
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.verify
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecordingResumeTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var context: Context
    private val now = System.currentTimeMillis()
    private val channel = LiveChannel(
        "news", "playlist", "Playlist", "News Channel", null, null, null,
        "news-group", "News", 1, "https://example.invalid/a.ts"
    )
    private val started = mutableListOf<LiveTvRecorder>()
    private var scheduler: LiveTvRecordingScheduler? = null

    @Before fun setUp() {
        val root = temp.newFolder("recordings")
        context = mockk(relaxed = true)
        every { context.filesDir } returns temp.root
        every { context.applicationContext } returns context
        every { context.getSystemService(Context.ALARM_SERVICE) } returns null
        mockkObject(NetworkFolderStore, RecordingStorage, LiveHttp, LiveTvRecordingService.Companion)
        every { LiveTvRecordingService.start(any(), any()) } just Runs
        every { LiveTvRecordingService.stop(any()) } just Runs
        every { NetworkFolderStore.init(any()) } just Runs
        every { NetworkFolderStore.bindSync(any(), any(), any()) } just Runs
        every { NetworkFolderStore.root(any()) } returns File(temp.root, "network")
        every { NetworkFolderStore.isNetworkDir(any()) } returns false
        every { RecordingStorage.choices(any()) } returns emptyList()
        every { RecordingStorage.resolve(any(), any()) } returns
            RecordingStorage.Choice("", "Device", root, Long.MAX_VALUE, Long.MAX_VALUE)
        mockkConstructor(RecordingFiles::class)
        every { anyConstructed<RecordingFiles>().needsWork(any()) } returns false
        every { anyConstructed<RecordingFiles>().track(any()) } just Runs
        every { anyConstructed<RecordingFiles>().untrack(any()) } just Runs
        every { anyConstructed<RecordingFiles>().hasNetworkWork() } returns false
        // A provider that keeps sending.
        every { LiveHttp.open(any(), any(), any(), any()) } answers {
            mockk<HttpURLConnection>(relaxed = true) {
                every { responseCode } returns 200
                every { inputStream } returns object : InputStream() {
                    override fun read(): Int = 0
                    override fun read(b: ByteArray, off: Int, len: Int): Int { Thread.sleep(20); return 1 }
                }
            }
        }
    }

    @After fun tearDown() {
        started.forEach { r -> r.recordings.value.forEach { r.stop(it.id) } }
        scheduler?.let { schedulerScope(it).cancel() }
        Thread.sleep(200)
        unmockkConstructor(RecordingFiles::class)
        unmockkObject(NetworkFolderStore, RecordingStorage, LiveHttp, LiveTvRecordingService.Companion)
    }

    @Test fun `a recording still running when the app closed is found once after a restart`() {
        val first = recorder()
        val rec = first.start(channel, channel.url, "Evening News", null, null, now, now + 600_000L, now + 900_000L)

        // The same app still running: nothing was cut off.
        assertTrue(first.takeInterrupted().isEmpty())
        // A new one, as after a restart.
        val after = recorder()
        val cut = after.takeInterrupted().single()

        assertEquals(rec.id, cut.recording.id)
        assertEquals(now + 900_000L, cut.recording.stopAtMs)
        assertEquals(channel.url, cut.channel.url)
        assertTrue(after.takeInterrupted().isEmpty())
    }

    @Test fun `a recording stopped or deleted by hand is not carried on`() {
        val first = recorder()
        val stopped = first.start(channel, channel.url, "Evening News", null, null, now, now + 600_000L, now + 900_000L)
        first.stop(stopped.id)
        val other = first.start(channel.copy(key = "sport"), channel.url, "Match", null, null, now, now + 600_000L, now + 900_000L)
        first.delete(other.id)

        assertTrue(recorder().takeInterrupted().isEmpty())
    }

    @Test fun `a live recording still in its time carries on`() {
        val mocked = mockk<LiveTvRecorder>(relaxed = true)
        every { mocked.takeInterrupted() } returns listOf(
            InterruptedRecording(recording("now", stopAtMs = now + 900_000L), ChannelSnapshot.of(channel)),
            InterruptedRecording(recording("over", stopAtMs = now - 1_000L), ChannelSnapshot.of(channel)),
        )

        runBlocking { scheduler(mocked).resumeInterrupted() }

        verify(exactly = 1) {
            mocked.start(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
        verify {
            mocked.start(any(), channel.url, "Evening News", null, null, now - 60_000L, now + 600_000L, now + 900_000L,
                any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test fun `a catch-up save that was cut off is set to download again`() {
        val show = RecordingSchedule(
            id = "s1",
            channel = ChannelSnapshot.of(channel.copy(url = "http://example.invalid/live/user/pass/1.ts", catchup = CatchupInfo("xc", null, 3, 0.0))),
            title = "Evening News", episode = null, description = "About it.",
            startMs = now - 7_200_000L, stopMs = now - 3_600_000L, useCatchup = true
        )
        val mocked = mockk<LiveTvRecorder>(relaxed = true)
        every { mocked.takeInterrupted() } returns listOf(
            InterruptedRecording(
                recording("cut", stopAtMs = now).copy(fromCatchup = true),
                show.channel, show.toJson().toString()
            )
        )
        // Another save from this provider is going on, so this one stays queued.
        every { mocked.catchupBusy(any()) } returns true
        val s = scheduler(mocked)

        runBlocking { s.resumeInterrupted() }

        val again = s.schedules.value.single()
        assertEquals(show.startMs, again.startMs)
        assertEquals(1, again.attempts)
    }

    @Test fun `two parts of one airing count as one for keep last`() {
        val mocked = mockk<LiveTvRecorder>(relaxed = true)
        val s = scheduler(mocked)
        runBlocking { s.addKeyword(channel, "News") }
        awaitScheduledWork(s)
        val series = s.series.value.single().id
        every { mocked.recordings } returns MutableStateFlow(
            listOf(
                recording("second part", stopAtMs = now).copy(status = RecordingStatus.DONE, seriesId = series),
                recording("first part", stopAtMs = now).copy(status = RecordingStatus.DONE, seriesId = series),
            )
        )

        s.setKeep(series, 1)
        awaitScheduledWork(s)

        verify(exactly = 0) { mocked.delete(any()) }
    }

    private fun prefs(): LiveTvPreferences {
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val settings = LiveTvSettings(detectCommercials = false)
        every { prefs.settings } returns MutableStateFlow(settings)
        coEvery { prefs.currentSettings() } returns settings
        return prefs
    }

    private fun recorder() = LiveTvRecorder(context, prefs(), mockk<StalkerGateway>(relaxed = true)).also { started += it }

    private fun scheduler(recorder: LiveTvRecorder): LiveTvRecordingScheduler {
        val repository = mockk<LiveTvRepository>(relaxed = true)
        every { repository.channels } returns MutableStateFlow(emptyList())
        coEvery { repository.upcomingListings(any(), 7) } returns emptyList()
        return LiveTvRecordingScheduler(context, recorder, repository, prefs()).also { scheduler = it }
    }

    private fun recording(id: String, stopAtMs: Long) = LiveTvRecording(
        id = id, channelKey = channel.key, channelName = channel.name, channelLogo = null, title = "Evening News",
        programStartMs = now - 60_000L, programStopMs = now + 600_000L, startedAtMs = now - 60_000L,
        stopAtMs = stopAtMs, dir = ""
    )

    private fun schedulerScope(s: LiveTvRecordingScheduler) =
        LiveTvRecordingScheduler::class.java.getDeclaredField("scope").apply { isAccessible = true }.get(s) as CoroutineScope

    private fun awaitScheduledWork(s: LiveTvRecordingScheduler) = runBlocking {
        withTimeout(10_000L) {
            val job = requireNotNull(schedulerScope(s).coroutineContext[Job])
            while (job.children.toList().isNotEmpty()) job.children.toList().joinAll()
        }
    }
}
