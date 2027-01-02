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
 * without an account. Nuvio for Apple TV reads and writes the same files.
 *
 * @property openings how the openings sound, in the format of ShazamKit: for those who can't read another one.
 * @property prints the same ones in this app's own format, and what is known only in it. Null in an older file.
 */
@Serializable
internal data class SharedOpenings(
    val files: List<File> = emptyList(),
    val openings: List<Learned> = emptyList(),
    val prints: List<Learned>? = null,
    val recaps: List<Recap> = emptyList(),
) {
    val known: List<Learned> get() = prints ?: openings

    enum class Kind(val folder: String, val provider: String) {
        ACCOUNTS("shared", OpeningRules.SHARED),
        ANONYMOUS("anonymous", OpeningRules.ANONYMOUS),
    }

    /** Where the opening, the ending and the recap are in one file. [names] are what it is called at different places, as [nameHash]. */
    @Serializable
    data class File(
        val season: Int,
        val episode: Int,
        val size: Long? = null,
        val duration: Double,
        val names: List<String>? = null,
        val opening: HeardOpening? = null,
        val ending: HeardOpening? = null,
        val recap: HeardOpening? = null,
        /** What the viewer said doesn't fit this file, only for this device. */
        val wrongOpenings: List<HeardOpening>? = null,
        val wrongEndings: List<HeardOpening>? = null,
    )

    /** How a season's opening sounds. */
    @Serializable
    data class Learned(val season: Int, val sound: HeardEpisode, val language: String? = null)

    /** An episode whose recap somebody sent the sound of: a file of its own ([RecapSounds]). */
    @Serializable
    data class Recap(val season: Int, val episode: Int, val language: String? = null)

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
        fun HeardOpening?.unless(wrong: List<HeardOpening>?) = this?.takeUnless { one -> wrong.orEmpty().any(one::hasSameTimes) }
        val kept = new.copy(
            opening = new.opening ?: old?.opening.unless(new.wrongOpenings), ending = new.ending ?: old?.ending.unless(new.wrongEndings),
            wrongOpenings = new.wrongOpenings ?: old?.wrongOpenings, wrongEndings = new.wrongEndings ?: old?.wrongEndings,
            names = new.names ?: old?.names,
        )
        return copy(files = (files - setOfNotNull(old) + kept).takeLast(most))
    }

    /** Openings to compare the season with. Only whole ones: these know where they are. */
    fun sounds(season: Int): List<HeardEpisode> = known.filter { it.season == season }.map { it.sound }
        .filter { it.hasWholeOpening && it.opening!!.length <= OpeningRules.LONGEST_OPENING }

    companion object {
        /** A song that is nothing but the opening. */
        fun song(episode: Int, seconds: Double, signature: String) =
            HeardEpisode(episode, listOf(HeardEpisode.Piece(0.0, seconds, signature)), HeardOpening(0.0, seconds))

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

/** How one episode's recap sounds in the releases viewers played: `data/recaps/shared/<show>-<season>-<episode>.json`. */
@Serializable
internal data class RecapSounds(val sounds: List<Sound> = emptyList(), val prints: List<Sound>? = null) {
    val known: List<Sound> get() = prints ?: sounds

    @Serializable
    data class Sound(val sound: HeardEpisode, val language: String? = null)
}

/**
 * An anime's openings and endings by their sound: `data/mal/<MyAnimeList id>.json`. [anime] is
 * AnimeThemes.moe's own list, with the fingerprints by the numbers of its sounds.
 */
@Serializable
internal data class AnimeSongs(val anime: Anime = Anime(), val sounds: Map<String, Sound> = emptyMap()) {
    @Serializable data class Anime(val themes: List<Theme> = emptyList()) {
        /** Whether a song is listed for that episode. */
        fun plays(episode: Int): Boolean = themes.any { theme -> theme.group == null && theme.entries.any { distance(it.episodes, episode) == 0 } }
    }

    @Serializable data class Theme(val type: String, val group: Group? = null, val entries: List<Entry> = emptyList())
    @Serializable data class Group(val name: String? = null)
    @Serializable data class Entry(val episodes: String? = null, val videos: Videos = Videos())
    @Serializable data class Videos(val nodes: List<Video> = emptyList())
    @Serializable data class Video(val audio: Audio? = null)
    @Serializable data class Audio(val id: Int? = null, val link: String? = null, val size: Long? = null)
    @Serializable data class Sound(val seconds: Double, val signature: String)

    fun openings(episode: Int): List<HeardEpisode> = songs(OPENING, episode, OpeningRules.LONGEST_OPENING)

    /** The first and the last episode often end with the opening. */
    fun endings(episode: Int): List<HeardEpisode> {
        val endings = songs(ENDING, episode, OpeningRules.LONGEST_ENDING_OF_FILM)
        return if (endings.isEmpty()) endings else endings + sounds(OPENING, OpeningRules.LONGEST_OPENING).keys.map { song(it) }
    }

    /**
     * The songs listed for the episode, and the nearest ones of the others: some add-ons number a season's
     * second half from one, or are an episode off.
     */
    private fun songs(type: String, episode: Int, longest: Double): List<HeardEpisode> {
        val all = sounds(type, longest)
        val listed = all.filterValues { ranges -> ranges.any { isListed(it, episode) } }.keys
        val others = (all - listed).entries.sortedBy { distance(it.value, episode) }.take(MOST_OF_OTHER_EPISODES)
        return listed.map { song(it) } + others.map { song(it.key).copy(isOfOtherEpisodes = true) }
    }

    /** The songs of [type] listed for the episode whose sound isn't known. */
    fun missing(type: String, episode: Int): List<Audio> = entries(type).filter { isListed(it.episodes, episode) }
        .map { entry -> entry.videos.nodes.mapNotNull { it.audio } }
        .filter { audios -> audios.none { "${it.id}" in sounds } }
        .mapNotNull { it.firstOrNull() }.distinctBy { it.id }

    /** A group is a dub's or a cinema's version, with a sound of its own. */
    private fun entries(type: String) = anime.themes.filter { it.type == type && it.group == null }.flatMap { it.entries }

    /** The known songs of one type, and the episodes each of them is listed for. */
    private fun sounds(type: String, longest: Double): Map<Sound, List<String?>> = entries(type)
        .mapNotNull { entry ->
            val sound = entry.videos.nodes.firstNotNullOfOrNull { video -> video.audio?.id?.let { sounds["$it"] } }
            sound?.takeIf { it.seconds in SHORTEST_SONG..longest }?.let { it to entry.episodes }
        }.groupBy({ it.first }, { it.second })

    private fun song(sound: Sound) = SharedOpenings.song(0, sound.seconds, sound.signature)

    companion object {
        const val OPENING = "OP"
        const val ENDING = "ED"
        private const val SHORTEST_SONG = 15.0

        /** A long series has dozens of them. */
        private const val MOST_OF_OTHER_EPISODES = 4

        /** An opening listed from the second episode on often plays somewhere in the first one too. */
        private fun isListed(episodes: String?, episode: Int): Boolean =
            distance(episodes, episode) == 0 || episode == 1 && distance(episodes, 2) == 0

        private fun distance(episodes: List<String?>, episode: Int): Int = episodes.minOf { distance(it, episode) }

        fun plays(episodes: String?, episode: Int): Boolean = distance(episodes, episode) == 0

        /** How many episodes lie between. [episodes] is "1-", "1-13", "1-3, 5-6"; empty when it isn't tied to any. */
        fun distance(episodes: String?, episode: Int): Int {
            if (episodes.isNullOrBlank()) return 0
            return episodes.split(',').minOf { part ->
                val ends = part.split('-').map { it.trim() }
                val first = ends[0].toIntOrNull()
                val last = if (ends.size == 1) first else ends[1].toIntOrNull() ?: Int.MAX_VALUE
                if (first == null || last == null || ends.size > 2) Int.MAX_VALUE else maxOf(first - episode, episode - last, 0)
            }
        }
    }
}
