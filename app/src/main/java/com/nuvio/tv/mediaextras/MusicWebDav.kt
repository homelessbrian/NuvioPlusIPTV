/*
 * Adapted from Nuvio One by zoga2o3-ops and contributors (GPLv3).
 * https://github.com/zoga2o3-ops/Nuvio-One/tree/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicWebDav.kt
 * 2026-12-16 ghbarker — restrict listings to the selected origin and folder, and cap response size.
 * See LICENSE and MEDIA_CREDITS.md.
 */
package com.nuvio.tv.mediaextras

import android.util.Xml
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.net.URI
import java.net.URLDecoder

/** One folder or audio file on a WebDAV server. */
internal data class WebDavEntry(
    val name: String,
    val url: String,
    val isDirectory: Boolean,
    val size: Long = 0L
)

internal data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = ""
) {
    val configured: Boolean get() = url.isNotBlank()
}

/**
 * A deliberately small WebDAV client for the Music section.
 *
 * It only needs to list a collection and stream audio files; the files themselves are handed
 * to ExoPlayer as ordinary HTTP URLs, with the server's Basic auth header attached.
 */
internal class MusicWebDav(private val current: WebDavConfig, private val client: OkHttpClient) {
    private val audioExtensions = setOf(
        "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "m4b"
    )

    fun list(url: String): List<WebDavEntry> {
        require(insideCollection(current.url, url))
        val requestBody = """
            <?xml version="1.0" encoding="utf-8" ?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:displayname />
                <d:resourcetype />
                <d:getcontentlength />
              </d:prop>
            </d:propfind>
        """.trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())
        val request = Request.Builder()
            .url(url)
            .method("PROPFIND", requestBody)
            .header("Depth", "1")
            .header("Accept", "application/xml, text/xml")
            .apply {
                if (current.username.isNotBlank()) {
                    header(
                        "Authorization",
                        Credentials.basic(current.username, current.password)
                    )
                }
            }
            .build()
        client.newCall(request).execute().use { response ->
            require(response.isSuccessful) {
                "WebDAV returned HTTP ${response.code}."
            }
            val body = response.body.readSmallText()
            return parseEntries(body, url)
        }
    }

    private fun parseEntries(xml: String, baseUrl: String): List<WebDavEntry> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(xml.reader())
        val entries = mutableListOf<WebDavEntry>()
        var href: String? = null
        var name: String? = null
        var directory = false
        var size = 0L
        val base = baseUrl.trimEnd('/')

        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "response" -> {
                        href = null
                        name = null
                        directory = false
                        size = 0L
                    }
                    "href" -> href = parser.nextText()
                    "displayname" -> name = parser.nextText()
                    "collection" -> directory = true
                    "getcontentlength" -> size = parser.nextText().toLongOrNull() ?: 0L
                }
                XmlPullParser.END_TAG -> if (parser.name == "response") {
                    val rawHref = href
                    if (!rawHref.isNullOrBlank()) {
                        val resolved = runCatching {
                            URI(baseUrl).resolve(rawHref).toString()
                        }.getOrDefault(rawHref)
                        if (insideCollection(current.url, resolved) && resolved.trimEnd('/') != base && resolved.trimEnd('/') != baseUrl) {
                            val display = name?.takeIf { it.isNotBlank() }
                                ?: decodeName(resolved)
                            if (directory || display.substringAfterLast('.').lowercase() in audioExtensions) {
                                entries += WebDavEntry(
                                    name = display.ifBlank { "Folder" },
                                    url = resolved,
                                    isDirectory = directory,
                                    size = size
                                )
                            }
                        }
                    }
                }
            }
            parser.next()
        }
        return entries.sortedWith(
            compareBy<WebDavEntry> { !it.isDirectory }
                .thenBy { it.name.lowercase() }
        )
    }

    private fun decodeName(url: String): String {
        val part = url.trimEnd('/').substringAfterLast('/')
        return runCatching { URLDecoder.decode(part, "UTF-8") }.getOrDefault(part)
    }
}

/** Never follow a WebDAV response to an unrelated server or outside the selected folder. */
internal fun insideCollection(base: String, candidate: String): Boolean {
    val root = base.toHttpUrlOrNull() ?: return false
    val target = candidate.toHttpUrlOrNull() ?: return false
    return root.scheme == target.scheme && root.host == target.host && root.port == target.port &&
        target.username.isEmpty() && target.password.isEmpty() &&
        target.encodedPath.startsWith(root.encodedPath.trimEnd('/') + "/") &&
        target.pathSegments.none { '/' in it || '\\' in it || it == ".." }
}
