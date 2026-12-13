package com.nuvio.tv.livetv.player

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.nuvio.tv.livetv.data.XtreamHostRouting
import com.nuvio.tv.livetv.data.isXtreamConnectionFailure
import java.io.IOException
import java.io.InterruptedIOException

/** Every attempt goes through the existing DNS, VPN and Media3 transport. */
@UnstableApi
internal class XtreamMediaDataSourceFactory(private val upstream: HttpDataSource.Factory) : HttpDataSource.Factory {
    override fun setDefaultRequestProperties(defaultRequestProperties: Map<String, String>): HttpDataSource.Factory {
        upstream.setDefaultRequestProperties(defaultRequestProperties)
        return this
    }

    override fun createDataSource(): HttpDataSource = Source(upstream.createDataSource())

    private class Source(private val source: HttpDataSource) : HttpDataSource by source {
        override fun open(dataSpec: DataSpec): Long {
            val attempts = XtreamHostRouting.attempts(dataSpec.uri.toString())
            if (attempts.isEmpty()) return source.open(dataSpec)
            for ((index, attempt) in attempts.withIndex()) {
                val length = try {
                    source.open(dataSpec.withUri(android.net.Uri.parse(attempt.url.toString())))
                } catch (failure: IOException) {
                    val status = generateSequence<Throwable>(failure) { error -> error.cause?.takeUnless { it === error } }
                        .take(10).filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                        .firstOrNull()?.responseCode
                    val retry = if (status != null) status in 500..599 else isXtreamConnectionFailure(failure)
                    if (!retry || index == attempts.lastIndex || Thread.currentThread().isInterrupted) throw failure
                    runCatching { source.close() }
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    continue
                }
                XtreamHostRouting.remember(attempt)
                return length
            }
            error("Xtream host selection returned no response")
        }
    }
}
