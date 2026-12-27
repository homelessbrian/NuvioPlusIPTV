package com.nuvio.tv.core.player

import com.nuvio.vpn.android.useVpnModeForTest
import com.nuvio.vpn.core.ProtectionMode
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy

/** The subtitle file hash reads the film's start and end: only the way the VPN mode allows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SubtitleHashVpnRouteTest {

    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.method == "HEAD") MockResponse().setHeader("Content-Length", "200000")
                else MockResponse().setResponseCode(206).setBody(Buffer().write(ByteArray(65536)))
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun tearDown() {
        server.shutdown()
        useVpnModeForTest(ProtectionMode.OFF)
    }

    /** Stands in for the network outside the VPN: the film's made-up host is reached through it. */
    private fun outside() = OkHttpClient.Builder()
        .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", server.port)))
        .build()

    private fun hash() = runBlocking {
        OpenSubtitlesHasher.compute("http://film.example/film.mp4", emptyMap(), outside())
    }

    @Test
    fun withTheVpnOffTheFilmIsRead() {
        useVpnModeForTest(ProtectionMode.OFF)

        assertEquals(200_000L, hash()?.fileSize)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun inAnHttpModeNothingIsAskedOutsideTheVpn() {
        for (mode in listOf(ProtectionMode.HTTP_ONLY, ProtectionMode.HTTP_HTTPS)) {
            useVpnModeForTest(mode)

            hash()

            assertEquals(mode.name, 0, server.requestCount)
        }
    }
}
