package com.nuvio.tv.livetv.record

import android.content.Context
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.player.LiveDns
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The real recorder and real HTTP against a provider that answers ".ts" with what it likes. */
class RecordingPlaylistAnswerTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var root: File
    private lateinit var server: MockWebServer
    private var list = ""
    private var stream = ByteArray(0)

    @Before fun setUp() {
        root = temp.newFolder("recordings")
        context = mockk(relaxed = true)
        every { context.filesDir } returns temp.root
        every { context.applicationContext } returns context
        mockkObject(NetworkFolderStore, RecordingStorage, LiveDns, LiveTvRecordingService.Companion)
        every { LiveDns.chosen() } returns false
        mockkStatic(VpnHttpClient::class)
        every { VpnHttpClient.openConnection(any<URL>()) } answers { firstArg<URL>().openConnection() as HttpURLConnection }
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
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path != "/channel.ts" -> MockResponse().setBody("x".repeat(188))
                list.isNotEmpty() -> MockResponse().setBody(list)
                else -> MockResponse().setBody(Buffer().write(stream))
            }
        }
    }

    @After fun tearDown() {
        server.shutdown()
        unmockkConstructor(RecordingFiles::class)
        unmockkStatic(VpnHttpClient::class)
        unmockkObject(NetworkFolderStore, RecordingStorage, LiveDns, LiveTvRecordingService.Companion)
    }

    private val pieces = "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2.0,\npiece0.ts\n#EXTINF:2.0,\npiece1.ts\n"

    @Test fun `a live recording of a ts link answered with a playlist saves the channel`() {
        list = pieces
        val done = record(finite = false, stopInMs = 8_000L)

        assertEquals(done.problem, RecordingStatus.DONE, done.status)
        assertTrue(File(done.dir, "index.m3u8").readText().contains("#EXTINF"))
        assertTrue(done.sizeBytes > 0)
    }

    @Test fun `a catch-up download answered with a playlist saves the show`() {
        list = "$pieces#EXT-X-ENDLIST\n"
        val done = record(finite = true, stopInMs = 30_000L)

        assertEquals(done.problem, RecordingStatus.DONE, done.status)
        assertEquals(2, File(done.dir, "index.m3u8").readText().split("#EXTINF").size - 1)
    }

    @Test fun `a real TS answer is saved from the one request`() {
        stream = packets()
        val done = record(finite = true, stopInMs = 30_000L)

        assertEquals(done.problem, RecordingStatus.DONE, done.status)
        assertTrue(File(done.dir, "index.m3u8").readText().contains("#EXTINF"))
        assertEquals(1, server.requestCount)
    }

    private fun record(finite: Boolean, stopInMs: Long): LiveTvRecording {
        val prefs = mockk<LiveTvPreferences>(relaxed = true)
        val settings = LiveTvSettings(detectCommercials = false)
        every { prefs.settings } returns MutableStateFlow(settings)
        coEvery { prefs.currentSettings() } returns settings
        val recorder = LiveTvRecorder(context, prefs, mockk<StalkerGateway>(relaxed = true))
        val url = server.url("/channel.ts").toString()
        val channel = LiveChannel(
            "news", "playlist", "Playlist", "News Channel", null, null, null,
            "news-group", "News", 1, url
        )
        val now = System.currentTimeMillis()
        recorder.start(channel, url, "News", null, null, now, now + stopInMs, now + stopInMs, finite = finite)
        val ended = now + 25_000L
        while (recorder.recordings.value.single().isRecording && System.currentTimeMillis() < ended) Thread.sleep(100)
        return recorder.recordings.value.single()
    }

    /** Tables and two clock stamps two seconds apart: the least that makes a piece. */
    private fun packets(): ByteArray {
        fun packet(pid: Int, start: Boolean = false) = ByteArray(188) { 0xff.toByte() }.also {
            it[0] = 0x47; it[1] = ((pid shr 8) or if (start) 0x40 else 0).toByte(); it[2] = pid.toByte(); it[3] = 0x10
        }
        val pat = packet(0, true).also {
            it[4] = 0; it[5] = 0; it[6] = 0xb0.toByte(); it[7] = 13
            it[13] = 0; it[14] = 1; it[15] = 0xe0.toByte(); it[16] = 100
        }
        val pmt = packet(100, true).also { it[4] = 0; it[5] = 2; it[13] = 0xe1.toByte(); it[14] = 0 }
        fun clock(ticks: Long, clean: Boolean = false) = packet(256).also {
            it[3] = 0x30; it[4] = 7; it[5] = (0x10 or if (clean) 0x40 else 0).toByte()
            it[6] = (ticks shr 25).toByte(); it[7] = (ticks shr 17).toByte(); it[8] = (ticks shr 9).toByte()
            it[9] = (ticks shr 1).toByte(); it[10] = (((ticks and 1) shl 7) or 0x7e).toByte(); it[11] = 0
        }
        return clock(0) + pat + pmt + clock(180_000, clean = true)
    }
}
