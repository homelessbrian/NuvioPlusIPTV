package com.nuvio.tv.core.streams

import com.nuvio.tv.data.trailer.InAppYouTubeExtractor
import com.nuvio.tv.domain.model.Stream
import com.nuvio.vpn.android.useVpnModeForTest
import com.nuvio.vpn.core.ProtectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress

/**
 * The local server stands for "the normal connection": it is set as the ordinary proxy, so it
 * sees every lookup request that does not go to the VPN, and turns each one away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class YouTubeStreamVpnRouteTest {

    private val normalConnection = MockWebServer()
    private val properties = listOf("https.proxyHost", "https.proxyPort", "http.nonProxyHosts")
    private val saved = properties.associateWith { System.getProperty(it) }

    @Before
    fun setUp() {
        normalConnection.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(503)
        }
        normalConnection.start(InetAddress.getByName("127.0.0.1"), 0)
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", normalConnection.port.toString())
        System.setProperty("http.nonProxyHosts", "")
    }

    @After
    fun tearDown() {
        saved.forEach { (name, value) ->
            if (value == null) System.clearProperty(name) else System.setProperty(name, value)
        }
        useVpnModeForTest(ProtectionMode.OFF)
        normalConnection.shutdown()
    }

    private fun resolve(playedInApp: Boolean) = runBlocking(Dispatchers.IO) {
        YouTubeStreamResolver(InAppYouTubeExtractor { _, _, _, _ -> true })
            .resolve(youTubeStream(), playedInApp)
    }

    private fun youTubeStream() = Stream(
        name = "Trailer", title = null, description = null, url = null, ytId = "dQw4w9WgXcQ",
        infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null,
        addonName = "Addon", addonLogo = null
    )

    @Test
    fun `the lookup takes the normal connection with the VPN off`() {
        useVpnModeForTest(ProtectionMode.OFF)

        resolve(playedInApp = true)

        assertNotEquals(0, normalConnection.requestCount)
    }

    @Test
    fun `the lookup stays with playback in HTTP and HTTPS mode`() {
        useVpnModeForTest(ProtectionMode.HTTP_HTTPS)

        resolve(playedInApp = true)

        assertEquals(0, normalConnection.requestCount)
    }

    @Test
    fun `a link for another player is looked up on the normal connection`() {
        useVpnModeForTest(ProtectionMode.HTTP_HTTPS)

        resolve(playedInApp = false)

        assertNotEquals(0, normalConnection.requestCount)
    }
}
