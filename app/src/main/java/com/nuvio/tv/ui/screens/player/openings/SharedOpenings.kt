package com.nuvio.tv.ui.screens.player.openings

import java.text.Normalizer
import kotlin.math.abs
import kotlinx.serialization.Serializable

/**
 * The episode a database file knows: an anime's by its MyAnimeList entry and the number there, so it is the
 * same one whatever numbers the add-on uses; any other show's by its IMDb id.
 */
internal data class OpeningEpisode(val show: String, val season: Int, val episode: Int) {
    val malId: Int? get() = show.removePrefix("mal-").takeIf { it != show }?.toIntOrNull()

    companion object {
        fun ofAnime(malId: Int, episode: Int) = OpeningEpisode("mal-$malId", 1, episode)

        fun ofShow(imdbId: String?, season: Int, episode: Int): OpeningEpisode? {
            val id = imdbId?.trim()?.lowercase()?.takeIf { Regex("tt[0-9]+").matches(it) } ?: return null
            return if (season > 0 && episode > 0) OpeningEpisode(id, season, episode) else null
        }
    }
}

/**
 * What viewers shared about a show: `data/shared/<show>.json`, and `data/anonymous/<show>.json` for those
 * without an account. Nuvio for Apple TV writes the same files; its own fingerprints in them (ShazamKit's)
 * are left out here.
 */
@Serializable
internal data class SharedOpenings(val files: List<File> = emptyList(), val prints: List<Print> = emptyList()) {
    enum class Kind(val folder: String, val provider: String) {
        ACCOUNTS("shared", OpeningRules.SHARED),
        ANONYMOUS("anonymous", OpeningRules.ANONYMOUS),
    }

    /** Where the opening and the ending are in one file. [names] are what it is called at different places, as [nameHash]. */
    @Serializable
    data class File(
        val season: Int,
        val episode: Int,
        val size: Long? = null,
        val duration: Double,
        val names: List<String>? = null,
        val opening: HeardOpening? = null,
        val ending: HeardOpening? = null,
    )

    /** An opening's fingerprint made with Olaf, from its first second to its last one. */
    @Serializable
    data class Print(val season: Int, val episode: Int, val seconds: Double, val print: String)

    /**
     * The same size and length is the same file. Some add-ons only say about how big a file is, so the same
     * name and length will do as well.
     */
    fun file(season: Int, episode: Int, size: Long?, duration: Double, name: String?): File? {
        if (duration <= 0) return null
        val same = files.filter { it.season == season && it.episode == episode && abs(it.duration - duration) < 1 }
        return same.firstOrNull { it.size != null && it.size > 0 && it.size == size }
            ?: same.firstOrNull { name != null && it.names?.contains(name) == true }
    }

    /** With a file's times, in place of its older ones. */
    fun keeping(new: File, most: Int): SharedOpenings {
        val old = file(new.season, new.episode, new.size, new.duration, new.names?.firstOrNull())
        val kept = new.copy(opening = new.opening ?: old?.opening, ending = new.ending ?: old?.ending, names = new.names ?: old?.names)
        return copy(files = (files - setOfNotNull(old) + kept).takeLast(most))
    }

    /** Openings to compare the season with. Only whole ones: these know where they are. */
    fun sounds(season: Int): List<HeardEpisode> = prints.filter { it.season == season && it.seconds <= OpeningRules.LONGEST_OPENING }
        .map { song(it.episode, it.seconds, it.print) }

    companion object {
        /** A song that is nothing but the opening. */
        fun song(episode: Int, seconds: Double, print: String) =
            HeardEpisode(episode, listOf(HeardEpisode.Piece(0.0, seconds, print)), HeardOpening(0.0, seconds))

        /**
         * A file's whole name as a hash: enough to tell the same name again, but it can't be read from it.
         * Null for names like "video.mkv", which many files have.
         */
        fun nameHash(name: String?): String? {
            val plain = Normalizer.normalize(name?.trim() ?: return null, Normalizer.Form.NFC)
            return if (plain.substringBeforeLast('.').length < 10) null else sha256(plain)
        }
    }
}

/**
 * An anime's openings and endings by their sound: `data/olaf/<MyAnimeList id>.json`. [anime] is
 * AnimeThemes.moe's own list, with the fingerprints by the numbers of its sounds.
 */
@Serializable
internal data class AnimeSongs(val anime: Anime = Anime(), val sounds: Map<String, Sound> = emptyMap()) {
    @Serializable data class Anime(val themes: List<Theme> = emptyList())
    @Serializable data class Theme(val type: String, val group: Group? = null, val entries: List<Entry> = emptyList())
    @Serializable data class Group(val name: String? = null)
    @Serializable data class Entry(val episodes: String? = null, val videos: Videos = Videos())
    @Serializable data class Videos(val nodes: List<Video> = emptyList())
    @Serializable data class Video(val audio: Audio? = null)
    @Serializable data class Audio(val id: Int? = null)
    @Serializable data class Sound(val seconds: Double, val print: String)

    fun openings(episode: Int): List<HeardEpisode> = songs("OP", episode, OpeningRules.LONGEST_OPENING)

    /** The first and the last episode often end with the opening. */
    fun endings(episode: Int): List<HeardEpisode> {
        val endings = songs("ED", episode, OpeningRules.LONGEST_ENDING)
        return if (endings.isEmpty()) endings else endings + songs("OP", null, OpeningRules.LONGEST_OPENING)
    }

    private fun songs(type: String, episode: Int?, longest: Double): List<HeardEpisode> = anime.themes
        // A group is a dub's or a cinema's version, with a sound of its own.
        .filter { it.type == type && it.group == null }.flatMap { it.entries }
        // An opening listed from the second episode on often plays somewhere in the first one too.
        .filter { episode == null || plays(it.episodes, episode) || episode == 1 && plays(it.episodes, 2) }
        .mapNotNull { entry -> entry.videos.nodes.firstNotNullOfOrNull { video -> video.audio?.id?.let { sounds["$it"] } } }
        .filter { it.seconds in SHORTEST_SONG..longest }.distinct()
        .map { SharedOpenings.song(0, it.seconds, it.print) }

    companion object {
        private const val SHORTEST_SONG = 15.0

        /** [episodes] is "1-", "1-13", "1-3, 5-6"; empty when it isn't tied to any. */
        fun plays(episodes: String?, episode: Int): Boolean {
            if (episodes.isNullOrBlank()) return true
            return episodes.split(',').any { part ->
                val ends = part.split('-').map { it.trim() }
                val first = ends[0].toIntOrNull()
                when {
                    first == null || ends.size > 2 -> false
                    ends.size == 1 -> episode == first
                    else -> episode in first..(ends[1].toIntOrNull() ?: Int.MAX_VALUE)
                }
            }
        }
    }
}
