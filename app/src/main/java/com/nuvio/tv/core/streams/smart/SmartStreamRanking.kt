package com.nuvio.tv.core.streams.smart

import com.nuvio.tv.domain.model.Stream
import kotlin.math.log2
import kotlin.math.min

internal data class SmartRankedStream(
    val stream: Stream,
    val info: SmartStreamInfo,
    val score: Double,
    val index: Int,
)

/**
 * TV port of NuvioMobile-Enhanced's SmartStreamRanking.
 * Filters streams by resolution, HDR, codec, audio, source, max size, instant/cached status,
 * and low-quality (CAM/TS/SCR) flags, and optionally ranks them by Best Match / Quality / Size.
 */
internal object SmartStreamRanking {
    fun runtimeSeconds(runtimeMinutes: Int?, isEpisode: Boolean): Int =
        runtimeMinutes?.takeIf { it > 0 }?.times(60) ?: if (isEpisode) 45 * 60 else 120 * 60

    fun apply(
        streams: List<Stream>,
        settings: SmartStreamSettings,
        runtimeMinutes: Int?,
        isEpisode: Boolean,
        connectionMbps: Double? = null,
    ): List<Stream> {
        if (streams.isEmpty()) return streams
        val filters = settings.filters
        val needSorting = settings.sortMode != SmartSortMode.SOURCE_ORDER
        val needFiltering = filters.hasRestrictions
        if (!needSorting && !needFiltering) return streams

        val runtimeSec = runtimeSeconds(runtimeMinutes, isEpisode)
        val searchTokens = filters.searchQuery.trim().lowercase()
            .split(Regex("\\s+")).filter { it.isNotEmpty() }
        val ranked = streams.mapIndexedNotNull { index, stream ->
            if (searchTokens.isNotEmpty() && !matchesSearch(stream, searchTokens)) return@mapIndexedNotNull null
            val info = SmartStreamQuality.cached(stream)
            if (needFiltering && !matches(info, filters)) return@mapIndexedNotNull null
            val score = if (settings.sortMode == SmartSortMode.BEST_MATCH ||
                settings.sortMode == SmartSortMode.SMALLEST_FILE ||
                settings.sortMode == SmartSortMode.LARGEST_FILE
            ) {
                score(info, runtimeSec, connectionMbps)
            } else {
                0.0
            }
            SmartRankedStream(stream, info, score, index)
        }

        if (!needSorting) return ranked.map { it.stream }
        return sorted(ranked, settings.sortMode).map { it.stream }
    }

    internal fun matchesSearch(stream: Stream, tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return true
        val haystack = buildString {
            append(stream.addonGroupName).append(' ')
            stream.name?.let { append(it).append(' ') }
            stream.title?.let { append(it).append(' ') }
            stream.description?.let { append(it).append(' ') }
            stream.behaviorHints?.filename?.let { append(it).append(' ') }
            stream.clientResolve?.filename?.let { append(it).append(' ') }
            stream.clientResolve?.torrentName?.let { append(it).append(' ') }
            stream.clientResolve?.stream?.raw?.filename?.let { append(it).append(' ') }
            stream.clientResolve?.stream?.raw?.torrentName?.let { append(it).append(' ') }
            stream.badges.forEach { append(it.name).append(' ') }
        }.lowercase()
        return tokens.all { token -> haystack.contains(token) }
    }

    internal fun matches(info: SmartStreamInfo, filters: SmartStreamFilters): Boolean {
        if (filters.hideLowQuality && info.isLowQuality) return false
        if (filters.instantOnly && info.instant != SmartInstant.YES) return false
        if (filters.resolutions.isNotEmpty() && info.resolution !in filters.resolutions) return false
        if (filters.hdr.isNotEmpty()) {
            val kind = when (info.hdr) {
                SmartHdr.DOLBY_VISION -> SmartHdrFilter.DOLBY_VISION
                SmartHdr.HDR10, SmartHdr.HDR10_PLUS -> SmartHdrFilter.HDR10
                null -> SmartHdrFilter.SDR
            }
            if (kind !in filters.hdr) return false
        }
        if (filters.codecs.isNotEmpty() && info.codec !in filters.codecs) return false
        if (filters.audio.isNotEmpty() && filters.audio.none { it in info.audio }) return false
        if (filters.sources.isNotEmpty() && info.source !in filters.sources) return false
        val maxGb = filters.maxSizeGb
        if (maxGb != null) {
            val size = info.sizeBytes ?: return false
            if (size > maxGb * 1_000_000_000L) return false
        }
        return true
    }

    internal fun score(
        info: SmartStreamInfo,
        runtimeSeconds: Int,
        connectionMbps: Double? = null,
    ): Double {
        var score = 0.0
        score += when (info.instant) {
            SmartInstant.YES -> 40.0
            SmartInstant.UNKNOWN -> 15.0
            SmartInstant.NO -> 0.0
        }
        val lines = info.resolution?.lines
        score += if (lines == null) 15.0 else 30.0 * min(lines, 2160).toDouble() / 2160.0

        val mbps = info.sizeBytes?.let { it * 8.0 / runtimeSeconds / 1_000_000.0 }
        val sweetLow = 6.0
        val sweetHigh = connectionMbps?.let { (it / 1.5).coerceIn(6.0, 80.0) } ?: 40.0
        score += when {
            mbps == null -> 4.0
            mbps < sweetLow -> 10.0 * mbps / sweetLow
            mbps <= sweetHigh -> 10.0
            else -> 10.0 - min(40.0, 10.0 * log2(mbps / sweetHigh))
        }

        score += when (info.codec) {
            SmartCodec.AV1 -> 6.0
            SmartCodec.HEVC -> 6.0
            SmartCodec.H264 -> 4.0
            SmartCodec.OTHER -> -5.0
            null -> 0.0
        }
        score += when (info.hdr) {
            SmartHdr.DOLBY_VISION -> 22.0
            SmartHdr.HDR10_PLUS -> 18.0
            SmartHdr.HDR10 -> 14.0
            null -> 0.0
        }
        score += when (info.source) {
            SmartSource.REMUX, SmartSource.BLURAY, SmartSource.WEBDL -> 6.0
            SmartSource.WEBRIP -> 3.0
            SmartSource.HDTV -> 1.0
            null -> 2.0
        }
        score += when {
            SmartAudio.ATMOS in info.audio || SmartAudio.DOLBY_DIGITAL in info.audio -> 3.0
            info.audio.isNotEmpty() -> 1.0
            else -> 0.0
        }
        if (info.isLowQuality) score -= 100.0
        return score
    }

    private fun sorted(ranked: List<SmartRankedStream>, mode: SmartSortMode): List<SmartRankedStream> = when (mode) {
        SmartSortMode.SOURCE_ORDER -> ranked
        SmartSortMode.BEST_MATCH ->
            ranked.sortedWith(compareByDescending<SmartRankedStream> { it.score }.thenBy { it.index })
        SmartSortMode.HIGHEST_QUALITY -> ranked.sortedWith(
            compareByDescending<SmartRankedStream> { it.info.resolution?.lines ?: 0 }
                .thenByDescending { it.info.hdr?.rank ?: 0 }
                .thenByDescending { it.info.source?.rank ?: 0 }
                .thenByDescending { it.info.sizeBytes ?: 0L }
                .thenBy { it.index },
        )
        SmartSortMode.SMALLEST_FILE -> ranked.sortedWith(
            compareBy<SmartRankedStream> { it.info.sizeBytes ?: Long.MAX_VALUE }
                .thenByDescending { it.score }
                .thenBy { it.index },
        )
        SmartSortMode.LARGEST_FILE -> ranked.sortedWith(
            compareByDescending<SmartRankedStream> { it.info.sizeBytes ?: -1L }
                .thenByDescending { it.score }
                .thenBy { it.index },
        )
    }
}
