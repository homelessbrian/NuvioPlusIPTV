package com.nuvio.tv.livetv.player

import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException

/**
 * What the Live TV players learn about how a provider's links really play, shared by the
 * full-screen player and Multiview so a channel fixed in one plays the same way in the other.
 */
internal object LiveStreamFormats {
    /** A fallback is shared between players only after it starts playing. */
    private data class ConfirmedFallback(val originalUrl: String, val source: HlsFallback.Source)
    private val confirmed = java.util.concurrent.ConcurrentHashMap<String, ConfirmedFallback>()

    internal class HlsFallback(private val key: String, originalUrl: String, useRemembered: Boolean = true) {
        data class Source(val url: String, val forceTs: Boolean = false) {
            val mimeType: String? get() = if (forceTs) MimeTypes.VIDEO_MP2T else null
        }

        private val original = Source(originalUrl)
        private val remembered = confirmed[key]?.takeIf { useRemembered && it.originalUrl == originalUrl }
        var source: Source = remembered?.source ?: original
            private set
        private var triedTsLink = source.url != originalUrl
        private var triedPlainTs = source.forceTs
        private var retriedOriginal = false

        fun matches(key: String, originalUrl: String): Boolean = this.key == key && original.url == originalUrl

        fun started(url: String?, mimeType: String?) {
            if (source != original && url == source.url && mimeType == source.mimeType) {
                confirmed[key] = ConfirmedFallback(original.url, source)
            }
        }

        fun afterFailure(malformed: Boolean, url: String?): Source? {
            if (url != source.url) return null
            if (source != original) confirmed.remove(key, ConfirmedFallback(original.url, source))
            if (source != original && source == remembered?.source && !retriedOriginal) return retryOriginal()

            if (malformed) {
                val ts = if (triedTsLink) null else tsLinkFor(source.url)?.takeIf { it != source.url }
                if (ts != null) {
                    triedTsLink = true
                    source = Source(ts)
                    return source
                }
                if (!triedPlainTs) {
                    triedPlainTs = true
                    source = source.copy(forceTs = true)
                    return source
                }
            }
            if (source != original && !retriedOriginal) return retryOriginal()
            return null
        }

        private fun retryOriginal(): Source {
            retriedOriginal = true
            source = original
            return original
        }
    }

    /** MIME supplied by a resolver wins over clues in the URL. */
    fun isHls(url: String, mimeType: String? = null): Boolean =
        if (mimeType != null) mimeType == MimeTypes.APPLICATION_M3U8
        else url.contains("m3u8", ignoreCase = true) ||
            url.substringBefore('?').contains("/hls/", ignoreCase = true) ||
            com.nuvio.tv.livetv.model.PlaylistSource.asksForHls(url)

    /** Formats tried, in order, for a link that doesn't say what it is ("container unsupported"). */
    val FORMAT_GUESSES = listOf(MimeTypes.APPLICATION_M3U8, MimeTypes.APPLICATION_MPD)

    /** Xtream live links: ".../live/user/pass/123.m3u8" or "host/user/pass/123.m3u8". */
    private val XTREAM_HLS = Regex("""/(?:live/)?[^/]+/[^/]+/\d+\.m3u8$""", RegexOption.IGNORE_CASE)
    /** An Xtream live link with no ending: ".../live/user/pass/123" or ".../user/pass/123". */
    private val XTREAM_BARE = Regex("""/(?:live/)?[^/]+/[^/]+/\d+$""")

    /**
     * The TS version of an Xtream live link: ".../123.m3u8" -> ".../123.ts", and a link with no
     * ending at all (".../user/pass/123", which the server answers as HLS) -> ".../123.ts".
     * Null if it isn't one.
     */
    fun tsLinkFor(url: String): String? {
        val base = url.substringBefore('?')
        if (base.endsWith(".m3u8", ignoreCase = true) && XTREAM_HLS.containsMatchIn(base))
            return base.dropLast(5) + ".ts" + url.substring(base.length)
        if (XTREAM_BARE.containsMatchIn(base)) return base + ".ts" + url.substring(base.length)
        return null
    }

    fun isMalformedManifest(error: PlaybackException): Boolean {
        if (error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED) return true
        var c: Throwable? = error
        while (c != null) {
            if (c is androidx.media3.common.ParserException && c.message?.contains("malformed", true) == true) return true
            c = c.cause
        }
        return false
    }

    fun isUnrecognizedFormat(error: PlaybackException): Boolean {
        var c: Throwable? = error
        while (c != null) {
            if (c is androidx.media3.exoplayer.source.UnrecognizedInputFormatException) return true
            if (c is androidx.media3.common.ParserException && c.message?.contains("ontainer", true) == true) return true
            c = c.cause
        }
        return error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
    }

    /** A link for the start-up report, with the username and password hidden. */
    fun redact(url: String): String =
        url.replace(Regex("""(/(?:timeshift|live|movie|series)/)[^/]+/[^/]+/"""), "$1***/***/")
            .replace(Regex("""(username|password)=[^&]*"""), "$1=***")
            // Xtream links without "/live": http://host:port/user/pass/123.ts
            .replace(Regex("""^(https?://[^/]+)/(?!\*\*\*)[^/]+/[^/]+/(\d+(?:\.[A-Za-z0-9]+)?(?:\?.*)?)$"""), "$1/***/***/$2")
}
