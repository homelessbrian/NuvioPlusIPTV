/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ondemand

import java.io.EOFException
import java.io.IOException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.Request
import okhttp3.Response
import okio.ByteString.Companion.encodeUtf8

// A validator is scoped to one resource. Never forward it to a redirect or a replacement link.
// Persist this alongside the source in the protected library. The file itself supplies the offset.
@Serializable
internal data class VodValidator(val resource: String, val tag: String, val total: Long) {
    override fun toString() = "VodValidator(<redacted>)"
}

private val strongTag = Regex("\"[!#-~]{1,512}\"")
private val range = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
private fun HttpUrl.resourceKey() = toString().encodeUtf8().sha256().hex()

internal fun Response.vodValidator(total: Long): VodValidator? {
    if (total <= 0 || !header("Content-Encoding", "identity").equals("identity", true)) return null
    val tag = headers("ETag").singleOrNull()?.takeIf(strongTag::matches) ?: return null
    return VodValidator(request.url.resourceKey(), tag, total)
}

internal data class VodResume(val validator: VodValidator, val offset: Long) {
    fun applyTo(target: HttpUrl, request: Request.Builder): Boolean {
        if (offset !in 1 until validator.total || target.resourceKey() != validator.resource ||
            !strongTag.matches(validator.tag)) return false
        request.header("Range", "bytes=$offset-").header("If-Range", validator.tag)
        return true
    }

    fun accepts(response: Response): Boolean {
        if (response.code != 206 || response.vodValidator(validator.total) != validator) return false
        val value = response.headers("Content-Range").singleOrNull() ?: return false
        val fields = range.matchEntire(value)?.groupValues ?: return false
        if (response.header("Content-Type").orEmpty().startsWith("multipart/", ignoreCase = true)) return false
        val remaining = response.body.contentLength()
        return fields[1].toLongOrNull() == offset &&
            fields[2].toLongOrNull() == validator.total - 1 &&
            fields[3].toLongOrNull() == validator.total &&
            (remaining == -1L || remaining == validator.total - offset)
    }
}

internal class VodWriteFailure(cause: IOException) : IOException("Unable to write download", cause)
internal class VodReadFailure(cause: IOException) : IOException("Video transfer interrupted", cause)
internal class VodHttpFailure(val code: Int, val refreshable: Boolean, val hasRetryAfter: Boolean) :
    IOException("HTTP $code") {
    val rejectedLink get() = code in setOf(400, 401, 403, 404, 410)
}

// Keep storage errors, provider policy errors and explicit cancellation out of the network retry path.
internal inline fun <T> vodRead(read: () -> T): T = try {
    read()
} catch (e: IOException) {
    if (e is VodDownloadError || e is SSLHandshakeException || e is SSLPeerUnverifiedException) throw e
    throw VodReadFailure(e)
}

internal fun IOException.vodReason(): String = when (this) {
    is VodHttpFailure -> "HTTP $code"
    is VodWriteFailure -> "storage write failed"
    is VodReadFailure -> when (cause) {
        is SocketTimeoutException -> "connection timeout"
        is EOFException -> "incomplete transfer"
        else -> "connection interrupted"
    }
    is VodDownloadError -> "file or source rejected"
    else -> "storage or source error"
}

internal suspend fun retryVodTransfer(
    check: () -> Unit,
    report: (String) -> Unit,
    wait: suspend (Long) -> Unit = { delay(it) },
    transfer: suspend () -> Unit,
) {
    var retries = 0
    var refreshed = false
    while (true) {
        check()
        try {
            transfer()
            return
        } catch (e: IOException) {
            check()
            val refresh = e is VodHttpFailure && e.rejectedLink && e.refreshable && !refreshed
            val retry = e is VodReadFailure || e is VodHttpFailure &&
                !e.hasRetryAfter && (refresh || e.code in setOf(408, 500, 502, 503, 504))
            if (!retry || retries >= 2) throw e
            if (refresh) refreshed = true
            val seconds = if (retries++ == 0) 2 else 5
            report(e.vodReason() + ", retry in $seconds s")
            // Delete must not wait for a whole backoff while the transfer owns the file lock.
            repeat(seconds * 4) {
                wait(250L)
                check()
            }
        }
    }
}
