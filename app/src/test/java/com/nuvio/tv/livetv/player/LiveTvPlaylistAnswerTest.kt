package com.nuvio.tv.livetv.player

import android.content.Context
import androidx.media3.datasource.DataSpec
import android.net.Uri
import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pause and Rewind Anytime on a ".ts" link the provider answers with an HLS playlist. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class LiveTvPlaylistAnswerTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var recorder: LiveTvTimeshift
    private lateinit var server: MockWebServer

    @Before fun setup() {
        val cache = temporary.newFolder()
        recorder = LiveTvTimeshift(mockk<Context> { every { cacheDir } returns cache })
        mockkObject(LiveDns)
        every { LiveDns.chosen() } returns false
        mockkStatic(VpnHttpClient::class)
        every { VpnHttpClient.openConnection(any<URL>()) } answers { firstArg<URL>().openConnection() as HttpURLConnection }
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path == "/channel.ts") MockResponse().setBody(
                    "#EXTM3U\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:2.0,\npiece0.ts\n#EXTINF:2.0,\npiece1.ts\n")
                else MockResponse().setBody("x".repeat(188))
        }
    }

    @After fun tearDown() {
        recorder.stop()
        val owner = LiveTvTimeshift::class.java.getDeclaredField("scope").apply { isAccessible = true }.get(recorder) as CoroutineScope
        try {
            runBlocking { withTimeout(10_000) { owner.coroutineContext[Job]!!.children.toList().joinAll() } }
        } finally {
            owner.cancel()
            server.shutdown()
            unmockkStatic(VpnHttpClient::class)
            unmockkObject(LiveDns)
        }
    }

    @Test fun `a ts link answered with a playlist is buffered as HLS`() {
        val session = checkNotNull(recorder.start(server.url("/channel.ts").toString(), emptyMap(), 10))

        waitFor { File(session.dir, "index.m3u8").let { it.exists() && it.readText().contains("#EXTINF") } }

        assertEquals(LiveTvTimeshift.Kind.HLS, recorder.session?.kind)
        assertTrue(recorder.isRecording)
    }

    @Test fun `the shared live view ends and the next buffer saves HLS`() {
        val url = server.url("/channel.ts").toString()
        val shared = checkNotNull(recorder.start(url, emptyMap(), 10, fastTs = true))
        val view = checkNotNull(shared.liveTs).createDataSource()
        view.open(DataSpec(Uri.parse("livetv://local/live.ts")))

        waitFor { !recorder.isRecording }
        assertTrue(shared.restartForPlaylist)
        view.close()

        val next = checkNotNull(recorder.start(url, emptyMap(), 10, fastTs = true))
        assertNull(next.liveTs)
        waitFor { File(next.dir, "index.m3u8").let { it.exists() && it.readText().contains("#EXTINF") } }
        assertEquals(LiveTvTimeshift.Kind.HLS, next.kind)
        assertFalse(next.restartForPlaylist)
    }

    private fun waitFor(done: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000L
        while (!done() && System.currentTimeMillis() < until) Thread.sleep(50)
        assertTrue(done())
    }
}
