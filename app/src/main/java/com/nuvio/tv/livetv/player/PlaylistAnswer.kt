package com.nuvio.tv.livetv.player

import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource

/*
 * Some providers answer a ".ts" link with an HLS playlist. The answer says so itself: it starts
 * "#EXTM3U", which a transport stream (first byte 'G') can't. Looking at the first bytes of a
 * response already being read costs no request and no wait.
 */

/** Watches the start of one response. */
internal class PlaylistSniffer {
    private var matched = 0
    private var bom = 0
    private var decided = false

    /** True once, on the read that completes "#EXTM3U" at the very start of the response. */
    fun sees(buffer: ByteArray, offset: Int, length: Int): Boolean {
        var i = offset
        while (!decided && i < offset + length) {
            val b = buffer[i++]
            when {
                matched == 0 && bom < BOM.size && b == BOM[bom] -> bom++
                b == HEADER[matched] -> if (++matched == HEADER.size) { decided = true; return true }
                else -> decided = true
            }
        }
        return false
    }

    private companion object {
        val HEADER = "#EXTM3U".toByteArray(Charsets.US_ASCII)
        val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
}

/** Why a ".ts" load stopped: the response is a playlist. */
internal class PlaylistAnswered : Exception("The link answered with an HLS playlist") {
    companion object {
        fun causes(error: Throwable): Boolean =
            generateSequence(error) { it.cause }.take(10).any { it is PlaylistAnswered }
    }
}

/** Ends a progressive load at once when its response turns out to be a playlist. */
@UnstableApi
internal class PlaylistAnswerDataSourceFactory(
    private val upstream: HttpDataSource.Factory,
) : HttpDataSource.Factory {
    override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory {
        upstream.setDefaultRequestProperties(defaultRequestProperties)
        return this
    }

    override fun createDataSource(): HttpDataSource = Source(upstream.createDataSource())

    private class Source(private val source: HttpDataSource) : HttpDataSource by source {
        private var sniffer: PlaylistSniffer? = null

        override fun open(dataSpec: DataSpec): Long {
            sniffer = if (dataSpec.position == 0L) PlaylistSniffer() else null
            return source.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = source.read(buffer, offset, length)
            if (n > 0 && sniffer?.sees(buffer, offset, n) == true) {
                // A parser failure is not retried by the loader, unlike a plain read error.
                throw ParserException.createForMalformedContainer("Playlist instead of a container", PlaylistAnswered())
            }
            return n
        }
    }
}
