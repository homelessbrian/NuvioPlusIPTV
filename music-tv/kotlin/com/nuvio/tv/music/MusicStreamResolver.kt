/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicStreamResolver.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.R
import androidx.annotation.StringRes
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MimeTypes
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData
import com.nuvio.tv.youtube.PlaybackFormats
import com.nuvio.tv.youtube.YouTubeAccountScopes
import com.nuvio.tv.youtube.YouTubeLinks
import com.nuvio.tv.youtube.YouTubeMpdServer
import com.nuvio.tv.youtube.client
import java.util.concurrent.ConcurrentHashMap

/** A stream URL for one track, resolved through the YouTube engine this app already ships. */
data class ResolvedMusicStream(
    val videoId: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    /** The addon that served this stream, when it came from one; null for YouTube. */
    val sourceName: String? = null,
    val lookedUpAt: Long = SystemClock.elapsedRealtime(),
    val refreshable: Boolean = false,
    /** InnerTube playback client that produced this stream (used to switch away on 403). */
    val clientName: String? = null,
    /** Clients whose links for this track were refused before these ones; new links skip them too. */
    val refused: Set<String> = emptySet(),
) {
    /** YouTube's stream links stop working after a few hours. */
    val isFresh: Boolean get() = SystemClock.elapsedRealtime() - lookedUpAt < 20 * 60 * 1000L
}

/**
 * Resolves audio streams for the Music section.
 *
 * The section's catalogue and search results come from BitChord's InnerTube client (the files
 * under `com.music.bitchord`, ported under GPL-3.0). Playback stays on Nuvio's own YouTube
 * engine so the app keeps one sign-in, one set of client fallbacks and the same stream handling
 * as the YouTube section.
 */
class MusicStreamResolverStore internal constructor(private val library: MusicRuntime) {
    private val TAG = "MusicStream"
    private val MAX_CLIENT_SWITCHES = 5
    /** Addon URLs are signed by their server; assume a shorter life than YouTube's. */
    private val ADDON_STREAM_TTL_MS = 4 * 60 * 1000L

    /**
     * Clients whose plain stream URLs usually answer 403. The engine steps through the others
     * when one of these comes back without playable formats.
     */
    private val BROKEN_CLIENTS = setOf(
        "WEB", "WEB_CREATOR", "WEB_REMIX", "WEB_EMBEDDED_PLAYER", "MWEB",
        "ANDROID_VR", "iOS", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
    )

    private val cache = ConcurrentHashMap<String, ResolvedMusicStream>()

    @Volatile
    private var initialized = false

    @Volatile
    private var appContext: Context? = null

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app
        // MediaServiceCore reads its prefs through this singleton, so it must exist first.
        GlobalPreferences.instance(app)
        runCatching { com.nuvio.tv.youtube.YouTubeContentRegion.apply(app) }
        runCatching {
            // VLC's adaptive HLS path crashes on YouTube manifests; same guard as the YouTube tab.
            MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, false)
        }
        YouTubeMpdServer.attach(app.cacheDir)
        initialized = true
    }

    /** A cached, still-valid stream for [videoId], if there is one. */
    fun cached(videoId: String): ResolvedMusicStream? =
        cache[videoId]?.takeIf { stream ->
            val ttl = if (MusicAddonRegistry.isAddonTrack(videoId)) {
                ADDON_STREAM_TTL_MS
            } else {
                20 * 60 * 1000L
            }
            SystemClock.elapsedRealtime() - stream.lookedUpAt < ttl
        }

    /** Blocking; call from an IO dispatcher. */
    fun resolve(videoId: String): ResolvedMusicStream {
        cached(videoId)?.let { return it }
        if (MusicAddonRegistry.isAddonTrack(videoId)) return resolveAddon(videoId)
        return resolveYouTube(videoId, refresh = false)
    }

    internal fun refreshPlayback(stream: ResolvedMusicStream): ResolvedMusicStream? {
        if (!stream.refreshable || !library.job.isActive) return null
        cache.remove(stream.videoId, stream)
        return resolveYouTube(
            stream.videoId, refresh = true, avoidClients = stream.refused + setOfNotNull(stream.clientName)
        ).takeIf { it.refreshable }
    }

    private fun resolveYouTube(videoId: String, refresh: Boolean, avoidClients: Set<String> = emptySet()): ResolvedMusicStream {
        val context = appContext ?: error("MusicStreamResolver.init() has not been called")
        // Music has its own YouTube sign-in. Make the engine hold Music's profiles before asking
        // for the stream; otherwise it resolves with whichever profile NuTube used last.
        val manager = YouTubeAccountScopes.engine(context, library.account)

        if (refresh) PlaybackFormats.forgetLastFormat()
        if (avoidClients.isNotEmpty()) runCatching { manager.switchNextClientNow() }
        else {
            YouTubeLinks.start(context)
            runCatching { manager.resetPlaybackClient() }
        }
        var info = manager.mediaItemService.getFormatInfoObserve(videoId).blockingFirst()
        var avoidedFallback: MediaItemFormatInfo? = null
        var attempts = 0
        while (attempts < com.nuvio.tv.youtube.maxClientSwitches(avoidClients)) {
            val ok = playable(info)
            val avoided = ok && info.client in avoidClients
            if (avoided && avoidedFallback == null) avoidedFallback = info
            if (ok && !avoided) break
            attempts++
            Log.i(TAG, "client ${info.clientInfo?.clientName} unusable for $videoId (avoid=$avoidClients); switching")
            runCatching { manager.switchNextClientNow() }
            info = manager.mediaItemService.getFormatInfoObserve(videoId).blockingFirst()
        }
        if ((!playable(info) || info.client in avoidClients) && avoidedFallback != null) {
            info = avoidedFallback
        }
        if (avoidClients.isNotEmpty()) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Music: switched client from ${avoidClients.joinToString()} to ${info.client ?: "unknown"}"
            )
        }
        // Music's sound is a video's sound: YouTube refuses the same clients.
        if (avoidClients.isNotEmpty() && info.client !in avoidClients) YouTubeLinks.worked(context, info.client)
        if (info.isUnplayable) {
            error(friendlyReason(info.playabilityReason))
        }

        val localDashUrl = dashUrl(videoId, info)
        val hlsUrl = if (localDashUrl == null) info.hlsManifestUrl else null
        val url = localDashUrl
            ?: hlsUrl
            ?: info.dashManifestUrl
            ?: info.urlFormats?.firstOrNull()?.url
            ?: error(text(R.string.music_track_no_stream))
        val mimeType = when {
            localDashUrl != null || url == info.dashManifestUrl -> "application/dash+xml"
            hlsUrl != null || url.contains(".m3u8", ignoreCase = true) -> "application/x-mpegURL"
            url.contains(".m4a", ignoreCase = true) || url.contains(".mp4", ignoreCase = true) ->
                "audio/mp4"
            url.contains(".webm", ignoreCase = true) -> "audio/webm"
            else -> null
        }

        val headers = info.clientInfo?.userAgent?.takeIf { it.isNotBlank() }
            ?.let { mapOf("User-Agent" to it) }
            .orEmpty()

        Log.i(
            TAG,
            "resolved $videoId client=${info.clientInfo?.clientName} " +
                "dash=${info.containsDashFormats()} hls=${info.containsHlsUrl()}"
        )
        // The temporary media cache keys generated MPDs by URI, even when their signed
        // segment URLs have changed. The in-memory server reads only the path.
        val address = if (refresh && localDashUrl != null) "$url?refresh=${SystemClock.elapsedRealtime()}" else url
        val resolved = ResolvedMusicStream(
            videoId, address, headers, mimeType,
            refreshable = !info.isLive,
            clientName = info.client,
            refused = avoidClients,
        )
        if (cache.size >= 64) cache.clear()
        cache[videoId] = resolved
        return resolved
    }

    /**
     * The one sound file to save for [videoId] when it's downloaded: YouTube's best AAC (M4A) track at or under
     * [maxKbps] (Opus/WebM when there's no AAC), or an add-on's own file. Blocking; call from an IO dispatcher.
     */
    internal fun downloadSource(videoId: String, maxKbps: Int): com.nuvio.tv.livetv.ondemand.CatalogDownloadSource.Song {
        if (MusicAddonRegistry.isAddonTrack(videoId)) {
            val stream = MusicAddonRegistry.resolveStream(videoId).getOrThrow()
            val mime = stream.resolvedMimeType().orEmpty().lowercase()
            val ext = when {
                mime == "audio/flac" -> "flac"
                mime == "audio/mpeg" -> "mp3"
                mime == "audio/mp4" -> "m4a"
                mime == "audio/ogg" -> "ogg"
                mime == "audio/wav" -> "wav"
                else -> null
            } ?: error(text(R.string.music_download_cannot))
            return com.nuvio.tv.livetv.ondemand.CatalogDownloadSource.Song(
                videoId, com.nuvio.tv.livetv.ondemand.VideoStreamPart(stream.url), ext,
            )
        }
        val context = appContext ?: error("MusicStreamResolver.init() has not been called")
        val manager = YouTubeAccountScopes.engine(context, library.account)
        YouTubeLinks.start(context)
        runCatching { manager.resetPlaybackClient() }
        var info = manager.mediaItemService.getFormatInfoObserve(videoId).blockingFirst()
        var attempts = 0
        while (!playable(info) && attempts++ < MAX_CLIENT_SWITCHES) {
            runCatching { manager.switchNextClientNow() }
            info = manager.mediaItemService.getFormatInfoObserve(videoId).blockingFirst()
        }
        if (info.isUnplayable) error(friendlyReason(info.playabilityReason))
        if (info.isLive) error(text(R.string.music_download_live))
        fun com.liskovsoft.mediaserviceinterfaces.data.MediaFormat.link(): String? =
            url?.takeIf { it.startsWith("https://") && formatType == com.liskovsoft.mediaserviceinterfaces.data.MediaFormat.FORMAT_TYPE_DASH }
        fun com.liskovsoft.mediaserviceinterfaces.data.MediaFormat.kbps(): Int = (bitrate?.toLongOrNull() ?: 0L).div(1000L).toInt()
        val sounds = info.adaptiveFormats.orEmpty().filter { it.link() != null && it.mimeType.orEmpty().lowercase().startsWith("audio/") && !it.isDrc }
        // The song's own language track (YouTube marks it ".4"), else the one with none.
        val own = sounds.filter { it.audioTrackId?.endsWith(".4") == true }
            .ifEmpty { sounds.filter { it.audioTrackId.isNullOrBlank() } }
            .ifEmpty { sounds }
        fun best(list: List<com.liskovsoft.mediaserviceinterfaces.data.MediaFormat>) =
            list.filter { maxKbps <= 0 || it.kbps() <= maxKbps }.maxByOrNull { it.kbps() } ?: list.minByOrNull { it.kbps() }
        val aac = own.filter { "mp4a" in it.mimeType.orEmpty().lowercase() }
        val pick = best(aac) ?: best(own) ?: error(text(R.string.music_download_cannot))
        val ext = if (pick.mimeType.orEmpty().lowercase().startsWith("audio/mp4")) "m4a" else "webm"
        return com.nuvio.tv.livetv.ondemand.CatalogDownloadSource.Song(
            videoId = videoId,
            audio = com.nuvio.tv.livetv.ondemand.VideoStreamPart(checkNotNull(pick.link()), pick.clen?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L),
            extension = ext,
            userAgent = info.clientInfo?.userAgent.orEmpty(),
        )
    }

    /** Drops every cached stream; used when playback keeps failing. */
    fun clearCache() = cache.clear()

    /**
     * Asks the addon that produced this row for its stream. The addon owns the URL and we cache
     * it exactly like a YouTube resolution, so repeated plays of the same row are free.
     */
    private fun resolveAddon(videoId: String): ResolvedMusicStream {
        val stream = MusicAddonRegistry.resolveStream(videoId).getOrThrow()
        val resolved = ResolvedMusicStream(
            videoId = videoId,
            url = stream.url,
            mimeType = stream.resolvedMimeType(),
            sourceName = stream.sourceName
        )
        if (cache.size >= 64) cache.clear()
        cache[videoId] = resolved
        return resolved
    }

    private fun playable(info: MediaItemFormatInfo): Boolean {
        if (info.isUnplayable) return false
        if (!info.isLive && info.clientInfo?.clientName in BROKEN_CLIENTS) return false
        if (info.isLive) {
            return info.containsHlsUrl() || !info.dashManifestUrl.isNullOrBlank() || info.containsUrlFormats()
        }
        return info.containsDashFormats()
    }

    /**
     * Nuvio's local DASH manifest: it is generated by the engine, held by [YouTubeMpdServer] and
     * served over loopback, which is the only way to hand ExoPlayer a manifest too large for a
     * route.
     */
    private fun dashUrl(videoId: String, info: MediaItemFormatInfo): String? {
        if (!info.containsDashFormats()) return null
        val mpd = runCatching { info.createMpdStream()?.use { it.readBytes() } }.getOrNull()
        if (mpd == null || mpd.isEmpty()) return null
        // A dynamic manifest needs an availability time the DASH engine doesn't get; leave live
        // audio to HLS.
        if (mpd.toString(Charsets.UTF_8).contains("type=\"dynamic\"")) return null
        return runCatching { YouTubeMpdServer.publish(videoId, mpd, info.visitorCookie) }.getOrNull()
    }

    private fun text(@StringRes id: Int): String =
        checkNotNull(appContext) { "MusicStreamResolver.init() has not been called" }.withAppLocale().getString(id)

    private fun friendlyReason(reason: String?): String {
        val r = reason.orEmpty().lowercase()
        return when {
            "age" in r || "confirm your age" in r || "inappropriate" in r ->
                text(R.string.music_track_age_restricted)
            "country" in r || "region" in r || "location" in r ->
                text(R.string.music_track_not_in_country)
            "private" in r -> text(R.string.music_track_private)
            "copyright" in r -> text(R.string.music_track_copyright)
            "removed" in r || "terminated" in r || "no longer available" in r || "unavailable" in r ->
                text(R.string.music_track_removed)
            "sign in" in r -> text(R.string.music_track_sign_in)
            reason.isNullOrBlank() -> text(R.string.music_track_cannot_play)
            else -> reason
        }
    }
}
