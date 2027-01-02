package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.themeprint.SoundFinder
import com.nuvio.tv.themeprint.SoundPrint
import com.nuvio.tv.themeprint.Themeprint
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Finding
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Hit
import kotlin.io.encoding.Base64
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Listens to the beginning of an episode: keeps how it sounds and compares it with the season's other
 * episodes. Everything but [heardEnd] belongs to one thread.
 */
internal class OpeningListener(
    private val episode: Int,
    /** Called again when the opening turns out to end elsewhere. */
    private val onFound: (HeardOpening, Basis) -> Unit,
) : AutoCloseable {
    /** Sound without a gap, [start] is when it begins in the episode. */
    private class Stretch(val start: Double, val print: SoundPrint) {
        var samples = 0L

        /** Where the next window to compare begins. */
        var next = 0.0
        val seconds get() = samples.toDouble() / Themeprint.SAMPLE_RATE
        val end get() = start + seconds
    }

    private val others = mutableListOf<HeardEpisode>()
    private var matcher = OpeningMatcher(others)
    private val finder = SoundFinder.create()

    /** How this episode's recap sounded in other releases, until it is found. */
    private var recap: RecapSearch? = null

    private class RecapSearch(val matcher: RecapMatcher, val finder: SoundFinder, val onFound: (HeardOpening) -> Unit)

    /** The last one goes on; the ones before are kept to be compared again. */
    private val stretches = ArrayDeque<Stretch>()

    /** Of the stretches that are gone. */
    private val oldPieces = mutableListOf<HeardEpisode.Piece>()
    private var found = HeardEpisode(episode)

    /** The viewer said it's none of these. */
    private var refused = emptyList<HeardOpening>()

    /** The same, by the episode (an index) that told each. */
    private val refusedOf = mutableListOf<Pair<Int, HeardOpening>>()

    /** Ready-made openings are among the others. */
    private var hasReady = false

    /** What the opening stands on, once there is one. */
    var basis: Basis? = null
        private set

    /** How well the episodes that told it agree there. */
    private var strength = 1.0

    /** How long the episode is, once that is known. */
    var duration: Double? = null

    /** What was found is a song listed for other episodes of the anime. */
    @Volatile
    var isOfOtherEpisodes = false
        private set

    /** Openings of other episodes this one gave away, by episode number. */
    var taught: Map<Int, HeardOpening> = emptyMap()
        private set

    /** The episodes that sound the same there, this one included, when nothing else told the opening. */
    var agreeing: Set<Int> = emptySet()
        private set

    /**
     * While another season's opening goes on, how far it was heard: here it may be shorter. Read by the
     * player at the moment of a skip.
     */
    @Volatile
    var heardEnd: Double? = null
        private set

    /** One of the season's own openings is certain. */
    val knowsSeason: Boolean get() = others.any { it.isCertain && !it.isOfAnotherSeason && !it.isOfOtherEpisodes }

    /** How far the sound was heard, in seconds of the episode. */
    val heardUntil: Double get() = stretches.lastOrNull()?.end ?: 0.0

    /**
     * Openings to compare with, also with what was heard already: the sound can be well ahead by the time they
     * are downloaded. [areReady] is for those that come from the database.
     */
    fun add(more: List<HeardEpisode>, areReady: Boolean = false) {
        val finder = finder ?: return
        if (more.isEmpty()) return
        hasReady = hasReady || areReady
        finder.add(more, first = others.size)
        others += more
        matcher.episodes = others
        if (basis != Basis.KNOWN) compareAgain()
    }

    /** Looks once more for an opening at none of these places. */
    fun refuse(places: List<HeardOpening>) {
        refused = places
        refusedOf.clear()
        forgetOpening()
        compareAgain()
    }

    /** From the beginning: an opening may go on from what was heard into what comes next. */
    private fun compareAgain() {
        val finder = finder ?: return
        matcher = OpeningMatcher(others)
        for (stretch in stretches) {
            matcher.gap()
            finder.jump()
            var time = 0.0
            while (time < stretch.next) {
                compare(stretch, time)
                time += OpeningMatcher.HOP
            }
        }
    }

    /** Looks for the recap as well, also in what was heard already. */
    fun listenForRecap(sounds: List<HeardEpisode>, onFound: (HeardOpening) -> Unit) {
        if (sounds.isEmpty() || recap != null) return
        val finder = SoundFinder.create() ?: return
        finder.add(sounds)
        recap = RecapSearch(RecapMatcher(sounds), finder, onFound)
        for (stretch in stretches) {
            recap?.finder?.jump()
            var time = 0.0
            while (time < stretch.next) {
                compareWithRecap(stretch, time)
                time += OpeningMatcher.HOP
            }
        }
    }

    private fun compareWithRecap(stretch: Stretch, from: Double) {
        val search = recap ?: return
        val hits = search.finder.hits(stretch, from)
        val found = search.matcher.add(stretch.start + from, hits) ?: return
        recap = null
        search.finder.close()
        search.onFound(found)
    }

    private fun SoundFinder.add(sounds: List<HeardEpisode>, first: Int = 0) = sounds.forEachIndexed { index, sound ->
        for (piece in sound.pieces) {
            runCatching { Base64.decode(piece.signature) }.getOrNull()?.let { add(first + index, piece.start, it) }
        }
    }

    /** [count] samples at [Themeprint.SAMPLE_RATE] that begin at [time], in seconds of the episode. */
    fun hear(samples: FloatArray, count: Int, time: Double) {
        var stretch = stretches.lastOrNull()
        var skipped = 0
        if (stretch == null || time < stretch.start - GAP || time > stretch.end + GAP) {
            stretch = begin(time) ?: return
        } else if (time < stretch.end - GAP) {
            // A step back mostly lands in what was heard ahead, and the sound goes on from there.
            skipped = ((stretch.end - time) * Themeprint.SAMPLE_RATE).roundToInt()
            if (skipped >= count) return
        }
        stretch.print.hear(samples, skipped, count - skipped)
        stretch.samples += count - skipped
        while (stretch.next + OpeningMatcher.WINDOW + SETTLING <= stretch.seconds) {
            compare(stretch, stretch.next)
            compareWithRecap(stretch, stretch.next)
            stretch.next += OpeningMatcher.HOP
        }
    }

    private fun begin(time: Double): Stretch? {
        val print = SoundPrint.create() ?: return null
        if (stretches.size == MOST_STRETCHES) {
            val old = stretches.removeFirst()
            oldPieces += pieces(old)
            old.print.close()
        }
        matcher.gap()
        finder?.jump()
        recap?.finder?.jump()
        return Stretch(time, print).also(stretches::addLast)
    }

    private fun compare(stretch: Stretch, from: Double) {
        matcher.add(stretch.start + from, finder?.hits(stretch, from).orEmpty())?.let { take(it, stretch.start + from) }
        // Nobody knows where another season's opening ends here while it goes on.
        heardEnd = found.opening?.takeIf { basis == Basis.GUESSED }?.let(matcher::heardEnd)
    }

    private fun SoundFinder.hits(stretch: Stretch, from: Double) =
        look(stretch.print, from, OpeningMatcher.WINDOW).map { Hit(it.sound, it.time, it.strength, it.speed) }

    /** The file is over, not only left. */
    fun over() {
        if (basis != Basis.KNOWN) matcher.finish().forEach { take(it, heardUntil) }
    }

    /** How the episode sounded so far. */
    fun heard(): HeardEpisode {
        // Heard before a step back: once is enough. The longest first, they leave the least to add.
        val pieces = oldPieces + stretches.sortedByDescending { it.seconds }.flatMap(::pieces)
        val kept = pieces.fold(emptyList<HeardEpisode.Piece>()) { kept, piece ->
            if (found.copy(pieces = kept).covers(piece.start, piece.end)) kept else kept + piece
        }
        return found.copy(duration = duration, pieces = kept.sortedBy { it.start })
    }

    private fun pieces(stretch: Stretch): List<HeardEpisode.Piece> {
        val pieces = mutableListOf<HeardEpisode.Piece>()
        var from = 0.0
        while (stretch.seconds - from >= SHORTEST_PIECE) {
            val left = stretch.seconds - from
            val seconds = if (left < PIECE_SECONDS + SHORTEST_PIECE) left else PIECE_SECONDS
            stretch.print.cut(from, seconds)?.let { pieces += HeardEpisode.Piece(stretch.start + from, seconds, Base64.encode(it)) }
            from += seconds
        }
        return pieces
    }

    private fun take(finding: Finding, time: Double) {
        // Where another season's opening ends is put right later, so its beginning is what was refused.
        val isRefused = refused.any {
            it.hasSameTimes(finding.opening) || finding.basis == Basis.GUESSED && abs(it.start - finding.opening.start) < OpeningRules.SAME_TIMES
        }
        if (isRefused && finding.taught == null) refusedOf += finding.other to finding.opening
        if (isRefused) return
        // The same song, and its refrain tells another place.
        if (finding.taught == null && refusedOf.any { (other, opening) -> other == finding.other && time in opening.start..opening.end }) return
        val other = others[finding.other]
        val known = found.opening
        // Its own sound from last time goes on just like it, wherever the opening ends.
        if (finding.basis == Basis.KNOWN && other.isInherited && other.episode == episode) return
        if (finding.basis == Basis.GUESSED && basis == Basis.GUESSED && !finding.isCorrection && known != null &&
            known.length < OpeningRules.SHORTEST_REPEAT && known.end < finding.opening.start
        ) {
            // What came before was only a part of the song in a scene.
            forgetOpening()
        }
        // One season may play less of it than the next one, and all of it is wanted.
        val isLonger = other.isOfAnotherSeason && found.opening?.let { finding.opening.end - it.end > OpeningRules.SAME_TIMES } == true
        if ((finding.isCorrection || isLonger) && finding.basis == basis &&
            found.opening?.let { abs(it.start - finding.opening.start) <= OpeningRules.SAME_TIMES } == true
        ) {
            found = found.copy(opening = finding.opening)
            if (finding.taught != null) taught = taught + (other.episode to finding.taught)
            return onFound(finding.opening, finding.basis)
        }
        // The weaker one is good until a better one comes.
        val isElsewhere = found.opening?.isSamePlace(finding.opening) == false
        // A scene told again is in both episodes as well, under other sounds: the opening itself agrees far better.
        val isStronger = basis == finding.basis && (isElsewhere || basis == Basis.REPEATED) &&
            finding.strength >= OpeningMatcher.MUCH_STRONGER * max(strength, known?.let(matcher::strength) ?: 0.0)
        val isBetter = isStronger || basis?.let { it < finding.basis } ?: true
        if (isBetter && isElsewhere) taught = emptyMap()
        if (finding.taught != null && (isBetter || !isElsewhere)) taught = taught + (other.episode to finding.taught)
        if (!isBetter) return
        val told = if (finding.basis == Basis.REPEATED) listOf(other.episode) else other.sameIn.orEmpty()
        val together = if (finding.basis == Basis.PAIRED || told.isEmpty()) told.toSet() else told.toSet() + episode
        // One of the two watched again is no third episode.
        if (finding.basis == Basis.KNOWN && told.isNotEmpty() && together.size < 3) return
        basis = finding.basis
        strength = finding.strength
        isOfOtherEpisodes = finding.isOfOtherEpisodes
        agreeing = together
        found = found.copy(
            opening = finding.opening,
            isUnsure = finding.basis <= Basis.UNSURE,
            sameIn = if (finding.basis == Basis.KNOWN || together.isEmpty()) null else together.sorted(),
            isInherited = finding.basis == Basis.INHERITED,
            isNewSong = finding.basis == Basis.REPEATED && hasReady,
        )
        onFound(finding.opening, finding.basis)
    }

    /** What was found isn't it. */
    fun forgetOpening() {
        found = HeardEpisode(episode)
        basis = null
        taught = emptyMap()
        agreeing = emptySet()
        isOfOtherEpisodes = false
        heardEnd = null
    }

    override fun close() {
        stretches.forEach { it.print.close() }
        stretches.clear()
        finder?.close()
        recap?.finder?.close()
        recap = null
    }

    companion object {
        const val PIECE_SECONDS = 60.0

        /** A shorter piece has little to compare with. */
        const val SHORTEST_PIECE = 5.0

        /** A point is told once it is heard what comes after it. */
        const val SETTLING = 0.2

        /** What the sound's times may be off, in seconds. */
        private const val GAP = 0.05
        private const val MOST_STRETCHES = 4
    }
}
