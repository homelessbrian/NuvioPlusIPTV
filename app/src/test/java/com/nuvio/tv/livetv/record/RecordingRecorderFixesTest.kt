package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.player.LiveHttp
import com.nuvio.tv.livetv.stalker.StalkerGateway
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.Runs
import io.mockk.just
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The real recorder, with the provider and the storage around it substituted. */
class RecordingRecorderFixesTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var root: File

    @Before fun setUp() {
        root = temp.newFolder("recordings")
        context = mockk(relaxed = true)
        every { context.filesDir } returns temp.root
        every { context.applicationContext } returns context
        mockkObject(NetworkFolderStore, RecordingStorage, LiveHttp, LiveTvRecordingService.Companion)
        // Unit tests have no real Intent to start the service with.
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
    }

    @After fun tearDown() {
        unmockkConstructor(RecordingFiles::class)
        unmockkObject(NetworkFolderStore, RecordingStorage, LiveHttp, LiveTvRecordingService.Companion)
    }

    @Test fun `deleting a recording while it records leaves nothing behind`() {
        val reading = CountDownLatch(1)
        // A provider that keeps sending.
        val stream = object : InputStream() {
            override fun read(): Int = 0
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                reading.countDown()
                Thread.sleep(20)
                return 1
            }
        }
        every { LiveHttp.open(any(), any(), any(), any()) } returns connection("https://example.invalid/a.ts", stream)
        val recorder = recorder()
        val rec = start(recorder, "https://example.invalid/a.ts", stopInMs = 60_000L)
        assertTrue(reading.await(5, TimeUnit.SECONDS))

        recorder.delete(rec.id)
        // Past the check a stop makes after 4 s.
        Thread.sleep(6_000)

        assertTrue(recorder.recordings.value.toString(), recorder.recordings.value.isEmpty())
        assertFalse(File(rec.dir, "info.json").exists())
    }

    @Test fun `a live HLS recording waits for a channel that does not answer at first`() {
        val asked = AtomicInteger()
        val list = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2.0,\npiece0.ts\n"
        every { LiveHttp.fetch(any(), any(), any()) } answers {
            if (asked.getAndIncrement() == 0) throw java.io.IOException("Failed to connect")
            list to "https://example.invalid/live.m3u8"
        }
        every { LiveHttp.open(any(), any(), any(), any()) } answers {
            val address = firstArg<String>()
            val body = if (address.endsWith(".m3u8")) list.toByteArray() else ByteArray(188)
            connection(address, ByteArrayInputStream(body))
        }
        val recorder = recorder()

        val rec = start(recorder, "https://example.invalid/live.m3u8", stopInMs = 9_000L)
        val ended = System.currentTimeMillis() + 20_000L
        while (recorder.recordings.value.single().isRecording && System.currentTimeMillis() < ended) Thread.sleep(100)

        val done = recorder.recordings.value.single()
        assertEquals(done.problem, RecordingStatus.DONE, done.status)
        assertTrue(File(rec.dir, "index.m3u8").readText().contains("#EXTINF"))
    }

    @Test fun `an idle check while the service is being started does not stop it again`() {
        every { LiveHttp.open(any(), any(), any(), any()) } returns
            connection("https://example.invalid/a.ts", ByteArrayInputStream(ByteArray(188)))
        val recorder = recorder()
        var stops = 0
        var stoppedDuringStart = -1
        every { LiveTvRecordingService.stop(any()) } answers { stops++ }
        every { LiveTvRecordingService.start(any(), any()) } answers {
            val before = stops
            recorder.stopServiceIfIdle()
            stoppedDuringStart = stops - before
        }

        val rec = start(recorder, "https://example.invalid/a.ts", stopInMs = 60_000L)

        assertEquals(0, stoppedDuringStart)
        recorder.stop(rec.id)
    }

    @Test fun `a start that fails for want of a folder lets the recording service go`() {
        every { RecordingStorage.resolve(any(), any()) } throws java.io.IOException("The folder can't be made")
        var stops = 0
        every { LiveTvRecordingService.stop(any()) } answers { stops++ }
        val recorder = recorder()

        val rec = start(recorder, "https://example.invalid/a.ts", stopInMs = 60_000L)

        assertEquals(RecordingStatus.FAILED, rec.status)
        assertTrue("the service was left running", stops > 0)
    }

    @Test fun `a recording stopped before it begins does not hold up later optimizing`() {
        every { LiveHttp.open(any(), any(), any(), any()) } returns
            connection("https://example.invalid/a.ts", ByteArrayInputStream(ByteArray(188)))
        val recorder = recorder()
        val channel = LiveChannel(
            "news", "playlist", "Playlist", "News Channel", null, null, null,
            "news-group", "News", 1, "https://example.invalid/a.ts"
        )
        val now = System.currentTimeMillis()
        val rec = recorder.start(channel, channel.url, "News", null, null, now, now + 60_000L, now + 60_000L, startDelayMs = 3_000L)

        recorder.stop(rec.id)
        // Past the check a stop makes after 4 s.
        Thread.sleep(6_000)

        assertFalse(recorder.recordings.value.any { it.isRecording })
        val forced = LiveTvRecorder::class.java.getDeclaredField("forced").apply { isAccessible = true }.get(recorder) as Set<*>
        assertTrue(forced.toString(), forced.isEmpty())
    }

    private fun recorder(): LiveTvRecorder {
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val settings = LiveTvSettings(detectCommercials = false)
        every { prefs.settings } returns MutableStateFlow(settings)
        coEvery { prefs.currentSettings() } returns settings
        return LiveTvRecorder(context, prefs, mockk<StalkerGateway>(relaxed = true))
    }

    private fun start(recorder: LiveTvRecorder, url: String, stopInMs: Long): LiveTvRecording {
        val channel = LiveChannel(
            "news", "playlist", "Playlist", "News Channel", null, null, null,
            "news-group", "News", 1, url
        )
        val now = System.currentTimeMillis()
        return recorder.start(channel, url, "News", null, null, now, now + stopInMs, now + stopInMs)
    }

    private fun connection(address: String, body: InputStream) = mockk<HttpURLConnection>(relaxed = true) {
        every { responseCode } returns 200
        every { inputStream } returns body
        every { url } returns URL(address)
        every { contentLengthLong } returns -1L
    }
}
