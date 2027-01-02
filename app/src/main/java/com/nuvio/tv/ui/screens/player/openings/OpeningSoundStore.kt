package com.nuvio.tv.ui.screens.player.openings

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json

internal val OpeningJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/** Written aside first, so that a power cut leaves the old one. */
internal fun File.replaceText(text: String) {
    parentFile?.mkdirs()
    val new = File(parentFile, "$name.new")
    new.writeText(text)
    if (!new.renameTo(this)) new.delete()
}

internal fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** The oldest files over [most] are deleted. */
internal fun File.prune(most: Int) {
    val files = listFiles { file -> file.isFile } ?: return
    if (files.size > most) files.sortedBy { it.lastModified() }.take(files.size - most).forEach(File::delete)
}

/** The heard episodes, a file for each season. In the cache: whatever Android throws away is heard again. */
internal class OpeningSoundStore(private val folder: File) {
    fun load(show: String, season: Int): List<HeardEpisode> =
        runCatching { OpeningJson.decodeFromString<List<HeardEpisode>>(file(show, season).readText()) }.getOrDefault(emptyList())

    /** The other seasons' certain openings, the nearest season first. */
    fun load(show: String, otherSeasons: List<Int>): List<HeardEpisode> = ofOtherSeasons(otherSeasons) { load(show, it) }

    /**
     * What the endings of this season and of the one before sounded like, for another episode to be compared with. Where nobody
     * knows the ending of an episode of this season, how all of its last minutes sounded.
     */
    fun loadEndings(show: String, season: Int, without: Int): List<HeardEpisode> =
        load(endings(show), season).filter { it.episode != without }.plus(if (season > 1) load(endings(show), season - 1).filter { it.isCertain } else emptyList())
            .map { (if (it.isCertain) it.trimmed else it).copy(isToldByBeginning = it.opening != null) }

    fun save(heard: HeardEpisode, taught: Map<Int, HeardOpening>, proven: Set<Int>, show: String, season: Int) {
        val episodes = merged(load(show, season), heard, taught, proven)
        if (episodes.isEmpty()) return
        file(show, season).replaceText(OpeningJson.encodeToString(episodes))
        folder.prune(MOST_SEASONS)
    }

    /** What was learned from an episode doesn't fit. When its sound told it, neither does what only two episodes told. */
    fun forget(episode: Int, andPairs: Boolean, show: String, season: Int) {
        val left = load(show, season).filter { it.episode != episode && !(andPairs && it.sameIn != null) }
        if (left.isEmpty()) file(show, season).delete() else file(show, season).replaceText(OpeningJson.encodeToString(left))
    }

    private fun file(show: String, season: Int) = File(folder, sha256("$show:$season").take(24) + ".json")

    companion object {
        /** A season can have a second opening, so more than one stays. */
        const val MOST_KNOWN = 4

        /** Without an opening they only wait for the next episode to be compared with. */
        const val MOST_UNKNOWN = 2
        private const val MOST_SEASONS = 200

        /** Of an episode without an opening, heard in parts. */
        private const val MOST_UNKNOWN_PIECES = 20

        /** The endings of a show without ready-made songs stand beside its openings. */
        fun endings(show: String) = "$show#ending"

        /**
         * The last two of a season, and three seasons of them, are enough to try: most shows change their
         * opening once or twice, if at all.
         */
        private const val MOST_OF_ANOTHER_SEASON = 2
        const val MOST_OF_OTHER_SEASONS = 6

        fun ofOtherSeasons(seasons: List<Int>, openings: (Int) -> List<HeardEpisode>): List<HeardEpisode> {
            val found = mutableListOf<HeardEpisode>()
            for (season in seasons) {
                if (found.size >= MOST_OF_OTHER_SEASONS) break
                found += openings(season).filter { it.isCertain && it.hasWholeOpening }.takeLast(MOST_OF_ANOTHER_SEASON)
                    .map { it.copy(isOfAnotherSeason = true, isInherited = false) }
            }
            return found.take(MOST_OF_OTHER_SEASONS)
        }

        private val HeardEpisode.certainty get() = if (isCertain) (if (isInherited) 2 else 3) else if (hasSureOpening) 1 else 0

        private val saysMore = compareBy<HeardEpisode>({ it.certainty }, { it.heardOpeningSeconds })

        /** Watched again, or gone on from the middle: what both times told of the episode. */
        private fun combined(before: HeardEpisode?, heard: HeardEpisode): HeardEpisode? {
            if (before == null || before.pieces.isEmpty()) return heard.takeIf { it.pieces.isNotEmpty() }
            if (heard.pieces.isEmpty()) return before
            val old = before.opening
            val new = heard.opening
            return when {
                old == null && new == null -> heard.copy(pieces = filled(heard, before))
                new == null -> before
                old == null -> heard
                // The opening is another one now.
                !old.isSamePlace(new) && heard.heardOpeningSeconds >= OpeningListener.SHORTEST_PIECE -> heard
                // The time that says more about it stays, and of two that say the same the last one.
                else -> maxOf(heard, before, saysMore)
            }
        }

        /** What was heard, with the parts only the time before heard. */
        private fun filled(heard: HeardEpisode, before: HeardEpisode): List<HeardEpisode.Piece> {
            val kept = heard.pieces.takeLast(MOST_UNKNOWN_PIECES)
            val more = before.pieces.filterNot { heard.covers(it.start, it.end) }.sortedBy { it.start }
            return (kept + more.takeLast(MOST_UNKNOWN_PIECES - kept.size)).sortedBy { it.start }
        }

        /**
         * The season with this episode in it; the last ones come last. The opening of the [proven] episodes,
         * told by two of them, is certain now.
         */
        fun merged(
            stored: List<HeardEpisode>, heard: HeardEpisode, taught: Map<Int, HeardOpening>, proven: Set<Int> = emptySet(),
        ): List<HeardEpisode> {
            val episodes = stored.map { one ->
                val opening = taught[one.episode]?.takeIf { !one.isCertain || one.isInherited } ?: return@map one
                one.copy(opening = opening, isUnsure = false, sameIn = heard.sameIn, isInherited = false)
            }.map { one -> if (one.sameIn?.let(proven::containsAll) == true) one.copy(sameIn = null) else one }.toMutableList()
            val before = episodes.firstOrNull { it.episode == heard.episode }
            episodes.removeAll { it.episode == heard.episode }
            combined(before, heard)?.let(episodes::add)

            // What only two episodes or a community database told may be wrong or a few seconds off: the next one
            // needs the rest to find the real one. It needs what is around another season's opening too.
            val known = episodes.map { if (it.isCertain && !it.isInherited) it.trimmed else it }
                .filter { it.opening != null && it.heardOpeningSeconds >= OpeningListener.SHORTEST_PIECE }.toMutableList()
            while (known.size > MOST_KNOWN) {
                // Never the last one: it may be the first with the season's new opening.
                known -= known.dropLast(1).minWith(compareBy({ it.certainty }, { it.heardOpeningSeconds }))
            }
            return known + episodes.filter { it.opening == null }.takeLast(MOST_UNKNOWN)
        }
    }
}
