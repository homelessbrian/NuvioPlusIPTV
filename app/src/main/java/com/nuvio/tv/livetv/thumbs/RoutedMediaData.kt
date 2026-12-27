package com.nuvio.tv.livetv.thumbs

import android.media.MediaDataSource
import com.nuvio.vpn.android.VpnHttpClient
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Android's frame reader can't be given a proxy, so in the VPN's HTTP modes it reads the link
 * through this instead: byte ranges over the app's VPN routing, the same as the player's. The fast
 * reader can't open https links, so this is how those get thumbnails.
 */
internal class RoutedMediaData(
    private val url: String,
    private val headers: Map<String, String>,
) : MediaDataSource() {
    @Volatile private var call: Call? = null
    private var response: Response? = null
    private var at = 0L
    private var length = UNKNOWN
    private var closed = false

    @Synchronized
    override fun getSize(): Long {
        if (length == UNKNOWN) openAt(0L)
        return length
    }

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (length != UNKNOWN && position >= length) return -1
        // A short hop forward is cheaper read through than asked for again.
        if (response == null || position < at || position - at > SKIP_LIMIT) openAt(position)
        val input = response?.body?.byteStream() ?: return -1
        while (at < position) {
            val skipped = input.read(buffer, offset, minOf(size.toLong(), position - at).toInt())
            if (skipped < 0) return -1
            at += skipped
        }
        val read = input.read(buffer, offset, size)
        if (read > 0) at += read
        return read
    }

    private fun openAt(position: Long) {
        drop()
        if (closed) throw IOException("closed")
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            header("Range", "bytes=$position-")
        }.build()
        val newCall = client.newCall(request).also { call = it }
        val answer = newCall.execute()
        val total = when {
            answer.code == 206 -> answer.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
            answer.code == 200 && position == 0L -> answer.body?.contentLength()
            else -> {
                answer.close()
                throw IOException("The server answered ${answer.code} to a request for part of the video")
            }
        }
        if (total != null && total >= 0) length = total
        response = answer
        at = position
    }

    /** The rest of an answer is never wanted: cancel, so it isn't downloaded. */
    private fun drop() {
        call?.cancel()
        runCatching { response?.close() }
        response = null
        call = null
    }

    override fun close() {
        // Before the lock: a read that is waiting for the server holds it.
        call?.cancel()
        synchronized(this) {
            closed = true
            drop()
        }
    }

    private companion object {
        const val UNKNOWN = -1L
        const val SKIP_LIMIT = 256L * 1024
        val client by lazy {
            VpnHttpClient.wrap(
                OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build(),
            )
        }
    }
}
