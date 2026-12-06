package com.nuvio.tv.livetv.ondemand

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.Response.Status
import java.io.ByteArrayInputStream
import java.util.UUID

/** A seekable, loopback-only link for the TV player. URLs never contain SMB credentials or paths. */
internal object VodNetworkPlayback : NanoHTTPD("127.0.0.1", 0) {
    private const val PATH = "/saved-vod/"
    private val files = LinkedHashMap<String, () -> VodNetworkStorage.Reader?>(16, .75f, true)

    @Synchronized
    fun url(extension: String, open: () -> VodNetworkStorage.Reader?): String {
        if (!isAlive) start(SOCKET_READ_TIMEOUT, true)
        val token = UUID.randomUUID()
        val path = "$PATH$token.$extension"
        if (files.size >= 32) files.remove(files.keys.first())
        files[path] = open
        val port = listeningPort
        return "http://127.0.0.1:$port$path"
    }

    fun owns(url: String): Boolean {
        val port = listeningPort
        return port > 0 && url.startsWith("http://127.0.0.1:$port$PATH")
    }

    override fun serve(session: IHTTPSession): Response {
        val head = session.method == Method.HEAD
        if (!head && session.method != Method.GET) return newFixedLengthResponse(Status.METHOD_NOT_ALLOWED, MIME_PLAINTEXT, "")
        val open = synchronized(this) { files[session.uri] }
        val file = try { open?.invoke() } catch (_: Exception) {
            return newFixedLengthResponse(Status.SERVICE_UNAVAILABLE, MIME_PLAINTEXT, "")
        } ?: return newFixedLengthResponse(Status.NOT_FOUND, MIME_PLAINTEXT, "")

        val size = file.size
        val header = session.headers["range"]
        val range = vodByteRange(header, size)
        if (range == null) {
            file.close()
            return newFixedLengthResponse(Status.RANGE_NOT_SATISFIABLE, MIME_PLAINTEXT, "").apply {
                addHeader("Content-Range", "bytes */$size")
            }
        }
        val count = range.last - range.first + 1
        val type = when (session.uri.substringAfterLast('.')) {
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "ts" -> "video/mp2t"
            "avi" -> "video/x-msvideo"
            "mpg" -> "video/mpeg"
            else -> "application/octet-stream"
        }
        val body = if (head) {
            file.close()
            ByteArrayInputStream(byteArrayOf())
        } else file.stream(range.first, count)
        return newFixedLengthResponse(if (header == null) Status.OK else Status.PARTIAL_CONTENT, type, body, count).apply {
            addHeader("Accept-Ranges", "bytes")
            if (header != null) addHeader("Content-Range", "bytes " + range.first + "-" + range.last + "/$size")
        }
    }
}

private val rangePattern = Regex("""bytes=(\d*)-(\d*)""", RegexOption.IGNORE_CASE)

/** A single HTTP byte range, including suffix requests some players use for MP4 metadata. */
internal fun vodByteRange(header: String?, size: Long): LongRange? {
    if (size <= 0) return null
    if (header == null) return 0L until size
    val (from, to) = rangePattern.matchEntire(header.trim())?.destructured ?: return null
    if (from.isEmpty()) {
        val tail = to.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return (size - tail.coerceAtMost(size)) until size
    }
    val start = from.toLongOrNull()?.takeIf { it < size } ?: return null
    val end = if (to.isEmpty()) size - 1 else to.toLongOrNull()?.coerceAtMost(size - 1) ?: return null
    return (start..end).takeUnless { it.isEmpty() }
}
