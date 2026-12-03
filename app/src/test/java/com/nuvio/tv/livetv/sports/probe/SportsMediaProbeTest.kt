package com.nuvio.tv.livetv.sports.probe

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.nuvio.tv.livetv.multiview.LiveTvMediaSourceBuilder
import com.nuvio.tv.livetv.player.LiveDns
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, manifest = Config.NONE, sdk = [34])
@LooperMode(LooperMode.Mode.PAUSED)
class SportsMediaProbeTest {
    private lateinit var clock: Thread
    @Before fun loopbackTransport() {
        // The probe uses a real HandlerThread. Advance Robolectric's paused device clock,
        // including that worker's delayed polling and timeout messages, at wall-clock speed.
        clock = Thread {
            try {
                while (!Thread.currentThread().isInterrupted) {
                    ShadowSystemClock.advanceBy(Duration.ofMillis(10))
                    Thread.sleep(10)
                }
            } catch (_: InterruptedException) { }
        }.apply { isDaemon = true; start() }
    }
    @After fun restoreTransport() {
        if (::clock.isInitialized) { clock.interrupt(); clock.join(1_000) }
    }

    @Test fun `TS checks actual progressing video without duration probe opens`() = runBlocking {
        server { server, requests ->
            server.dispatcher = fixtureDispatcher()
            val observed = check(server, "/live.ts", headers = mapOf("Referer" to "https://fixture.invalid/"))
            assertEquals(SportsProbeStatus.WORKING, observed.status)
            assertTrue(observed.width > 0 && observed.height > 0)
            assertEquals(25f, observed.frameRate, 0.05f)
            assertTrue(observed.checkedAtMs > 0)
            assertFalse(observed.playbackVerified)
            assertEquals(1, requests.size)
            assertNull(requests.single().getHeader("Range"))
            assertEquals("https://fixture.invalid/", requests.single().getHeader("Referer"))
        }
    }

    @Test fun `HLS checks one listed segment and reports its actual dimensions`() = runBlocking {
        server { server, requests ->
            server.dispatcher = fixtureDispatcher(liveSegments = true)
            val actual = check(server, "/live.ts")
            val observed = check(server, "/master.m3u8")
            assertEquals(SportsProbeStatus.WORKING, observed.status)
            assertEquals(actual.width, observed.width)
            assertEquals(actual.height, observed.height)
            assertEquals(25f, observed.frameRate, 0.05f)
            assertNotEquals(7680, observed.width)
            assertPaths(server, requests, "/live.ts", "/master.m3u8", "/variant.m3u8", "/segment.ts")
        }
    }

    @Test fun `a short first HLS segment keeps resolution without opening later segments for FPS`() = runBlocking {
        server { server, requests ->
            // Seven pictures remuxed from the full fixture as an independent video-only segment.
            val shortSegment = readFixture("probe-short-video.ts.gz")
            server.dispatcher = fixtureDispatcher(liveSegments = true, firstSegment = shortSegment)
            val observed = check(server, "/master.m3u8")
            assertEquals(observed.toString(), SportsProbeStatus.WORKING, observed.status)
            assertEquals(160, observed.width)
            assertEquals(90, observed.height)
            assertEquals(0f, observed.frameRate, 0f)
            assertPaths(server, requests, "/master.m3u8", "/variant.m3u8", "/segment.ts")
        }
    }

    @Test fun `extensionless live TS avoids tail range probes before its format is known`() = runBlocking {
        server { server, requests ->
            server.dispatcher = fixtureDispatcher()
            val observed = check(server, "/stream/extensionless")
            assertEquals(SportsProbeStatus.WORKING, observed.status)
            assertTrue(observed.width > 0 && observed.height > 0)
            withTimeout(1_000) { while (requests.isEmpty()) delay(10) }
            assertEquals(1, requests.size)
            assertNull(requests.single().getHeader("Range"))
        }
    }

    @Test fun `readable HLS metadata cannot make missing segments working`() = runBlocking {
        server { server, requests ->
            server.dispatcher = fixtureDispatcher(segmentCode = 404)
            val observed = check(server, "/master.m3u8")
            assertEquals(SportsProbeStatus.UNAVAILABLE, observed.status)
            assertEquals("HTTP 404", observed.detail)
            assertTrue(requests.any { it.path == "/segment.ts" })
        }
    }

    @Test fun `provider rate limit pauses only its checks and the stream can still open immediately`() = runBlocking {
        server { server, _ ->
            val opens = AtomicInteger()
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = if (opens.getAndIncrement() == 0) {
                    MockResponse().setResponseCode(429).setHeader("Retry-After", "12")
                } else media()
            }
            var elapsed = 1_000L
            val cooldowns = SportsProbeCooldowns { elapsed }
            val limited = cooldowns.check("first") { check(server, "/live.ts") }
            assertEquals(SportsProbeStatus.DEFERRED, limited.status)
            assertEquals("Provider rate limited (HTTP 429)", limited.detail)
            assertEquals(12_000L, limited.retryAfterMs)
            assertEquals(probeHealthRank(null), probeHealthRank(limited))
            assertEquals("Media3 must not reopen a rate-limited stream", 1, server.requestCount)
            // The same URL is playable on the very next request, during the background cooldown.
            assertEquals(SportsProbeStatus.WORKING, check(server, "/live.ts").status)
            elapsed += 11_999L
            assertEquals(SportsProbeStatus.DEFERRED, cooldowns.check("first") { error("Early retry") }.status)
            assertEquals(SportsProbeStatus.WORKING, cooldowns.check("other") { SportsProbeResult(SportsProbeStatus.WORKING) }.status)
            elapsed++
            assertEquals(SportsProbeStatus.WORKING, cooldowns.check("first") { check(server, "/live.ts") }.status)
        }
    }

    @Test fun `rate limited HLS segment without retry header uses a short probe cooldown`() = runBlocking {
        server { server, _ ->
            server.dispatcher = fixtureDispatcher(segmentCode = 429)
            val observed = check(server, "/master.m3u8")
            assertEquals(SportsProbeStatus.DEFERRED, observed.status)
            assertEquals(30_000L, observed.retryAfterMs)
        }
    }

    @Test fun `HTTP success containing HTML is not working media`() = runBlocking {
        server { server, _ ->
            server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html>Sign in to watch</html>"))
            assertNotEquals(SportsProbeStatus.WORKING, check(server, "/not-video.ts").status)
        }
    }

    @Test fun `authentication errors have a controlled credential free reason`() = runBlocking {
        server { server, _ ->
            server.enqueue(MockResponse().setResponseCode(403).setBody("secret-token=https://private.invalid/password"))
            val diagnostics = SportsProbeDiagnostics()
            val observed = check(server, "/live.ts?secret-token=private", diagnostics = diagnostics)
            assertEquals(SportsProbeStatus.UNAVAILABLE, observed.status)
            assertEquals("HTTP 403", observed.detail)
            assertEquals(SportsProbeDiagnostics.Phase.MEDIA_RESPONSE, diagnostics.phase)
            assertFalse(observed.toString().contains("secret-token"))
            assertFalse(observed.toString().contains("password"))
        }
    }

    @Test fun `read budget returns unknown and releases the source`() = runBlocking {
        server { server, _ ->
            server.dispatcher = fixtureDispatcher()
            val active = AtomicInteger()
            val bytes = AtomicLong()
            val observed = check(server, "/live.ts", maxBytes = 1_024, active = active, bytes = bytes)
            assertEquals(SportsProbeStatus.UNVERIFIED, observed.status)
            assertTrue(bytes.get() <= 1_024)
            withTimeout(2_000) { while (active.get() != 0) delay(10) }
        }
    }

    @Test fun `the reduced default byte budget also caps playlist reads`() = runBlocking {
        server { server, _ ->
            val expectedLimit = 1536 * 1024L
            val padding = "#${"x".repeat(255)}\n"
            val manifest = Buffer().writeUtf8("#EXTM3U\n")
            repeat((expectedLimit / padding.length).toInt() + 1) { manifest.writeUtf8(padding) }
            manifest.writeUtf8("#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n/segment.ts\n")
            server.enqueue(MockResponse().setBody(manifest))
            val bytes = AtomicLong()
            val active = AtomicInteger()
            val observed = check(server, "/oversized.m3u8", active = active, bytes = bytes)
            assertEquals(SportsProbeStatus.UNVERIFIED, observed.status)
            assertEquals("Check limit reached", observed.detail)
            assertEquals(expectedLimit, bytes.get())
            assertEquals(0, active.get())
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun `HLS stops when a server ignores a nonzero segment byte range`() = runBlocking {
        server { server, requests ->
            val offset = 2 * 1024 * 1024L
            val length = fixture.size
            server.enqueue(MockResponse().setBody(
                "#EXTM3U\n#EXT-X-VERSION:4\n#EXT-X-TARGETDURATION:4\n" +
                    "#EXTINF:4,\n#EXT-X-BYTERANGE:$length@$offset\n/segment.ts\n"
            ))
            server.enqueue(media().setBodyDelay(20, TimeUnit.SECONDS))
            val observed = check(server, "/ranged.m3u8")
            assertEquals(SportsProbeStatus.UNVERIFIED, observed.status)
            assertEquals("Check limit reached", observed.detail)
            assertPaths(server, requests, "/ranged.m3u8", "/segment.ts")
            assertEquals("bytes=$offset-${offset + length - 1}", requests.last().getHeader("Range"))
        }
    }

    @Test fun `cancelling a stalled body closes the request before the next check`() = runBlocking {
        server { server, requests ->
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp2t")
                .setBody(Buffer().write(fixture)).setBodyDelay(20, TimeUnit.SECONDS))
            val active = AtomicInteger()
            val diagnostics = SportsProbeDiagnostics()
            val pending = async { check(server, "/live.ts", active = active, diagnostics = diagnostics) }
            withTimeout(3_000) {
                while (requests.isEmpty() || active.get() == 0 || diagnostics.phase != SportsProbeDiagnostics.Phase.VIDEO_SAMPLES) delay(10)
            }
            withTimeout(3_000) { pending.cancelAndJoin() }
            withTimeout(2_000) { while (active.get() != 0) delay(10) }
            assertTrue(pending.isCancelled)
        }
    }

    @Test fun `one deadline includes preparation and a stalled media body then closes it`() = runBlocking {
        server { server, requests ->
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp2t")
                .setBody(Buffer().write(fixture)).setBodyDelay(20, TimeUnit.SECONDS))
            val active = AtomicInteger()
            val started = System.nanoTime()
            val observed = boundedSportsProbeCheck(timeoutMs = 500) { prepared ->
                delay(250)
                prepared()
                check(server, "/live.ts", active = active)
            }
            assertEquals(SportsProbeStatus.UNVERIFIED, observed.status)
            assertEquals(SPORTS_PROBE_TIMED_OUT, observed.detail)
            assertTrue("Total deadline waited for a fresh media timeout", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 1_500)
            // Media3's loader can finish unwinding after its HTTP call has been cancelled.
            withTimeout(2_000) { while (active.get() != 0) delay(10) }
            assertPaths(server, requests, "/live.ts")
        }
    }

    private suspend fun check(
        server: MockWebServer,
        path: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long? = null,
        active: AtomicInteger = AtomicInteger(),
        bytes: AtomicLong = AtomicLong(),
        diagnostics: SportsProbeDiagnostics? = null,
    ): SportsProbeResult {
        // The Android VPN lifecycle is the supplied boundary; real Call/HTTP/media paths remain.
        val requests = SportsProbeHttpSession(LiveDns.client)
        fun source(decorate: (HttpDataSource.Factory) -> HttpDataSource.Factory) = LiveTvMediaSourceBuilder(
            continuousTs = true, observeCaptions = false, requireMediaPreparation = true, requireHttpSources = true,
            httpFactoryOverride = requests.factory(headers),
            httpDecorator = { tracking(decorate(it), active, bytes) },
        ).build(server.url(path).toString(), headers, isLive = true)
        return try {
            probeSportsMediaSource(
                timeoutMs = 3_000,
                maxReadBytes = maxBytes ?: SPORTS_PROBE_MAX_READ_BYTES,
                beforeClose = requests::close,
                diagnostics = diagnostics,
                createSource = ::source,
            )
        } finally { requests.close() }
    }

    private fun tracking(factory: HttpDataSource.Factory, active: AtomicInteger, bytes: AtomicLong): HttpDataSource.Factory =
        object : HttpDataSource.Factory {
            override fun setDefaultRequestProperties(properties: Map<String, String>): HttpDataSource.Factory {
                factory.setDefaultRequestProperties(properties)
                return this
            }
            override fun createDataSource(): HttpDataSource {
                val source = factory.createDataSource()
                return object : HttpDataSource by source {
                    private var opened = false
                    override fun open(dataSpec: DataSpec): Long {
                        opened = true
                        active.incrementAndGet()
                        return source.open(dataSpec)
                    }
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                        source.read(buffer, offset, length).also { if (it > 0) bytes.addAndGet(it.toLong()) }
                    override fun close() {
                        try { source.close() } finally { if (opened) { opened = false; active.decrementAndGet() } }
                    }
                }
            }
        }

    private fun fixtureDispatcher(segmentCode: Int = 200, liveSegments: Boolean = false, firstSegment: ByteArray = fixture) =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.path?.substringBefore('?')) {
                "/master.m3u8" -> MockResponse().setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=7680x4320,FRAME-RATE=60\n/variant.m3u8\n")
                "/variant.m3u8" -> MockResponse().setBody(buildString {
                    append("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:4,\n/segment.ts\n")
                    if (liveSegments) append("#EXTINF:4,\n/second.ts\n#EXTINF:4,\n/third.ts\n")
                })
                "/segment.ts" -> if (segmentCode == 200) media(firstSegment) else MockResponse().setResponseCode(segmentCode)
                else -> media()
            }
        }

    private fun media(bytes: ByteArray = fixture) = MockResponse().setHeader("Content-Type", "video/mp2t").setBody(Buffer().write(bytes))

    private suspend fun assertPaths(server: MockWebServer, requests: List<RecordedRequest>, vararg paths: String) {
        assertEquals(paths.size, server.requestCount)
        withTimeout(1_000) { while (requests.size < paths.size) delay(10) }
        assertEquals(paths.toList(), requests.map { it.path })
    }

    private suspend fun server(block: suspend (MockWebServer, List<RecordedRequest>) -> Unit) {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        MockWebServer().use { server ->
            // Keep recording independent of the particular response dispatcher under test.
            server.start()
            val collector = Thread {
                try { while (!Thread.currentThread().isInterrupted) server.takeRequest(100, TimeUnit.MILLISECONDS)?.let { requests += it } }
                catch (_: InterruptedException) { }
            }.apply { isDaemon = true; start() }
            try { block(server, requests) } finally { collector.interrupt(); collector.join(1_000) }
        }
    }

    companion object {
        private val fixture: ByteArray by lazy { readFixture("continuous-multi-audio.ts.gz") }

        private fun readFixture(name: String): ByteArray = GZIPInputStream(
            checkNotNull(SportsMediaProbeTest::class.java.getResourceAsStream("/livetv/$name"))
        ).use { it.readBytes() }
    }
}
