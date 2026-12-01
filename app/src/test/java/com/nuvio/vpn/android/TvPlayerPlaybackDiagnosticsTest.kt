@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.vpn.android

import android.app.Application
import android.net.Uri
import androidx.media3.common.ByteBufferDataReader
import androidx.media3.common.NuvioEngineConfig
import java.nio.ByteBuffer
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.nuvio.tv.livetv.data.ForkDns
import com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking
import com.nuvio.vpn.core.ProtectionMode
import com.nuvio.vpn.core.VpnPreferences
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.net.InetAddress
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.*

/** Real TV factory, LoggingDataSource wrapper and Media3 HTTP IO. DNS and verified Full-app
 * state are synthetic; these host cases do not establish a native VPN connection. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvPlayerPlaybackDiagnosticsTest {
    private val profile = "bb6c6284-1068-444a-a239-70090a64771b"
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var playbackDns: Dns

    @Before fun setup() {
        playbackDns = ForkDns.playback
        mockkObject(playbackDns)
        every { playbackDns.lookup(any()) } answers {
            assertEquals("media.fixture.invalid", firstArg<String>())
            listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        }
        VpnPlaybackProtection.initialize(context)
        val worker = field(VpnPlaybackProtection::class.java, "worker").get(null) as ExecutorService
        worker.submit {}.get(2, TimeUnit.SECONDS)
        VpnPlaybackProtection.setActiveUserProfile(1)
        AndroidVpnSettings(context).save(VpnPreferences(ProtectionMode.APP_WIDE, profile))
        VpnPlaybackProtection.settings()
        set(VpnConnectionService::class.java, "running", true)
        set(VpnConnectionService::class.java, "requestedProfile", profile)
        set(VpnConnectionService::class.java, "requestedMode", ProtectionMode.APP_WIDE)
        set(VpnConnectionService::class.java, "current", VpnConnectionService.Snapshot(VpnConnectionService.Phase.CONNECTED, 1, 1))
        VpnPlaybackDiagnostics.INSTANCE.resetConnection()
        assertNull(sample())
        ShadowSystemClock.advanceBy(Duration.ofMillis(1))
    }

    @After fun cleanup() {
        try {
            set(VpnConnectionService::class.java, "running", false)
            VpnPlaybackProtection.settings()
        } finally { unmockkObject(playbackDns) }
    }

    @Test fun ordinaryTvFactoryCountsOneBodyAndPreservesPreparedHeaders() = runBlocking(Dispatchers.IO) {
        MockWebServer().use { server ->
            val bytes = byteArrayOf(0, 1, 2, 3, 127, -1)
            server.enqueue(MockResponse().setHeader("X-Response", "one").setBody(Buffer().write(bytes)))
            val url = server.url("/live/synthetic/7.ts?token=never-log").newBuilder().host("media.fixture.invalid").build()
            // Compare the host LoggingDataSource's response-header behavior rather than
            // assuming it exposes all HttpDataSource methods through DataSource delegation.
            val headers = mapOf("User-Agent" to "synthetic-player", "X-Stream" to "one")
            val baseline = PlayerPlaybackNetworking.createHttpDataSourceFactory(
                defaultHeaders = headers, recordVpnMedia = false,
            ).createDataSource()
            var originalResponseHeaders = emptyMap<String, List<String>>()
            assertContentEquals(bytes, read(baseline, url.toString()) { originalResponseHeaders = baseline.responseHeaders })
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            VpnPlaybackDiagnostics.INSTANCE.resetConnection()
            assertNull(sample())
            ShadowSystemClock.advanceBy(Duration.ofMillis(1))
            server.enqueue(MockResponse().setHeader("X-Response", "one").setBody(Buffer().write(bytes)))
            val source = PlayerPlaybackNetworking.createHttpDataSourceFactory(defaultHeaders = headers).createDataSource()
            assertContentEquals(bytes, read(source, url.toString()) {
                assertEquals(originalResponseHeaders, source.responseHeaders)
            })
            val request = assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            assertEquals("synthetic-player", request.getHeader("User-Agent"))
            assertEquals("one", request.getHeader("X-Stream"))
            assertEquals(2, server.requestCount)
            val line = assertNotNull(nextSample())
            assertTrue(line.contains("media_opens=1"), line)
            assertTrue(line.contains("media_bytes=${bytes.size}"), line)
            assertTrue(line.contains("media_eof=1"), line)
            assertTrue(line.contains("media_sources=0"), line)
            assertTrue(line.contains("media_opening=0"), line)
            assertFalse(line.contains("never-log") || line.contains("fixture.invalid"), line)
        }
    }

    @Test fun explicitNonMediaOptOutStillReadsTheOriginalTransportWithoutMediaCounters() = runBlocking(Dispatchers.IO) {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("synthetic sample"))
            val url = server.url("/sample").newBuilder().host("media.fixture.invalid").build()
            val source = PlayerPlaybackNetworking.createDataSourceFactory(
                context, mapOf("X-Sample" to "one"), recordVpnMedia = false,
            ).createDataSource()
            assertContentEquals("synthetic sample".toByteArray(), read(source, url.toString()))
            assertEquals("one", assertNotNull(server.takeRequest(3, TimeUnit.SECONDS)).getHeader("X-Sample"))
            assertEquals(1, server.requestCount)
            assertNull(nextSample())
        }
    }

    @Test fun zeroCopyTvFactoryPreservesDirectReadsAndCountsEachByteOnce() = runBlocking(Dispatchers.IO) {
        val original = NuvioEngineConfig.get()
        try {
            NuvioEngineConfig.set(NuvioEngineConfig.Builder()
                .setAllocationMode(original.allocationMode)
                .setExtractorScratchSize(original.extractorScratchSize)
                .setDataPipelineMode(NuvioEngineConfig.DataPipelineMode.ZERO_COPY).build())
            MockWebServer().use { server ->
                val expected = byteArrayOf(1, 2, 3, 4)
                server.enqueue(MockResponse().setBody(Buffer().write(expected)))
                val url = server.url("/direct.ts").newBuilder().host("media.fixture.invalid").build()
                val source = PlayerPlaybackNetworking.createHttpDataSourceFactory().createDataSource()
                val output = java.io.ByteArrayOutputStream()
                try {
                    source.open(DataSpec(Uri.parse(url.toString())))
                    val reader = source as ByteBufferDataReader
                    assertTrue(reader.supportsByteBufferRead())
                    val buffer = ByteBuffer.allocateDirect(32)
                    while (true) {
                        buffer.clear()
                        val count = reader.read(buffer, buffer.remaining())
                        if (count < 0) break
                        assertEquals(count, buffer.position())
                        buffer.flip()
                        val bytes = ByteArray(count); buffer.get(bytes); output.write(bytes)
                    }
                } finally { source.close() }
                assertContentEquals(expected, output.toByteArray())
                assertEquals(1, server.requestCount)
                val line = assertNotNull(nextSample())
                assertTrue(line.contains("media_bytes=4"), line)
                assertTrue(line.contains("media_opens=1"), line)
                assertTrue(line.contains("media_sources=0"), line)
                assertTrue(line.contains("media_eof=1"), line)
            }
        } finally { NuvioEngineConfig.set(original) }
    }

    private fun read(source: DataSource, url: String, opened: () -> Unit = {}): ByteArray {
        try {
            source.open(DataSpec(Uri.parse(url)))
            opened()
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32)
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count < 0) break
                if (count > 0) out.write(buffer, 0, count)
            }
            assertEquals(-1, source.read(buffer, 0, buffer.size))
            return out.toByteArray()
        } finally { source.close() }
    }

    private fun nextSample(): String? { ShadowSystemClock.advanceBy(Duration.ofSeconds(10)); return sample() }
    private fun sample(): String? = VpnPlaybackDiagnostics.INSTANCE.sample(100, 10, 1, "APP_WIDE", "wireguard", "CONNECTED", 10_000)
    private fun field(owner: Class<*>, name: String) = owner.getDeclaredField(name).apply { isAccessible = true }
    private fun set(owner: Class<*>, name: String, value: Any?) { field(owner, name).set(null, value) }
}
