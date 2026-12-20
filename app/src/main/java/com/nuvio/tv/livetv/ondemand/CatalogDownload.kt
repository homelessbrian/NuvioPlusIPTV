package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamClientResolve
import com.nuvio.tv.domain.model.StreamClientResolveRaw
import com.nuvio.tv.domain.model.StreamClientResolveStream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.domain.model.StreamDebridCacheStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Credentials
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The source the viewer picked in Streams. Only the needed fields enter the protected store. */
internal data class CatalogDownloadPick(
    val videoId: String,
    val title: String,
    val season: Int?,
    val episode: Int?,
    val stream: Stream,
    val episodeTitle: String? = null,
    val poster: String? = null,
    /** The episode's own picture, for its row in the show's folder. */
    val still: String? = null,
    val year: Int? = null,
    /** The title's id ("tt123"), for saving its place when the download is played. */
    val contentId: String? = null,
) {
    val displayTitle: String get() {
        val episodeNumber = episode ?: return title
        val number = if (season == null) "E$episodeNumber" else "S$season E$episodeNumber"
        val name = episodeTitle?.trim()?.takeIf { it.isNotEmpty() } ?: return "$title · $number"
        return "$title · $number · $name"
    }

    override fun toString() = "CatalogDownloadPick(<redacted>)"
}

@Serializable
internal sealed class CatalogDownloadSource {
    /** Sources opened through the viewer's debrid account when the download starts, like playback does. */
    sealed interface Resolved {
        fun stream(): Stream
    }

    @Serializable
    @SerialName("http")
    data class Http(val url: String, val headers: Map<String, String> = emptyMap()) : CatalogDownloadSource() {
        override fun toString() = "Http(<redacted>)"
    }

    /** Keep the instructions for choosing a file so an expired debrid URL can be resolved again. */
    @Serializable
    @SerialName("debrid")
    data class Debrid(
        val service: String,
        val infoHash: String?,
        val magnetUri: String?,
        val sources: List<String>? = null,
        val fileIdx: Int? = null,
        val filename: String? = null,
        val rawFilename: String? = null,
        val season: Int? = null,
        val episode: Int? = null,
    ) : CatalogDownloadSource(), Resolved {
        override fun stream(): Stream = Stream(
            name = null, title = null, description = null, url = null, ytId = null, infoHash = null,
            fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "", addonLogo = null,
            clientResolve = StreamClientResolve(
                type = "debrid", infoHash = infoHash, fileIdx = fileIdx, magnetUri = magnetUri,
                sources = sources, torrentName = null, filename = filename, mediaType = null,
                mediaId = null, mediaOnlyId = null, title = null, season = season, episode = episode,
                service = service, serviceIndex = null, serviceExtension = null, isCached = true,
                stream = rawFilename?.let {
                    StreamClientResolveStream(StreamClientResolveRaw(null, it, null, null, null, null, null, null))
                },
            ),
        )

        override fun toString() = "Debrid(<redacted>)"
    }

    /**
     * A plain torrent result the viewer's own debrid account (Settings > Debrid) had cached when it
     * was picked. Played the same way: the account turns it into a file link when the download starts.
     */
    @Serializable
    @SerialName("torrent")
    data class Torrent(
        val infoHash: String?,
        val magnetUri: String?,
        val sources: List<String>? = null,
        val fileIdx: Int? = null,
        val filename: String? = null,
        val providerId: String,
        val providerName: String = "",
    ) : CatalogDownloadSource(), Resolved {
        override fun stream(): Stream = Stream(
            name = null, title = null, description = null, url = magnetUri, ytId = null, infoHash = infoHash,
            fileIdx = fileIdx, externalUrl = null,
            behaviorHints = filename?.let {
                StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = null, filename = it)
            },
            addonName = "", addonLogo = null, sources = sources,
            debridCacheStatus = StreamDebridCacheStatus(providerId, providerName, StreamDebridCacheState.CACHED),
        )

        override fun toString() = "Torrent(<redacted>)"
    }

    /**
     * A NuTube (YouTube) video: YouTube keeps the picture and the sound in two files, so both are
     * downloaded and put together into one MP4. The links were looked up in NuTube when Download was
     * picked; YouTube stops honouring them after a few hours.
     */
    @Serializable
    @SerialName("youtube")
    data class YouTube(
        val videoId: String,
        val height: Int,
        val video: VideoStreamPart,
        val audio: VideoStreamPart,
        val userAgent: String = "",
    ) : CatalogDownloadSource() {
        override fun toString() = "YouTube(<redacted>)"
    }

    /** A Music song: one sound file ([extension] says what kind), saved as it is. Its link was looked up when Download was picked. */
    @Serializable
    @SerialName("song")
    data class Song(
        val videoId: String,
        val audio: VideoStreamPart,
        val extension: String,
        val userAgent: String = "",
    ) : CatalogDownloadSource() {
        override fun toString() = "Song(<redacted>)"
    }
}

/** One of a NuTube video's two files (the picture or the sound): its link and size (0 when YouTube didn't say). */
@Serializable
internal data class VideoStreamPart(val url: String, val bytes: Long = 0) {
    override fun toString() = "VideoStreamPart(<redacted>)"
}

/** A Music song picked to download, with what Music › Local shows for it. */
internal data class SongDownloadPick(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String?,
    val thumbnail: String?,
    val songData: String,
    val source: CatalogDownloadSource.Song,
) {
    override fun toString() = "SongDownloadPick(<redacted>)"
}

/** A NuTube video picked to download, with what the Downloads page shows for it. */
internal data class VideoDownloadPick(
    val videoId: String,
    val title: String,
    val channel: String,
    val channelId: String?,
    val thumbnail: String?,
    val durationSec: Int,
    val source: CatalogDownloadSource.YouTube,
) {
    override fun toString() = "VideoDownloadPick(<redacted>)"
}

internal fun canDownloadCatalogStream(stream: Stream): Boolean = catalogDownloadSource(stream) != null

internal fun catalogDownloadSource(stream: Stream): CatalogDownloadSource? {
    // IPTV sources use the playlist downloader to recheck parental protection and provider identity.
    if (stream.addonName == OnDemandStreams.GROUP_NAME || stream.behaviorHints?.bingeGroup == OnDemandStreams.BINGE_GROUP ||
        stream.isYouTube() || stream.isUsenet() || stream.isExternal() || stream.serverTarget != null
    ) return null
    // Cached torrents play through the viewer's debrid account; downloads use the same account.
    if (stream.needsLocalDebridResolve()) {
        val cache = stream.debridCacheStatus?.takeIf { it.state == StreamDebridCacheState.CACHED } ?: return null
        val hash = stream.getEffectiveInfoHash()?.trim()?.takeIf { it.isNotEmpty() }
        val magnet = stream.torrentMagnetUri()?.trim()?.takeIf { it.isNotEmpty() }
        if (hash == null && magnet == null) return null
        return CatalogDownloadSource.Torrent(
            infoHash = hash,
            magnetUri = magnet,
            sources = stream.sources,
            fileIdx = stream.getEffectiveFileIdx(),
            filename = stream.behaviorHints?.filename,
            providerId = cache.providerId,
            providerName = cache.providerName,
        )
    }
    stream.url?.let { url ->
        return catalogDirectDownload(url, stream.behaviorHints?.proxyHeaders?.request.orEmpty())
    }
    val resolve = stream.clientResolve ?: return null
    val service = resolve.service ?: return null
    if (!stream.isDirectDebrid() || stream.getStreamUrl() != null ||
        (resolve.infoHash.isNullOrBlank() && resolve.magnetUri.isNullOrBlank())
    ) return null
    return CatalogDownloadSource.Debrid(
        service = service,
        infoHash = resolve.infoHash,
        magnetUri = resolve.magnetUri,
        sources = resolve.sources,
        fileIdx = resolve.fileIdx,
        filename = resolve.filename,
        rawFilename = resolve.stream?.raw?.filename,
        season = resolve.season,
        episode = resolve.episode,
    )
}

internal fun catalogDirectDownload(url: String, headers: Map<String, String>): CatalogDownloadSource.Http? {
    val target = url.trim().toHttpUrlOrNull()?.takeIf(HttpUrl::isCatalogFile) ?: return null
    val clean = target.newBuilder().username("").password("").fragment(null).build()
    val savedHeaders = safeCatalogDownloadHeaders(headers).toMutableMap()
    if ((target.username.isNotEmpty() || target.password.isNotEmpty()) &&
        savedHeaders.keys.none { it.equals("Authorization", ignoreCase = true) }
    ) savedHeaders["Authorization"] = Credentials.basic(target.username, target.password, Charsets.UTF_8)
    return CatalogDownloadSource.Http(clean.toString(), savedHeaders)
}

private fun HttpUrl.isCatalogFile(): Boolean =
    !vodIsManifest(encodedPath, "") && !host.endsWith(".localhost") && host != "localhost" &&
        !host.startsWith("127.") && host != "::1" && host != "0.0.0.0" &&
        listOf("youtube.com", "youtube-nocookie.com", "youtu.be").none { host == it || host.endsWith(".$it") }

private val downloadRequestHeaders = setOf(
    "accept", "accept-language", "authorization", "cookie", "origin", "referer", "user-agent",
    "x-api-key", "x-auth-token", "x-device-id", "x-emby-token", "x-jellyfin-token", "x-plex-token", "x-token",
)

/** Retain provider authentication and negotiation. The downloader owns framing and byte ranges. */
internal fun safeCatalogDownloadHeaders(headers: Map<String, String>): Map<String, String> {
    val connectionHeaders = headers.entries.firstOrNull { it.key.equals("Connection", ignoreCase = true) }
        ?.value?.split(',')?.mapTo(HashSet()) { it.trim().lowercase() }.orEmpty()
    val builder = Headers.Builder()
    headers.forEach { (rawName, value) ->
        val name = rawName.trim()
        val lower = name.lowercase()
        if (lower in downloadRequestHeaders && lower !in connectionHeaders && value.isNotBlank()) {
            runCatching { builder.set(name, value.trim()) }
        }
    }
    val valid = builder.build()
    return (0 until valid.size).associate { valid.name(it) to valid.value(it) }
}
