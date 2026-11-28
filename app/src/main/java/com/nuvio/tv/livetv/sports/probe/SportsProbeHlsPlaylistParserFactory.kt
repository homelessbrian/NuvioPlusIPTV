package com.nuvio.tv.livetv.sports.probe

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import com.nuvio.tv.livetv.player.LenientHlsPlaylistParserFactory

/** Gives the normal HLS extractor one video rendition and one published media object to inspect. */
@OptIn(UnstableApi::class)
internal class SportsProbeHlsPlaylistParserFactory : HlsPlaylistParserFactory {
    private val delegate = LenientHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        limit(delegate.createPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> =
        limit(delegate.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

    private fun limit(parser: ParsingLoadable.Parser<HlsPlaylist>) =
        ParsingLoadable.Parser<HlsPlaylist> { uri, input ->
            when (val playlist = parser.parse(uri, input)) {
                is HlsMultivariantPlaylist -> playlist.singleVideoRendition()
                is HlsMediaPlaylist -> playlist.singleMediaObject()
                else -> throw malformed("Unsupported channel check playlist")
            }
        }

    private fun HlsMultivariantPlaylist.singleVideoRendition(): HlsMultivariantPlaylist {
        val options = variants.withIndex().filter { (_, variant) ->
            variant.format.roleFlags and C.ROLE_FLAG_TRICK_PLAY == 0
        }
        val chosen = options.firstOrNull { (_, variant) ->
            variant.format.height > 0 || Util.getCodecsOfType(variant.format.codecs, C.TRACK_TYPE_VIDEO) != null
        } ?: options.firstOrNull { (_, variant) ->
            // A provider can omit CODECS and RESOLUTION. The extractor still has to find video.
            Util.getCodecsOfType(variant.format.codecs, C.TRACK_TYPE_AUDIO) == null
        } ?: throw malformed("No video rendition to check")

        // Media3 prepares separate rendition wrappers before track selection. Keep only one
        // variant key so alternate audio and subtitle playlists never initiate loads.
        return copy(listOf(StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_VARIANT, chosen.index)))
    }

    private fun HlsMediaPlaylist.singleMediaObject(): HlsMediaPlaylist {
        val (index, selected) = segments.withIndex().firstOrNull { (_, segment) -> segment.usable() }
            ?: firstPublishedIndependentPart()
            ?: throw malformed("No published media to check")

        // A published independent LL-HLS part is itself decodable. Present it like a complete
        // segment, while preserving init, key, IV and exact byte range for Media3's extractor.
        val segment = HlsMediaPlaylist.Segment(
            selected.url,
            selected.initializationSegment,
            "",
            selected.durationUs,
            0,
            0,
            selected.drmInitData,
            selected.fullSegmentEncryptionKeyUri,
            selected.encryptionIV,
            selected.byteRangeOffset,
            selected.byteRangeLength,
            false,
            emptyList()
        )
        // A finite snapshot prevents playlist refresh, preload hints, and loading any later
        // media. Start the snapshot at the selected object's first sample.
        return HlsMediaPlaylist(
            HlsMediaPlaylist.PLAYLIST_TYPE_VOD,
            baseUri,
            tags,
            C.TIME_UNSET, // startOffsetUs
            false, // preciseStart
            startTimeUs + selected.relativeStartTimeUs,
            true, // hasDiscontinuitySequence
            discontinuitySequence + selected.relativeDiscontinuitySequence,
            mediaSequence + index,
            version,
            targetDurationUs,
            C.TIME_UNSET, // partTargetDurationUs
            hasIndependentSegments || selected is HlsMediaPlaylist.Part,
            true, // hasEndTag
            hasProgramDateTime,
            protectionSchemes,
            listOf(segment),
            emptyList(),
            HlsMediaPlaylist.ServerControl(C.TIME_UNSET, false, C.TIME_UNSET, C.TIME_UNSET, false),
            emptyMap(),
            emptyList()
        )
    }

    private fun HlsMediaPlaylist.firstPublishedIndependentPart(): IndexedValue<HlsMediaPlaylist.Part>? {
        fun choose(parts: List<HlsMediaPlaylist.Part>) = parts.withIndex().firstOrNull { (index, part) ->
            part.usable() && !part.isPreload && (part.isIndependent || (index == 0 && hasIndependentSegments))
        }?.value
        for ((index, segment) in segments.withIndex()) {
            choose(segment.parts)?.let { return IndexedValue(index, it) }
        }
        return choose(trailingParts)?.let { IndexedValue(segments.size, it) }
    }

    private fun HlsMediaPlaylist.SegmentBase.usable() = !hasGapTag && durationUs > 0L && url.isNotBlank()

    private fun malformed(message: String) = ParserException.createForMalformedManifest(message, null)
}
