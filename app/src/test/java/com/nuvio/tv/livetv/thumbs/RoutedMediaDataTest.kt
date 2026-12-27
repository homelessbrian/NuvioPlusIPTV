package com.nuvio.tv.livetv.thumbs

import com.nuvio.vpn.android.useVpnModeForTest
import com.nuvio.vpn.core.ProtectionMode
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import kotlin.concurrent.thread

/** What Android's frame reader is given in the VPN's HTTP modes. A local server is read directly. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RoutedMediaDataTest {

    private val server = MockWebServer()
    private val film = ByteArray(1_000_000) { (it % 251).toByte() }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val from = request.getHeader("Range")!!.removePrefix("bytes=").removeSuffix("-").toInt()
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $from-${film.size - 1}/${film.size}")
                    .setBody(Buffer().write(film, from, film.size - from))
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun tearDown() {
        server.shutdown()
        useVpnModeForTest(ProtectionMode.OFF)
    }

    @Test
    fun readsAnyPartOfTheFilm() {
        useVpnModeForTest(ProtectionMode.HTTP_HTTPS)
        // As on a device, off the main thread, where playback requests are refused.
        var failure: Throwable? = null
        var finished = false
        thread {
            failure = runCatching {
                val data = RoutedMediaData(server.url("/film.mp4").toString(), mapOf("User-Agent" to "test"))
                assertEquals(film.size.toLong(), data.size)
                for (position in listOf(0, 100, 50_000, 900_000, 10)) {
                    assertArrayEquals("at $position", film.copyOfRange(position, position + 64), read(data, position, 64))
                }
                assertEquals(-1, data.readAt(film.size.toLong(), ByteArray(8), 0, 8))
                data.close()
            }.exceptionOrNull()
            finished = true
        }.join(30_000)

        failure?.let { throw it }
        assertTrue("the reads did not finish", finished)
    }

    private fun read(data: RoutedMediaData, position: Int, size: Int): ByteArray {
        val out = ByteArray(size)
        var done = 0
        while (done < size) done += data.readAt((position + done).toLong(), out, done, size - done).also { check(it > 0) }
        return out
    }
}
