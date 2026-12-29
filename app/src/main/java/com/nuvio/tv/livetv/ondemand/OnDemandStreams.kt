package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.livetv.model.SourceLookupReport
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

// Made once: making a pattern is slow, and these were made again on every call.
private val NAMED_4K = Regex("""\b(4k|uhd|2160p)\b""")
private val NAMED_FULL_HD = Regex("""\b(fhd|1080p)\b""")
private val NAMED_HD = Regex("""\b(hd|720p)\b""")
private val NAMED_SD = Regex("""\b(sd|480p)\b""")
private val NAMED_HEVC = Regex("""\b(hevc|x265|h265)\b""")
private val NOT_LETTERS_OR_DIGITS = Regex("""[^\p{L}\p{N}]+""")

@EntryPoint
@InstallIn(SingletonComponent::class)
interface OnDemandEntryPoint {
    fun onDemandRepository(): OnDemandRepository
    fun tmdbService(): TmdbService
    fun liveTvPreferences(): com.nuvio.tv.livetv.data.LiveTvPreferences
}

fun onDemandRepository(context: Context): OnDemandRepository =
    EntryPointAccessors.fromApplication(context.applicationContext, OnDemandEntryPoint::class.java).onDemandRepository()

/**
 * Adds a "Watch On Demand" group to the streams Nuvio finds for a movie or episode, when one of
 * your IPTV providers has it. It shows up next to your addon and debrid streams.
 */
object OnDemandStreams {
    /** The label for the provider's copies in Nuvio's stream list. */
    const val GROUP_NAME = "📡 On Demand"

    /** The group label as the stream picker shows it, in the app's language. */
    fun groupDisplayName(context: Context): String =
        context.withAppLocale().getString(com.nuvio.tv.R.string.iptv_od_streams_group)

    /** Binge group for every provider copy: the next episode is picked from your provider too. */
    const val BINGE_GROUP = "nuvio-iptv-on-demand"

    /**
     * True while provider movies/series are imported and offered in Nuvio's stream list. Nuvio
     * greys out Play ("Playback unavailable") when none of your addons can stream a title (for
     * example shows without an IMDb id); with On Demand on, your provider may still have it.
     */
    @Volatile
    var offeredInStreams: Boolean = false

    /** Auto-play may pick your provider's copy (set on, and its tab is first). */
    @Volatile
    var autoPlayAllowed: Boolean = false

    /**
     * Which On Demand title each provider copy in the stream list is, so the download list can hand
     * it to the On Demand downloader (it rechecks visibility, parental locks and the provider login).
     * Memory only, newest few hundred: a copy's link can hold the provider login.
     */
    private val copies = object : LinkedHashMap<String, PlaylistDownloadPick>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaylistDownloadPick>?) = size > 300
    }

    /** The On Demand title to download for one of your provider's copies, or null for any other stream. */
    internal fun downloadPick(stream: Stream): PlaylistDownloadPick? {
        if (stream.addonName != GROUP_NAME) return null
        val url = stream.url ?: return null
        return synchronized(copies) { copies[url] }
    }

    /** Where the On Demand tab goes ("FIRST", "AFTER_FIRST" or "LAST"), kept up to date from settings. */
    @Volatile
    var tabPosition: String = "LAST"

    /** Puts the On Demand tab in its place, after Nuvio has ordered the addon tabs. */
    fun placeTab(ordered: List<AddonStreams>, mine: AddonStreams): List<AddonStreams> = place(ordered, mine, tabPosition)

    /** Puts the On Demand group where it's set to go: first, after the first addon, or last. */
    private fun place(groups: List<AddonStreams>, mine: AddonStreams, position: String): List<AddonStreams> = when (position) {
        "FIRST" -> listOf(mine) + groups
        "AFTER_FIRST" -> groups.take(1) + mine + groups.drop(1)
        else -> groups + mine
    }

    fun withOnDemand(
        context: Context,
        source: Flow<NetworkResult<List<AddonStreams>>>,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        title: String,
        year: String?
    ): Flow<NetworkResult<List<AddonStreams>>> {
        val entry = runCatching {
            EntryPointAccessors.fromApplication(context.applicationContext, OnDemandEntryPoint::class.java)
        }.getOrNull() ?: return source
        // Your provider's copies, and where they go in the list (their tab, left to right): set
        // in Live TV settings, last by default. The picker shows the translated group name;
        // the stable key stays GROUP_NAME for the comparisons.
        val displayName = groupDisplayName(context)
        val onDemand = flow {
            emit(emptyList<Stream>() to "LAST")
            val position = runCatching { entry.liveTvPreferences().settings.first().onDemandStreamsPosition }.getOrDefault("LAST")
            val found = runCatching { lookup(entry, type, videoId, season, episode, title, year, displayName) }.getOrDefault(emptyList())
            if (found.isNotEmpty()) emit(found to position)
        }
        val label = SourceLookupReport.label(type, season, episode)
        return combineResults(source, onDemand, displayName) { reason ->
            SourceLookupReport.record(label, "On Demand only: $reason")
        }
    }

    internal fun combineResults(
        source: Flow<NetworkResult<List<AddonStreams>>>,
        onDemand: Flow<Pair<List<Stream>, String>>,
        groupDisplayName: String = GROUP_NAME,
        reportOnDemandOnly: (String) -> Unit
    ): Flow<NetworkResult<List<AddonStreams>>> = flow {
        var previousReason: String? = null
        emitAll(combine(source, onDemand) { result, (extra, position) ->
            val reason = when {
                extra.isEmpty() -> null
                result is NetworkResult.Error -> "source search returned an error"
                result is NetworkResult.Success && result.data.all { it.streams.isEmpty() } -> "source search returned no streams"
                else -> null
            }
            if (reason != null && reason != previousReason) reportOnDemandOnly(reason)
            previousReason = reason
            when {
                extra.isEmpty() -> result
                result is NetworkResult.Success -> NetworkResult.Success(place(result.data, AddonStreams(groupDisplayName, null, extra), position))
                result is NetworkResult.Error -> NetworkResult.Success(listOf(AddonStreams(groupDisplayName, null, extra)))
                else -> result
            }
        })
    }

    private suspend fun lookup(
        entry: OnDemandEntryPoint,
        type: String,
        videoId: String,
        season: Int?,
        episode: Int?,
        title: String,
        year: String?,
        groupDisplayName: String = GROUP_NAME
    ): List<Stream> {
        val show = runCatching { entry.liveTvPreferences().settings.first().let { it.onDemandInStreams && it.onDemandEnabled } }.getOrDefault(true)
        if (!show) return emptyList()
        val repo = entry.onDemandRepository()
        repo.start()
        // Looked up now if the start-up check hasn't got to it yet (it used to mean "none").
        if (!repo.contentReady()) return emptyList()
        val base = videoId.substringBefore(':')
        val tmdbId = when {
            base.startsWith("tmdb", ignoreCase = true) -> videoId.substringAfter("tmdb:").substringBefore(':').takeIf { it.all(Char::isDigit) }
            base.startsWith("tt") -> runCatching {
                entry.tmdbService().imdbToTmdb(base, if (type.equals("movie", true)) "movie" else "tv")?.toString()
            }.getOrNull()
            else -> null
        }
        val sources = repo.sourcesFor(type, tmdbId, title, year?.take(4)?.toIntOrNull(), season, episode)
        synchronized(copies) {
            sources.filter { it.uid.isNotEmpty() }.forEach { s ->
                copies[s.url] = PlaylistDownloadPick(s.uid, s.season, s.episode, s.episodeId)
            }
        }
        return sources.map { s ->
            val t = s.tech
            // The provider's file info when it sends it, otherwise the quality written in the title.
            val quality = t?.quality ?: nameQuality(s.title)
            Stream(
                name = listOfNotNull(groupDisplayName, quality).joinToString("\n"),
                title = s.label,
                description = describe(s, quality),
                url = s.url,
                ytId = null,
                infoHash = null,
                fileIdx = null,
                externalUrl = null,
                behaviorHints = StreamBehaviorHints(
                    notWebReady = if (s.headers.isEmpty()) null else true,
                    // The same for every episode from your provider: Nuvio's "next episode from the
                    // same source" then carries on with your provider's copy automatically.
                    bingeGroup = BINGE_GROUP,
                    countryWhitelist = null,
                    proxyHeaders = if (s.headers.isEmpty()) null else ProxyHeaders(request = s.headers, response = null),
                    videoSize = t?.estimatedBytes,
                    // A release-style name, so Nuvio's own badge rules (4K, HEVC, HDR, 5.1…)
                    // recognise the stream the same way they do addon streams.
                    filename = releaseName(s, quality)
                ),
                addonName = GROUP_NAME,
                addonLogo = null,
                quality = quality,
                qualityValue = t?.height ?: when (quality) { "4K" -> 2160; "1080p" -> 1080; "720p" -> 720; "SD" -> 480; else -> -1 }
            )
        }
    }

    /**
     * The card text, laid out like popular stream addons:
     *   🎬 Obsession (2025)
     *   💾 ~5.4 GB | 🗣 English | 📡 My provider
     *   🎞 4K · HEVC · Dolby Vision · 23.98 fps  🔊 E-AC3 5.1
     */
    /** "4K", "1080p", "720p" or "SD" from a provider's title ("4K-D+ - …", "… FHD", "… 720p"). */
    private fun nameQuality(name: String): String? {
        val n = name.lowercase()
        return when {
            NAMED_4K.containsMatchIn(n) -> "4K"
            NAMED_FULL_HD.containsMatchIn(n) -> "1080p"
            NAMED_HD.containsMatchIn(n) -> "720p"
            NAMED_SD.containsMatchIn(n) -> "SD"
            else -> null
        }
    }

    /** "HEVC" when the title says so (used only when the provider sends no file info). */
    private fun nameCodec(name: String): String? =
        "HEVC".takeIf { NAMED_HEVC.containsMatchIn(name.lowercase()) }

    private fun describe(s: OnDemandRepository.OnDemandSource, quality: String?): String {
        val t = s.tech
        val head = "🎬 " + s.title + (s.year?.let { " ($it)" } ?: "") + (s.episodeTag?.let { " · $it" } ?: "")
        val line2 = listOfNotNull(
            t?.estimatedBytes?.let { "💾 ~" + formatSize(it) },
            t?.language?.let { "🗣 $it" },
            "📡 ${s.providerName}"
        ).joinToString(" | ")
        val video = listOfNotNull(
            quality,
            t?.videoCodec?.let { codecName(it) } ?: nameCodec(s.title),
            t?.hdr,
            t?.fps?.let { "%.2f fps".format(it).replace(".00", "") }
        ).joinToString(" · ")
        val audio = listOfNotNull(t?.audioCodec?.let { codecName(it) }, t?.channels?.let { channelsName(it) }).joinToString(" ")
        val line3 = listOfNotNull(
            video.takeIf { it.isNotBlank() }?.let { "🎞 $it" },
            audio.takeIf { it.isNotBlank() }?.let { "🔊 $it" },
            t?.durationSecs?.let { "⏱ ${it / 3600}h ${(it % 3600) / 60}m" }
        ).joinToString("  ")
        return listOf(head, line2, line3).filter { it.isNotBlank() }.joinToString("\n")
    }

    /** e.g. "Obsession.2025.2160p.HEVC.DV.EAC3.5.1.mkv" */
    private fun releaseName(s: OnDemandRepository.OnDemandSource, quality: String?): String {
        val t = s.tech
        val res = when (quality) { "4K" -> "2160p"; "1080p" -> "1080p"; "720p" -> "720p"; "SD" -> "480p"; else -> null }
        val hdr = when (t?.hdr) { "Dolby Vision" -> "DV"; "HDR10" -> "HDR10"; "HLG" -> "HLG"; else -> null }
        return listOfNotNull(
            s.title.replace(NOT_LETTERS_OR_DIGITS, ".").trim('.'),
            s.year?.toString(),
            s.episodeTag,
            res,
            t?.videoCodec?.let { codecName(it) } ?: nameCodec(s.title),
            hdr,
            t?.audioCodec?.let { codecName(it) },
            t?.channels?.let { channelsName(it) }
        ).joinToString(".") + "." + (s.ext ?: "mp4")
    }

    private fun codecName(c: String): String = when (c.lowercase()) {
        "hevc", "h265" -> "HEVC"
        "h264", "avc" -> "H.264"
        "av1" -> "AV1"
        "vp9" -> "VP9"
        "mpeg2video" -> "MPEG-2"
        "eac3" -> "E-AC3"
        "ac3" -> "AC3"
        "truehd" -> "TrueHD"
        "dts" -> "DTS"
        "aac" -> "AAC"
        "flac" -> "FLAC"
        "opus" -> "Opus"
        "mp3" -> "MP3"
        else -> c.uppercase()
    }

    private fun channelsName(n: Int): String = when (n) {
        1 -> "Mono"; 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> "${n}ch"
    }

    private fun formatSize(bytes: Long): String {
        val gb = bytes / 1_000_000_000.0
        return if (gb >= 1) "%.1f GB".format(gb) else "%d MB".format(bytes / 1_000_000)
    }
}
