package com.nuvio.tv.core.streams

import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream

/**
 * Links a metadata add-on puts on an episode itself. They are listed with the results of the
 * stream add-ons, never instead of them: some add-ons only attach a trailer to an episode.
 */
internal object EmbeddedStreams {
    private val CATALOG_TITLE = Regex("^(tt\\d+|(tmdb|tvdb|imdb|kitsu|mal|anilist|anidb):)", RegexOption.IGNORE_CASE)

    /** A YouTube video or a web page: most likely a trailer or an info link, not the episode. */
    fun isExtra(stream: Stream): Boolean =
        stream.youTubeIdToResolve() != null ||
            (stream.isExternal() && stream.externalUrl?.startsWith("nuvio://", ignoreCase = true) != true)

    /**
     * Playable links go first, since they are there before any add-on answers. A group with only
     * extras goes last, and waits until something else is listed (or nothing else is coming), so
     * the highlight never starts on a trailer.
     */
    fun place(groups: List<AddonStreams>, embedded: AddonStreams?, finished: Boolean): List<AddonStreams> {
        if (embedded == null || embedded.streams.isEmpty()) return groups
        val others = groups.filterNot { it.addonName == embedded.addonName }
        val (extras, playable) = embedded.streams.partition(::isExtra)
        val group = embedded.copy(streams = playable + extras)
        return when {
            playable.isNotEmpty() -> listOf(group) + others
            finished || others.any { it.streams.isNotEmpty() } -> others + group
            else -> others
        }
    }

    /**
     * What may play by itself when no other source had a match. A YouTube video only counts for
     * titles that aren't regular movies or shows, such as those of a YouTube channel add-on.
     */
    fun autoPlayCandidates(embedded: AddonStreams?, videoId: String): List<Stream> {
        val streams = embedded?.streams.orEmpty()
        return if (CATALOG_TITLE.containsMatchIn(videoId)) streams.filterNot(::isExtra) else streams
    }
}
