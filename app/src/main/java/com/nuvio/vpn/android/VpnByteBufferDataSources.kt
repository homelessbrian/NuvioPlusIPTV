@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nuvio.vpn.android

import androidx.media3.common.ByteBufferDataReader
import androidx.media3.datasource.HttpDataSource
import java.io.IOException
import java.nio.ByteBuffer

/** Preserve the host Media3 fork's direct-buffer capability without adding it to vpn-android. */
internal object VpnByteBufferDataSources {
    fun observe(upstream: HttpDataSource.Factory): HttpDataSource.Factory =
        object : HttpDataSource.Factory {
            override fun setDefaultRequestProperties(headers: Map<String, String>): HttpDataSource.Factory {
                upstream.setDefaultRequestProperties(headers)
                return this
            }

            override fun createDataSource(): HttpDataSource {
                val source = upstream.createDataSource()
                return if (source is ByteBufferDataReader) ObservedBufferSource(source, source)
                else VpnDataSources.Routed(source, source, false)
            }
        }

    private class ObservedBufferSource(
        source: HttpDataSource,
        private val reader: ByteBufferDataReader,
    ) : VpnDataSources.Routed(source, source, false), ByteBufferDataReader {
        override fun supportsByteBufferRead(): Boolean = reader.supportsByteBufferRead()

        @Throws(IOException::class)
        override fun read(buffer: ByteBuffer, length: Int): Int {
            val observed = observedTransfer() ?: return reader.read(buffer, length)
            val since = observed.readStarted()
            var count = 0
            var failure: Throwable? = null
            try {
                count = reader.read(buffer, length)
                return count
            } catch (error: IOException) {
                failure = error
                throw error
            } catch (error: RuntimeException) {
                failure = error
                throw error
            } finally {
                observed.readFinished(since, count, failure)
            }
        }
    }
}
