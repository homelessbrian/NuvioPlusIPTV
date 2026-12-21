package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response

private val redirectCodes = setOf(300, 301, 302, 303, 307, 308)
private val singleByteContentRange = Regex("bytes\\s+0-0/([0-9]+)", RegexOption.IGNORE_CASE)

/** With redirects disabled on [calls], re-enter the VPN call factory on each hop.
 * A signed CDN redirect receives the default user agent and no original provider headers. */
internal fun openVodFile(
    calls: Call.Factory, url: String, userAgent: String, defaultAgent: String, observe: (Call) -> Unit,
): Response = openVodFile(calls, url, userAgent, defaultAgent, emptyMap(), observe = observe)

internal fun openVodFile(
    calls: Call.Factory, url: String, userAgent: String, defaultAgent: String,
    requestHeaders: Map<String, String>, resume: VodResume? = null, observe: (Call) -> Unit,
): Response {
    var target = url.toHttpUrlOrNull() ?: throw VodDownloadError(R.string.iptv_od_err_not_http)
    val origin = target
    val headers = safeCatalogDownloadHeaders(requestHeaders)
    var partial = resume
    repeat(11) {
        val builder = vodRequest(target, origin, userAgent, defaultAgent, headers)
        val requested = partial?.takeIf { it.applyTo(target, builder) }
        val call = calls.newCall(builder.build())
        observe(call)
        val response = vodRead { call.execute() }
        // A server may reject Range or send an inconsistent slice. Try a plain GET once.
        if (requested != null && (response.code in setOf(400, 412, 416) ||
                response.code == 206 && !requested.accepts(response))) {
            response.close()
            partial = null
            return@repeat
        }
        if ((response.code == 206 && requested == null) ||
            (response.code == 200 && response.header("Content-Range") != null)) {
            response.close()
            throw VodDownloadError(R.string.iptv_od_err_direct_only)
        }
        if (response.code !in redirectCodes) return response
        target = response.use { vodRedirectTarget(target, it) }
    }
    throw VodDownloadError(R.string.iptv_od_err_redirects)
}

/** Look up the length of a direct video without reading its body or starting a download. */
internal suspend fun probeVodFileSize(
    calls: Call.Factory, url: String, userAgent: String, defaultAgent: String,
): Long? = probeVodFileSize(calls, url, userAgent, defaultAgent, emptyMap())

internal suspend fun probeVodFileSize(
    calls: Call.Factory, url: String, userAgent: String, defaultAgent: String,
    requestHeaders: Map<String, String>,
): Long? {
    val origin = url.toHttpUrlOrNull() ?: return null
    val headers = safeCatalogDownloadHeaders(requestHeaders)
    val head = withTimeoutOrNull(1_500L) { vodSizeHeaders(calls, origin, userAgent, defaultAgent, headers, head = true) }
    if (head?.manifest == true) return null
    return head?.size ?: withTimeoutOrNull(2_500L) {
        vodSizeHeaders(calls, origin, userAgent, defaultAgent, headers, head = false)?.size
    }
}

private data class VodSizeHeaders(val size: Long? = null, val manifest: Boolean = false)

private suspend fun vodSizeHeaders(
    calls: Call.Factory, origin: HttpUrl, userAgent: String, defaultAgent: String,
    headers: Map<String, String>, head: Boolean,
): VodSizeHeaders? {
    var target = origin
    try {
        repeat(11) {
            val builder = vodRequest(target, origin, userAgent, defaultAgent, headers)
            if (head) builder.head() else builder.header("Range", "bytes=0-0")
            val call = calls.newCall(builder.build())
            val response = call.awaitVodHeaders()
            try {
                if (response.code !in redirectCodes) {
                    if (response.code != 200 && (head || response.code != 206)) return null
                    if (vodIsManifest(response.request.url.encodedPath, response.header("Content-Type").orEmpty())) {
                        return VodSizeHeaders(manifest = true)
                    }
                    val encoding = response.header("Content-Encoding")
                    if (encoding != null && !encoding.equals("identity", ignoreCase = true)) return null
                    val range = response.header("Content-Range")
                    val size = when {
                        response.code == 206 -> range?.trim()?.let(singleByteContentRange::matchEntire)
                            ?.groupValues?.get(1)?.toLongOrNull()
                        range == null -> response.header("Content-Length")?.trim()?.toLongOrNull()
                        else -> null
                    }
                    return VodSizeHeaders(size?.takeIf { it > 0 })
                }
                target = vodRedirectTarget(target, response)
            } finally {
                // If Range was ignored, closing without cancellation can drain some of a full response.
                call.cancel()
                response.close()
            }
        }
    } catch (_: IOException) {
        return null
    }
    return null
}

private fun vodRequest(
    target: HttpUrl, origin: HttpUrl, userAgent: String, defaultAgent: String, headers: Map<String, String>,
): Request.Builder {
    val sameOrigin = target.scheme == origin.scheme && target.host == origin.host && target.port == origin.port
    return Request.Builder().url(target).header("Accept-Encoding", "identity")
        .header("User-Agent", if (sameOrigin) userAgent else defaultAgent)
        .apply { if (sameOrigin) headers.forEach { (name, value) -> header(name, value) } }
}

private fun vodRedirectTarget(target: HttpUrl, response: Response): HttpUrl {
    val next = response.header("Location")?.let(target::resolve)
        ?: throw VodDownloadError(R.string.iptv_od_err_bad_redirect)
    if (target.isHttps && !next.isHttps)
        throw VodDownloadError(R.string.iptv_od_err_insecure)
    return next
}

private suspend fun Call.awaitVodHeaders(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) {
                continuation.resume(response) { _, unused, _ ->
                    call.cancel()
                    unused.close()
                }
            } else {
                call.cancel()
                response.close()
            }
        }
    })
}
