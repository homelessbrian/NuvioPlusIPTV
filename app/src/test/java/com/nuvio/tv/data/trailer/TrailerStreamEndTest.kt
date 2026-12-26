package com.nuvio.tv.data.trailer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress

/** A streamed trailer's playlist is read to its end, and then asked for more once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrailerStreamEndTest {

    private val server = MockWebServer()
    private val properties = listOf("http.proxyHost", "http.proxyPort", "http.nonProxyHosts")
    private val saved = properties.associateWith { System.getProperty(it) }

    @Before
    fun setUp() {
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        // The made-up googlevideo host is reached through the local server.
        System.setProperty("http.proxyHost", "127.0.0.1")
        System.setProperty("http.proxyPort", server.port.toString())
        System.setProperty("http.nonProxyHosts", "")
    }

    @After
    fun tearDown() {
        saved.forEach { (name, value) ->
            if (value == null) System.clearProperty(name) else System.setProperty(name, value)
        }
        server.shutdown()
    }

    @Test
    fun askingAgainAfterTheEndSaysEndedAgain() {
        val playlist = "#EXTM3U\n#EXT-X-ENDLIST\n"
        // Sent in pieces with no length given, as playlists are: the source can't tell the end by
        // counting, and asks the connection.
        server.enqueue(MockResponse().setChunkedBody(playlist, 8))
        val source = YoutubeChunkedDataSourceFactory().createDataSource()
        source.open(DataSpec(Uri.parse("http://manifest.googlevideo.com/index.m3u8")))

        val buffer = ByteArray(1024)
        var total = 0
        while (true) {
            val read = source.read(buffer, 0, buffer.size)
            if (read == C.RESULT_END_OF_INPUT) break
            total += read
        }

        assertEquals(playlist.length, total)
        assertEquals(C.RESULT_END_OF_INPUT, source.read(buffer, 0, buffer.size))
        source.close()
    }
}
