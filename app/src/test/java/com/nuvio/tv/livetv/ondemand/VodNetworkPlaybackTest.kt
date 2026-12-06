package com.nuvio.tv.livetv.ondemand

import com.hierynomus.smbj.share.File
import io.mockk.every
import io.mockk.mockk
import java.net.HttpURLConnection
import java.net.URI
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class VodNetworkPlaybackTest {
    @Test fun byteRangesKeepLongOffsetsForLargeFiles() {
        val size = 80_000_000_000L
        assertEquals(0L until size, vodByteRange(null, size))
        assertEquals(5_000_000_000L..5_000_001_048L, vodByteRange("bytes=5000000000-5000001048", size))
        assertEquals((size - 17) until size, vodByteRange("bytes=-17", size))
        assertEquals((size - 17) until size, vodByteRange("bytes=79999999983-", size))
        assertNull(vodByteRange("bytes=$size-", size))
        assertNull(vodByteRange("bytes=20-19", size))
        assertNull(vodByteRange("bytes=0-5,7-8", size))
    }

    @Test fun mediaVerificationCanReadTheExpectedFileSizeAndTail() {
        val file = mockk<File>(relaxed = true)
        every { file.length } returns 128L
        every { file.read(any<ByteArray>(), 125L, 0, 3) } answers {
            byteArrayOf(1, 2, 3).copyInto(firstArg())
            3
        }
        VodNetworkStorage.Reader(file).mediaSource().use { source ->
            assertEquals(128L, source.size)
            val bytes = ByteArray(4)
            assertEquals(3, source.readAt(125, bytes, 0, bytes.size))
            assertArrayEquals(byteArrayOf(1, 2, 3, 0), bytes)
            assertEquals(-1, source.readAt(128, bytes, 0, bytes.size))
        }
    }

    @Test fun playerCanSeekAndAClosedProfileCannotRequestNewRanges() {
        val bytes = ByteArray(128) { it.toByte() }
        val file = mockk<File>(relaxed = true)
        every { file.length } returns bytes.size.toLong()
        every { file.read(any<ByteArray>(), any(), any(), any()) } answers {
            val start = secondArg<Long>().toInt()
            val count = arg<Int>(3)
            bytes.copyInto(firstArg(), thirdArg(), start, start + count)
            count
        }
        var allowed = true
        val url = VodNetworkPlayback.url("mp4") { if (allowed) VodNetworkStorage.Reader(file) else null }
        fun request(method: String, range: String? = null, check: (HttpURLConnection) -> Unit) {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                connection.requestMethod = method
                range?.let { connection.setRequestProperty("Range", it) }
                check(connection)
            } finally {
                connection.disconnect()
            }
        }

        try {
            request("HEAD") {
                assertEquals(200, it.responseCode)
                assertEquals("128", it.getHeaderField("Content-Length"))
            }
            request("GET", "bytes=50-74") {
                assertEquals(206, it.responseCode)
                assertEquals("bytes 50-74/128", it.getHeaderField("Content-Range"))
                assertArrayEquals(bytes.copyOfRange(50, 75), it.inputStream.use { stream -> stream.readBytes() })
            }
            request("GET", "bytes=128-") { assertEquals(416, it.responseCode) }
            allowed = false
            request("GET") { assertEquals(404, it.responseCode) }
        } finally {
            VodNetworkPlayback.stop()
        }
    }
}
