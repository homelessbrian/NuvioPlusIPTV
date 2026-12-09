@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.vpn.android

import android.net.Uri
import androidx.media3.common.ByteBufferDataReader
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.nuvio.vpn.core.ProtectionMode
import com.nuvio.vpn.core.VpnPreferences
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.IOException
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.time.Duration
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

/** Exercise the actual fork interface; the standalone VPN module uses stock Media3. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VpnByteBufferDataSourcesTest {
    private val settings = field("cachedSettings")
    private val application = field("application")
    private var oldSettings: Any? = null
    private var oldApplication: Any? = null
    private val sources = mutableListOf<HttpDataSource>()

    @Before fun setup() {
        oldSettings = settings.get(null)
        oldApplication = application.get(null)
        settings.set(null, VpnPreferences(ProtectionMode.APP_WIDE, "bb6c6284-1068-444a-a239-70090a64771b"))
        // Any newly introduced request gate/settings IO would fail without an application.
        application.set(null, null)
        VpnPlaybackDiagnostics.INSTANCE.resetConnection()
        sample()
        ShadowSystemClock.advanceBy(Duration.ofMillis(1))
    }

    @After fun cleanup() {
        sources.forEach { runCatching { it.close() } }
        settings.set(null, oldSettings)
        application.set(null, oldApplication)
        VpnPlaybackDiagnostics.INSTANCE.resetConnection()
    }

    @Test fun preservesOnlyTheOriginalOptionalInterfaceAndItsLiveCapabilityFlag() {
        val ordinary = ArraySource()
        val plain = observe(ordinary)
        assertFalse(plain is ByteBufferDataReader)
        val capable = BufferSource()
        val wrapped = observe(capable)
        assertTrue(wrapped is ByteBufferDataReader)
        assertTrue(wrapped.supportsByteBufferRead())
        capable.supported = false
        assertFalse(wrapped.supportsByteBufferRead())
        assertEquals(1, ordinary.created)
        assertEquals(1, capable.created)
    }

    @Test fun directReadsUseTheOriginalBufferAndCountMixedReadsAndRepeatedEofOnce() {
        val original = BufferSource()
        val source = observe(original)
        val reader = source as ByteBufferDataReader
        source.open(spec())
        val direct = ByteBuffer.allocateDirect(8).apply { position(2); limit(5) }
        assertEquals(2, reader.read(direct, 2))
        assertSame(direct, original.lastBuffer)
        assertEquals(2, original.lastLength)
        assertEquals(4, direct.position())
        assertEquals(5, direct.limit())
        assertEquals(0, original.arrayReads)
        assertEquals(0, reader.read(direct, 0))
        val last = ByteArray(1)
        assertEquals(1, source.read(last, 0, 1))
        assertContentEquals(byteArrayOf(3), last)
        assertEquals(-1, reader.read(direct, 1))
        assertEquals(-1, reader.read(direct, 1))
        source.close()
        assertEquals(1, original.opens)
        assertEquals(1, original.closes)
        val line = nextSample()
        assertTrue(line.contains("media_opens=1"), line)
        assertTrue(line.contains("media_bytes=3"), line)
        assertTrue(line.contains("media_eof=1"), line)
        assertTrue(line.contains("media_sources=0"), line)
        assertTrue(line.contains("media_reading=0"), line)
        assertFalse(line.contains("private.fixture.invalid"), line)
    }

    @Test fun directReadAndCloseErrorsKeepIdentityAndRetireTheSameTransfer() {
        val original = BufferSource()
        val source = observe(original)
        source.open(spec())
        val reader = source as ByteBufferDataReader
        val timeout = SocketTimeoutException("synthetic")
        original.failure = timeout
        assertSame(timeout, assertFailsWith<IOException> { reader.read(ByteBuffer.allocateDirect(3), 3) })
        val runtime = IllegalStateException("synthetic")
        original.failure = runtime
        assertSame(runtime, assertFailsWith<IllegalStateException> { reader.read(ByteBuffer.allocateDirect(3), 3) })
        val close = HttpDataSource.HttpDataSourceException.createForIOException(IOException("synthetic"), spec(), HttpDataSource.HttpDataSourceException.TYPE_CLOSE)
        original.closeFailure = close
        assertSame(close, assertFailsWith<HttpDataSource.HttpDataSourceException> { source.close() })
        val line = nextSample()
        assertTrue(line.contains("media_read_fail=2"), line)
        assertTrue(line.contains("media_timeouts=1"), line)
        assertTrue(line.contains("media_bytes=0"), line)
        assertTrue(line.contains("media_sources=0"), line)
        assertTrue(line.contains("media_opening=0"), line)
        assertTrue(line.contains("media_reading=0"), line)
    }

    @Test fun reopeningRetiresThePreviousLeaseAndDelegatesPropertiesAndListenersOnce() {
        val original = BufferSource()
        val source = observe(original)
        val listener = object : TransferListener {
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) = Unit
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        }
        source.addTransferListener(listener)
        source.setRequestProperty("X-Test", "one")
        source.clearRequestProperty("X-Test")
        source.clearAllRequestProperties()
        source.open(spec())
        val reader = source as ByteBufferDataReader
        assertEquals(3, reader.read(ByteBuffer.allocateDirect(3), 3))
        source.open(spec())
        assertEquals(3, reader.read(ByteBuffer.allocateDirect(3), 3))
        assertEquals(spec().uri, source.uri)
        assertEquals(206, source.responseCode)
        assertSame(original.headers, source.responseHeaders)
        source.close()
        assertSame(listener, original.listener)
        assertEquals(1, original.listeners)
        assertEquals(1, original.properties)
        assertEquals(1, original.clears)
        assertEquals(1, original.clearAll)
        assertEquals(1, original.defaults)
        assertEquals(1, original.created)
        val line = nextSample()
        assertTrue(line.contains("media_opens=2"), line)
        assertTrue(line.contains("media_bytes=6"), line)
        assertTrue(line.contains("media_sources=0"), line)
        assertTrue(line.contains("media_opening=0"), line)
    }

    private fun observe(original: ArraySource): HttpDataSource {
        val upstream = object : HttpDataSource.Factory {
            override fun createDataSource(): HttpDataSource = original.also { it.created++ }
            override fun setDefaultRequestProperties(headers: Map<String, String>): HttpDataSource.Factory = this.also { original.defaults++ }
        }
        val factory = VpnByteBufferDataSources.observe(upstream)
        assertSame(factory, factory.setDefaultRequestProperties(mapOf("X-Default" to "one")))
        return factory.createDataSource().also { sources += it }
    }

    private open class ArraySource : HttpDataSource {
        var created = 0; var defaults = 0; var opens = 0; var closes = 0; var arrayReads = 0
        var listeners = 0; var properties = 0; var clears = 0; var clearAll = 0
        var listener: TransferListener? = null
        var closeFailure: HttpDataSource.HttpDataSourceException? = null
        val headers = mapOf("X-Response" to listOf("one"))
        protected var position = 0
        override fun open(dataSpec: DataSpec): Long { opens++; position = 0; return 3 }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            arrayReads++
            if (length == 0) return 0
            if (position == 3) return -1
            val count = minOf(length, 3 - position)
            repeat(count) { buffer[offset + it] = (++position).toByte() }
            return count
        }
        override fun close() { closes++; closeFailure?.let { throw it } }
        override fun getUri(): Uri = spec().uri
        override fun getResponseCode(): Int = 206
        override fun getResponseHeaders(): Map<String, List<String>> = headers
        override fun addTransferListener(transferListener: TransferListener) { listener = transferListener; listeners++ }
        override fun setRequestProperty(name: String, value: String) { assertEquals("X-Test", name); assertEquals("one", value); properties++ }
        override fun clearRequestProperty(name: String) { assertEquals("X-Test", name); clears++ }
        override fun clearAllRequestProperties() { clearAll++ }
    }

    private class BufferSource : ArraySource(), ByteBufferDataReader {
        var supported = true
        var failure: Throwable? = null
        var lastBuffer: ByteBuffer? = null
        var lastLength = -1
        override fun supportsByteBufferRead(): Boolean = supported
        override fun read(buffer: ByteBuffer, length: Int): Int {
            lastBuffer = buffer; lastLength = length
            failure?.let { throw it }
            if (length == 0) return 0
            if (position == 3) return -1
            val count = minOf(length, 3 - position)
            repeat(count) { buffer.put((++position).toByte()) }
            return count
        }
    }

    private fun nextSample(): String {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
        return assertNotNull(sample())
    }
    private fun sample(): String? = VpnPlaybackDiagnostics.INSTANCE.sample(100, 10, 1, "APP_WIDE", "wireguard", "CONNECTED", 10_000)
    private fun field(name: String) = VpnPlaybackProtection::class.java.getDeclaredField(name).apply { isAccessible = true }
    companion object {
        private fun spec() = DataSpec(Uri.parse("http://private.fixture.invalid/stream?token=never-log"))
    }
}
