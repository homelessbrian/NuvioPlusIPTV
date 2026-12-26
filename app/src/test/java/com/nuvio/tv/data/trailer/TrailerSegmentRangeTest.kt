package com.nuvio.tv.data.trailer

import android.net.Uri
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
import kotlin.concurrent.thread

/**
 * YouTube's "range" address parameter is for whole video files. A streamed trailer's pieces carry
 * their settings in the path, and YouTube answers 400 when a parameter is added to one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrailerSegmentRangeTest {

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

    /** The address the server is asked for when [url] is opened. */
    private fun asked(url: String): String {
        server.enqueue(MockResponse().setBody("data"))
        var failure: Throwable? = null
        // Playback requests are refused on the main thread, where tests run.
        thread {
            failure = runCatching {
                val source = YoutubeChunkedDataSourceFactory().createDataSource()
                source.open(DataSpec(Uri.parse(url)))
                source.close()
            }.exceptionOrNull()
        }.join(30_000)
        failure?.let { throw it }
        return server.takeRequest().requestLine.split(" ")[1]
    }

    @Test
    fun aStreamedPieceIsAskedForAsItIs() {
        val piece = "http://rr1.googlevideo.com/videoplayback/id/a/itag/95/file/seg.ts"
        assertEquals(piece, asked(piece))
    }

    @Test
    fun aWholeFileIsStillAskedForInChunks() {
        val file = "http://rr1.googlevideo.com/videoplayback?itag=18"
        assertEquals("$file&range=0-10485759", asked(file))
    }
}
