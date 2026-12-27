package com.nuvio.tv.data.trailer

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * Once [source] has said its data ended, keeps saying so without asking it again. The chunked
 * YouTube source closes its connection at the end, and a reader that asks once more (the playlist
 * reader of a streamed trailer does) then got a NullPointerException: "Unable to play trailer".
 */
@UnstableApi
internal class StaysEndedDataSource(private val source: DataSource) : DataSource {
    private var ended = false

    override fun addTransferListener(transferListener: TransferListener) =
        source.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        ended = false
        return source.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (ended) return C.RESULT_END_OF_INPUT
        return source.read(buffer, offset, length).also { ended = it == C.RESULT_END_OF_INPUT }
    }

    override fun getUri(): Uri? = source.uri

    override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders

    override fun close() = source.close()
}
