package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.segmentCategory
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Which of several times counts, where an opening or an ending can be, and what the next episodes learn. */
internal object OpeningRules {
    /** Recognized in this file by its sound. */
    const val SOUND = "sound"

    /** Like an episode whose opening only a community database told, or another season's: that may be off. */
    const val UNSURE = "sound-unsure"

    /** Recognized in this very file before. */
    const val KEPT = "kept"

    /** Another viewer's, for the very same file, from a GitHub account… */
    const val SHARED = "shared"

    /** …and without any. */
    const val ANONYMOUS = "shared-anonymous"

    const val LONGEST_OPENING = 180.0

    /** Openings later than this are not looked for. */
    const val LISTEN_SECONDS = 15 * 60.0

    /** Less of the opening than this isn't worth a skip. */
    const val SHORTEST_SKIP = 5.0

    /** Two episodes that only sound the same for a shorter time may share something else, or a little less when they agree without a doubt. */
    const val SHORTEST_REPEAT = 30.0
    const val SHORTEST_CLEAR_REPEAT = 25.0

    /** Times closer than this are the same. */
    const val SAME_TIMES = 2.0

    /** The part of the longer one that two openings in the same place share. */
    const val SAME_PLACE = 0.7

    /** How far past an opening that may be off the real one is still looked for. */
    private const val MAY_BE_OFF = 2 * 60.0

    /** The part of an episode its ending is looked for in, from the end, and of a film, whose credits go on after the song. */
    private const val ENDING_STRETCH = 8 * 60.0
    private const val ENDING_STRETCH_OF_FILM = 15 * 60.0

    /** From this length on it is a film, which ends with a whole song and not with 90 seconds of it. */
    private const val SHORTEST_FILM = 40 * 60.0

    /** The most that may follow it (a scene, a preview). The same song earlier than that is a part of the story. */
    private const val LONGEST_AFTER_ENDING = 5 * 60.0
    private const val LONGEST_ENDING = 240.0
    const val LONGEST_ENDING_OF_FILM = 8 * 60.0

    /** The sound right before a known ending, so that the next episodes know where it begins. */
    private const val AROUND_ENDING = 10.0

    /** Nothing comes after an ending that is over this soon before the file is. */
    const val SHORTEST_SCENE = 12.0
    private const val SHORTEST_RECAP = 10.0
    private const val LONGEST_RECAP = 300.0

    /** A chapter that has no name, or one that tells nothing. */
    const val UNNAMED = "chapter"

    /** What is heard is a few seconds off at most, so a chapter that close to it is the same. */
    private const val CHAPTER_IS_OFF = 4.0
    private const val SAME_CHAPTER = 0.85
    private const val SHORTEST_CHAPTER = 15.0

    /** More bits a second than any disc plays. */
    private const val FASTEST_FILE = 150_000_000.0

    /**
     * Who is believed when two tell another time. The file's own chapters most, then the song itself heard in
     * this file, then another viewer's times of it, those with a GitHub account before those without one, and
     * last the community databases, whose times may come from another release.
     */
    private fun trust(interval: SkipInterval): Int = when (interval.provider) {
        UNSURE -> 1
        "introdb", "aniskip", "animeskip" -> 2
        ANONYMOUS -> 3
        SHARED -> 4
        SOUND, KEPT -> 5
        else -> 6
    }

    fun isOpening(interval: SkipInterval) = segmentCategory(interval.type) == "opening"

    fun isEnding(interval: SkipInterval) = segmentCategory(interval.type) == "ending"

    fun isRecap(interval: SkipInterval) = segmentCategory(interval.type) == "recap"

    /** What the database calls it; null for what it doesn't take. */
    fun kind(interval: SkipInterval): String? = segmentCategory(interval.type)

    fun hasSameTimes(a: SkipInterval, b: SkipInterval) =
        isSameKind(a, b) && HeardOpening(a.startTime, a.endTime).hasSameTimes(HeardOpening(b.startTime, b.endTime))

    /**
     * Segments without those the viewer said don't fit: the next source that has one takes its place. [merge] puts
     * the sources together, without the segments its argument refuses.
     */
    fun without(wrong: List<SkipInterval>, merge: ((SkipInterval) -> Boolean) -> List<SkipInterval>): List<SkipInterval> {
        val refused = mutableListOf<SkipInterval>()
        fun isRefused(one: SkipInterval) = refused.any { it.provider == one.provider && isSameKind(it, one) }
        fun isWrong(one: SkipInterval) = wrong.any { hasSameTimes(it, one) }
        while (true) {
            val segments = merge(::isRefused)
            val next = segments.firstOrNull(::isWrong) ?: return segments
            if (isRefused(next)) return segments.filterNot(::isWrong)
            refused += next
        }
    }

    private fun isSameKind(a: SkipInterval, b: SkipInterval) = segmentCategory(a.type).let { it != null && it == segmentCategory(b.type) }

    /**
     * Whether a film is worth looking up among the anime, which have the last word. A catalog in another language says
     * no more than "Animovaný", and some give no genres at all.
     */
    fun mayBeAnime(genres: List<String>): Boolean = genres.isEmpty() || genres.any { genre ->
        val word = plain(genre)
        word.startsWith("anim") || ANIMATION.any { it in word }
    }

    private fun plain(text: String) = Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private val ANIMATION = listOf("мульт", "аним", "アニメ", "애니", "动画", "動畫", "rajzfilm", "tecknat", "tegnefilm", "çizgi").map(::plain)

    /** Measured on this very file, so there is nothing to look for. */
    fun isSure(interval: SkipInterval) = trust(interval) >= 5

    /** Told for another release, or by nobody in particular, so worth looking for in this file. */
    fun isDoubtful(interval: SkipInterval) = trust(interval) <= 3

    /** What was recognized or shared takes the place of a segment of the same kind that is trusted less. */
    fun merged(sound: List<SkipInterval>, others: List<SkipInterval>, chapters: List<SkipInterval> = emptyList()): List<SkipInterval> =
        sound.map { aligned(it, chapters) }.fold(others) { segments, found ->
            if (segments.any { isSameKind(it, found) && trust(it) >= trust(found) }) segments
            else (segments.filterNot { isSameKind(it, found) } + found).sortedBy { it.startTime }
        }

    /**
     * An opening or ending that lies over one of the file's [chapters] begins and ends exactly with it. Most files
     * have chapters without telling names; those named as something else are left out. An opening whose end may still
     * move stays as it is.
     */
    fun aligned(found: SkipInterval, chapters: List<SkipInterval>): SkipInterval {
        if (found.provider == UNSURE || !isOpening(found) && !isEnding(found)) return found
        val length = found.endTime - found.startTime
        val longest = if (isOpening(found)) LONGEST_OPENING else LONGEST_ENDING
        fun off(chapter: SkipInterval) = abs(chapter.startTime - found.startTime) + abs(chapter.endTime - found.endTime)
        val chapter = chapters.filter { chapter ->
            val seconds = chapter.endTime - chapter.startTime
            val shared = min(chapter.endTime, found.endTime) - max(chapter.startTime, found.startTime)
            (chapter.type == UNNAMED || isSameKind(chapter, found)) && seconds in SHORTEST_CHAPTER..longest &&
                abs(chapter.startTime - found.startTime) <= CHAPTER_IS_OFF && abs(chapter.endTime - found.endTime) <= CHAPTER_IS_OFF &&
                shared >= SAME_CHAPTER * max(length, seconds)
        }.minByOrNull(::off) ?: return found
        return found.copy(startTime = chapter.startTime, endTime = chapter.endTime)
    }

    /** The found segments with one more, unless a better one of its kind is there. */
    fun adding(found: SkipInterval, known: List<SkipInterval>): List<SkipInterval> =
        if (known.any { isSameKind(it, found) && trust(it) > trust(found) }) known else known.filterNot { isSameKind(it, found) } + found

    /** Whether nothing better than what is known of the file's ending can be heard. */
    fun hasMarkedEnding(segments: List<SkipInterval>) = segments.any { isEnding(it) && it.provider != SOUND && isSure(it) }

    /** The ending measured on this very file, for the season's next episodes to know its music. */
    fun measuredEnding(segments: List<SkipInterval>, duration: Double): HeardOpening? {
        val ending = segments.singleOrNull(::isEnding)?.takeIf { it.provider != SOUND && isSure(it) } ?: return null
        val times = HeardOpening(ending.startTime, min(ending.endTime, duration))
        return times.takeIf { it.length in SHORTEST_SKIP..longestEnding(duration) }
    }

    /** When to listen for the ending; null while the duration isn't known. */
    fun endingStretch(duration: Double): ClosedFloatingPointRange<Double>? =
        if (duration < 60) null else max(duration / 2, duration - if (duration < SHORTEST_FILM) ENDING_STRETCH else ENDING_STRETCH_OF_FILM)..duration

    /** The same once it is known, only to learn how it sounds. */
    fun learningStretch(ending: HeardOpening): ClosedFloatingPointRange<Double> =
        max(0.0, ending.start - AROUND_ENDING)..ending.end

    fun longestEnding(duration: Double) = if (duration < SHORTEST_FILM) LONGEST_ENDING else LONGEST_ENDING_OF_FILM

    /** What an add-on says about how big the file is, unless that is the size of the whole pack it is from. */
    fun fileSize(told: Long?, duration: Double): Long? = told?.takeIf { it > 0 && it * 8.0 <= duration * FASTEST_FILE }

    /** The song heard in that stretch, if it is where an ending is. */
    fun ending(times: HeardOpening, duration: Double, provider: String = SOUND): SkipInterval? {
        if (times.start < duration / 2 || times.end < duration - LONGEST_AFTER_ENDING || times.start >= duration - SHORTEST_SKIP) return null
        if (times.length > longestEnding(duration)) return null
        return SkipInterval(times.start, min(times.end, duration), "outro", provider)
    }

    /**
     * Times somebody told for this file, if an opening or an ending can be there: automatic skipping would
     * take anybody's word for it.
     */
    fun told(times: HeardOpening?, isOpening: Boolean, duration: Double, provider: String): SkipInterval? {
        if (times == null || times.start < 0 || times.end > duration + 1 || times.length < SHORTEST_SKIP) return null
        if (!isOpening) return ending(times, duration, provider)
        if (times.length > LONGEST_OPENING || times.start >= max(LISTEN_SECONDS, duration / 2)) return null
        return SkipInterval(times.start, min(times.end, duration), "intro", provider)
    }

    /** The same for a recap: in the first half, and as long as recaps are. */
    fun toldRecap(times: HeardOpening?, duration: Double, provider: String): SkipInterval? {
        if (times == null || times.start < 0 || times.end > duration / 2 || times.length !in SHORTEST_RECAP..LONGEST_RECAP) return null
        return SkipInterval(times.start, times.end, "recap", provider)
    }

    /** The opening somebody else marked in this episode, if it has an opening's length. */
    fun marked(segments: List<SkipInterval>): SkipInterval? = segments.firstOrNull {
        isOpening(it) && it.provider != SOUND && trust(it) > 1 && it.endTime - it.startTime in SHORTEST_SKIP..LONGEST_OPENING
    }

    /** Past an opening somebody [marked], or too far into the episode, there is nothing to listen for. */
    fun listeningEnd(marked: SkipInterval?): Double {
        if (marked == null) return LISTEN_SECONDS
        return min(LISTEN_SECONDS, marked.endTime + if (isSure(marked)) 0.0 else MAY_BE_OFF)
    }

    /**
     * Where else the season's opening may be known from, the nearest season first. Specials have none.
     * The ten before are tried without being listed: some shows number theirs by year.
     */
    fun otherSeasons(season: Int, listed: List<Int>): List<Int> =
        (listed + (max(1, season - 10) until max(1, season))).filter { it > 0 && it != season }.distinct()
            .sortedWith(compareBy({ abs(it - season) }, { it }))

    /**
     * What the next episodes should learn: chapters are cut on this very file, while a community database's
     * times may come from another release, so the sound goes before those.
     */
    fun learned(heard: HeardEpisode, basis: Basis?, marked: HeardOpening?, isSure: Boolean): HeardEpisode {
        if (marked == null) return heard
        val agrees = heard.opening?.isSamePlace(marked) == true
        val hasOwn = basis != null && (basis >= Basis.PAIRED || agrees && basis == Basis.REPEATED)
        if (!isSure && hasOwn) return if (agrees) heard.copy(sameIn = null) else heard
        return heard.copy(opening = marked, isUnsure = !isSure, sameIn = null, isInherited = false, isNewSong = agrees && heard.isNewSong)
    }
}
