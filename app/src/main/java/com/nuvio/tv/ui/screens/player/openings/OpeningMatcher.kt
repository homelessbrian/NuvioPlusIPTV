package com.nuvio.tv.ui.screens.player.openings

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Tells an opening from the places where an episode sounds the same as another one. */
internal class OpeningMatcher(
    /** More may come while it runs, at the end only: runs know them by their index. */
    var episodes: List<HeardEpisode>,
) {
    /**
     * The episode compared with (an index), and the time in it that sounds the same.
     *
     * @property strength the share of what was heard that agrees, up to 1.
     * @property speed how much faster it plays here than there.
     */
    data class Hit(val episode: Int, val time: Double, val strength: Double = 1.0, val speed: Double = 1.0)

    /** What a finding stands on, the weakest first. */
    enum class Basis {
        /** Another season's opening that has begun here, or a part of it: where it ends isn't known yet. */
        GUESSED,

        /** An episode whose own opening isn't sure. */
        UNSURE,

        /** Two episodes that sound the same: mostly the opening, but it can be a scene played again. */
        REPEATED,

        /** What two episodes told, heard in another one. */
        PAIRED,

        /** All of another season's opening, heard here too. This season may play more of it, which its next episode tells. */
        INHERITED,
        KNOWN,
    }

    /**
     * @property other the episode that tells it (an index).
     * @property taught set when the two episodes told it together: where it is in the other one.
     * @property isCorrection the same opening as before, heard further: it ends elsewhere than it seemed.
     * @property isOfOtherEpisodes the song is listed for other episodes of the anime.
     * @property strength how well the two agree there, up to 1.
     */
    data class Finding(
        val opening: HeardOpening,
        val basis: Basis,
        val other: Int,
        val taught: HeardOpening? = null,
        val isCorrection: Boolean = false,
        val isOfOtherEpisodes: Boolean = false,
        val strength: Double = 1.0,
    )

    /**
     * @property firstShift this episode's time less the other's where it was heard first, and [shift] now. Another
     * [speed] moves it along.
     * @property isFirstHeard nothing was heard right before it, so it may have begun earlier.
     * @property telling the opening it belongs to, once it told one.
     */
    private class Run(val episode: Int, var firstShift: Double, private var speed: Double, var first: Double, val isFirstHeard: Boolean) {
        private class Window(val time: Double, val strength: Double)

        private val windows = mutableListOf<Window>()
        var shift = firstShift
            private set

        /** The last window that surely has it, and the last one it was recognized in. */
        var last = first
            private set
        var heard = first
            private set
        var hits = 0
            private set
        var strengthOfAll = 0.0
            private set

        /** Of the hits as it was made, and of those at another speed. */
        private var asItIs = 0.0
        private var atAnother = 0.0

        /** Of the hits, those in the opening the other episode knows, and those before it. */
        var hitsInOpening = 0
        var hitsBeforeOpening = 0
        var telling: Telling? = null
        val length get() = last - first
        val isAtAnotherSpeed get() = speed != 1.0

        /** How well the two agree, on average and with what was missing in between. */
        val strength get() = strengthOfAll / hits
        val strengthOverall get() = strengthOfAll / (length / HOP + 1)

        fun take(hit: Hit, time: Double) {
            follow(hit, time)
            val isAfterHole = time - heard > 1.5 * HOP
            heard = time
            // One weak window after a hole is no more of it, unless it goes on.
            if (!isAfterHole || hit.strength >= STRAY * strength) last = time
            if (isAfterHole && hits == 1 && strength < STRAY * hit.strength) {
                first = time
                firstShift = time - hit.time
                hits = 0
                strengthOfAll = 0.0
            }
            hits++
            strengthOfAll += hit.strength
            windows += Window(time, hit.strength)
        }

        /** Most of it tells the speed, not its first second. */
        private fun follow(hit: Hit, time: Double) {
            val now = time - hit.time
            if (hit.speed == 1.0) asItIs += hit.strength else atAnother += hit.strength
            if (isAtAnotherSpeed && asItIs >= atAnother) {
                speed = 1.0
                shift = now
                firstShift = now
            } else if (!isAtAnotherSpeed && atAnother > asItIs) {
                speed = hit.speed
                shift = now
                firstShift = now - (1 - speed) * (time - first)
            } else if (isAtAnotherSpeed) {
                shift = (shiftAt(time) + now) / 2
            }
        }

        /** Where it should be by now. */
        fun shiftAt(time: Double) = shift + (1 - speed) * (time - heard)

        /** When this moment of the other episode is here. */
        fun here(there: Double) = if (isAtAnotherSpeed) heard + (there - heard + shift) / speed else there + shift

        val start: Double
            get() {
                val near = windows.filter { it.time >= first }.take(AT_EDGE).map { it.strength }
                return first + WINDOW - max(OVERLAP, WINDOW * share(near.first(), near.drop(2)))
            }
        val end: Double
            get() {
                val near = windows.filter { it.time <= last }.takeLast(AT_EDGE).map { it.strength }
                return last + max(OVERLAP, WINDOW * share(near.last(), near.dropLast(2)))
            }

        /** A window that is only partly in it agrees that much less than the ones next to it. */
        private fun share(edge: Double, inside: List<Double>): Double {
            val middle = if (inside.size < 4) 0.0 else inside.sorted()[inside.size / 2]
            return if (middle > 0) min(1.0, edge / middle) else 0.0
        }
    }

    /** An opening the other episode knows, as it goes on here. [shift] is of the part heard last, and [last] when that was. */
    private class Telling(val episode: Int, val start: Double, var end: Double, var shift: Double, var last: Double, var hits: Int) {
        var isProven = false

        /** Its first seconds are only partly in it, so this becomes more. */
        var strength = 0.0
    }

    /** The same sound in two episodes, in one part or more. */
    private class Stretch(val parts: List<Run>, val isTold: Boolean = false) {
        /** Something goes on right after it: it is told once that is over too. */
        var isHeld = true
        val first get() = parts.first()
        val last get() = parts.last()
        val shortest = parts.minOf { it.length }
        val strength = parts.sumOf { it.strength * it.hits } / parts.sumOf { it.hits }
        val start = first.start
        val end = last.end
    }

    private val runs = mutableListOf<Run>()
    private val tellings = mutableListOf<Telling>()
    private val stretches = mutableListOf<Stretch>()

    /** Two episodes can tell it at once, and each of them counts. */
    private val found = ArrayDeque<Finding>()

    /** The last window since the last gap in the sound. */
    private var previous: Double? = null
    private val otherSeasons = OtherSeasonsMatcher()

    /** The sound jumped (a seek, a lost buffer): what was going on has no known end. */
    fun gap() {
        previous = null
        runs.clear()
        stretches.clear()
        otherSeasons.gap()
        // Where they are is known, but what is heard twice proves nothing.
        tellings.forEach { it.hits = 0 }
    }

    /** Takes the window that begins at [time]; returns an opening when it tells one. */
    fun add(time: Double, hits: List<Hit>): Finding? {
        val (ofOthers, ofSeason) = hits.filter { it.episode in episodes.indices }.partition { episodes[it.episode].isOfAnotherSeason }
        found += otherSeasons.add(time, ofOthers, episodes)
        for (hit in ofSeason) {
            val shift = time - hit.time
            val run = runs.firstOrNull { it.episode == hit.episode && abs(it.shiftAt(time) - shift) <= TOLERANCE && time - it.heard <= PATIENCE }
                ?: Run(hit.episode, shift, hit.speed, time, isFirstHeard = previous == null).also(runs::add)
            if (run.hits > 0 && run.heard == time) continue
            run.take(hit, time)
            val opening = episodes[hit.episode].opening ?: continue
            // A window with only its last second in the opening is recognized too.
            if (hit.time <= opening.start - WINDOW + OVERLAP) run.hitsBeforeOpening++
            if (hit.time > opening.start - OVERLAP && hit.time < opening.end - OVERLAP) run.hitsInOpening++
        }
        previous = time

        for (run in runs) if (run.heard == time) known(run)?.let(found::add)
        val over = runs.filter { time - it.heard > PATIENCE }
        runs -= over.toSet()
        over.forEach(::join)
        tell()
        return found.removeFirstOrNull()
    }

    /** The episode is over, and what still goes on ends with it. */
    fun finish(): List<Finding> {
        runs.toList().also { runs.clear() }.forEach(::join)
        tell()
        return found.toList().also { found.clear() }
    }

    /** The stretches nothing goes on after any more. */
    private fun tell() {
        for ((index, stretch) in stretches.withIndex()) {
            if (!stretch.isHeld || runs.any { mayGoOn(stretch, it) }) continue
            stretch.isHeld = false
            val finding = (if (episodes[stretch.last.episode].isInherited) whole(stretch) else repeated(stretch)) ?: continue
            found += finding
            stretches[index] = Stretch(stretch.parts, isTold = true).also { it.isHeld = false }
        }
    }

    /** How well an opening another episode knows agrees by now. */
    fun strength(opening: HeardOpening): Double =
        tellings.filter { HeardOpening(it.start, it.end).isSamePlace(opening) }.maxOfOrNull { it.strength } ?: 0.0

    /** How far another season's opening was heard, or infinity once it is over. Null when none is there. */
    fun heardEnd(opening: HeardOpening): Double? = otherSeasons.heardEnd(opening)

    /** The other episode knows its opening, and this is it. */
    private fun known(run: Run): Finding? {
        val other = episodes[run.episode]
        val opening = other.opening ?: return null
        // Two episodes that go alike before it may share the whole scene, with the music in it. But the music of an ending often
        // plays a few seconds before the first card, and only its beginning may tell it: where that is surely the same recording,
        // it is enough.
        val needed = when {
            run.hitsBeforeOpening < HITS_TO_KNOW -> HITS_TO_KNOW.toDouble()
            other.isToldByBeginning && run.strength >= SURE -> min(opening.hitsToProve, MOST_HITS * opening.beginning / HOP)
            else -> opening.hitsToProve
        }
        if (run.hitsInOpening < needed) return null
        if (run.telling == null && run.strength < LEAST_STRENGTH) return null
        // A beat comes back a few seconds later: of two places at once it is the one that agrees better.
        val isBeside = runs.any { it.episode == run.episode && it.heard == run.heard && it.hits >= HITS_TO_KNOW && it.strengthOfAll > run.strengthOfAll }
        if (run.telling == null && isBeside) return null
        val there = run.last - run.shift
        val end = run.here(opening.end)
        if (there <= opening.start - OVERLAP || there >= opening.end - OVERLAP || end <= 0) return null
        if (run.telling == null && other.isToldByBeginning && there > opening.start + opening.beginning) return null
        val basis = when {
            other.isOfOtherEpisodes -> Basis.PAIRED
            other.isInherited -> Basis.INHERITED
            other.isCertain -> Basis.KNOWN
            other.hasSureOpening -> Basis.PAIRED
            else -> Basis.UNSURE
        }
        fun finding(telling: Telling, basis: Basis, isCorrection: Boolean = false) =
            Finding(
                HeardOpening(telling.start, telling.end), basis, run.episode,
                isCorrection = isCorrection, isOfOtherEpisodes = other.isOfOtherEpisodes, strength = run.strength,
            )

        val telling = run.telling
        if (telling == null) {
            // At another speed the shifts of two parts differ, and the end doesn't.
            fun isSame(one: Telling) = if (run.isAtAnotherSpeed) abs(one.end - end) <= 3 * TOLERANCE else abs(one.shift - run.shift) <= TOLERANCE
            tellings.lastOrNull { it.episode == run.episode && isSame(it) }?.let { same ->
                // The same place once more, after a pause.
                same.hits += run.hitsInOpening
                same.last = run.last
                run.telling = same
                return null
            }
            // A refrain tells places of its own for a few seconds; the opening is the one heard the longest.
            val before = tellings.filter { it.episode == run.episode }.maxByOrNull { it.hits }
            if (before != null && goesOn(before, run)) {
                if (run.hitsInOpening < HITS_TO_CORRECT) return null
                before.hits += run.hitsInOpening
                before.shift = run.shift
                before.last = run.last
                before.end = end
                run.telling = before
                return finding(before, if (before.isProven) Basis.KNOWN else basis, isCorrection = true)
            }
            val start = run.here(opening.start)
            // A few notes of it in a scene at the very beginning: all of it wouldn't fit before them.
            if (start < -LATE_START) return null
            val new = Telling(run.episode, max(0.0, start), end, run.shift, run.last, run.hitsInOpening)
            new.strength = run.strength
            tellings += new
            run.telling = new
            return finding(new, basis)
        }
        if (run.isAtAnotherSpeed) {
            telling.shift = run.shift
            telling.end = end
        }
        if (abs(telling.shift - run.shift) > TOLERANCE) return null
        telling.hits++
        telling.last = run.last
        telling.strength = max(telling.strength, run.strength)
        // Enough of what two other episodes told was heard here as well.
        if (other.sameIn == null || telling.isProven || telling.hits < opening.hitsToProve) return null
        telling.isProven = true
        return finding(telling, Basis.KNOWN)
    }

    private val HeardOpening.hitsToProve get() = min(HITS_TO_PROVE, MOST_HITS * length / HOP)

    /** The part of an ending that tells it. */
    private val HeardOpening.beginning get() = min(BEGINNING_SECONDS, BEGINNING_SHARE * length)

    /**
     * The rest of an opening after a middle that is longer or shorter here. The part before it has to be
     * over: a refrain is in the other episode twice.
     */
    private fun goesOn(telling: Telling, run: Run): Boolean {
        val gap = run.first - telling.last
        return gap >= -WINDOW && gap - (run.firstShift - telling.shift) >= -WINDOW && abs(run.firstShift - telling.shift) <= LONGEST_CHANGE
    }

    /** The same sound in both episodes is over: a part of an opening nobody knows yet, or all of it. */
    private fun join(run: Run) {
        val other = episodes[run.episode]
        if (!other.isInherited && other.isCertain || run.telling?.isProven == true) return
        if (!other.isInherited && run.isFirstHeard && run.first > LATE_START) return
        // A scene both play before it, with another one in between, is no part of an opening that is known.
        if (other.isInherited && other.opening?.let { run.last - run.shift <= it.start } == true) return
        // Most windows in between have to agree, not just a few.
        if (run.length < SHORTEST_PART || run.hits < MOST_HITS * run.length / HOP) return
        // A humming or a wind agrees a little for a long time; the same recording does much more, also while somebody talks.
        if (!other.isInherited && run.strengthOverall < LEAST_STRENGTH) return
        val before = stretches.filter { goesOn(it, run) }.maxByOrNull { it.end - it.start }
        if (before != null) stretches -= before
        stretches += Stretch(before?.parts.orEmpty() + run, before?.isTold == true)
    }

    /** Both episodes play the same sound for as long as an opening lasts. */
    private fun repeated(stretch: Stretch): Finding? {
        val other = episodes[stretch.last.episode]
        var start = stretch.start
        val otherBeginning = other.pieces.minOfOrNull { it.start } ?: 0.0
        if (stretch.first.isFirstHeard || otherBeginning <= LATE_START && start - stretch.first.firstShift <= otherBeginning + WINDOW) {
            // As early as both episodes go.
            start = max(0.0, stretch.first.firstShift)
        }
        val here = HeardOpening(start, stretch.end)
        val shortest = if (stretch.strength >= CLEAR) OpeningRules.SHORTEST_CLEAR_REPEAT else OpeningRules.SHORTEST_REPEAT
        if (here.length < shortest || here.length > OpeningRules.LONGEST_OPENING) return null
        val there = HeardOpening(here.start - stretch.first.firstShift, here.end - stretch.last.shift)
        // Near the beginning of one and a quarter of an hour into the other, it is a scene told again.
        if (max(here.start, there.start) <= EARLY && abs(here.start - there.start) > LONGEST_MOVE) return null
        if (!goesOn(other, there)) return null
        return Finding(here, Basis.REPEATED, stretch.last.episode, there, stretch.isTold, strength = stretch.strength)
    }

    /** Where only the sound of the other episode stops, the opening may not, unless that is where the episode ends. */
    private fun goesOn(other: HeardEpisode, there: HeardOpening): Boolean {
        val beginning = other.pieces.minOfOrNull { it.start } ?: 0.0
        val end = if (other.isHeardToEnd) other.pieces.maxOf { it.end }.coerceIn(there.end - WINDOW, there.end + WINDOW) else there.end + WINDOW
        return there.start >= 0 && other.covers(max(if (beginning <= LATE_START) beginning else 0.0, there.start - WINDOW), end)
    }

    /**
     * The opening another season told the other episode, as long as both episodes play it. What they both
     * play right before it or after it belongs to it as well.
     */
    private fun whole(stretch: Stretch): Finding? {
        val other = episodes[stretch.last.episode]
        val opening = other.opening ?: return null
        val (first, last) = stretch.first to stretch.last
        if (first.last - first.shift <= opening.start || last.first - last.firstShift >= opening.end + WINDOW) return null
        val start = first.here(opening.start)
        val end = last.here(opening.end)
        // After a skip it is heard from its end.
        if (!first.isFirstHeard && stretch.start > start + OtherSeasonsMatcher.QUIET_EDGE || stretch.end < end - OtherSeasonsMatcher.QUIET_EDGE) return null
        val here = HeardOpening(
            start = max(0.0, if (stretch.start < start - OpeningRules.SAME_TIMES) stretch.start else start),
            end = if (stretch.end > end + OpeningRules.SAME_TIMES) stretch.end else end,
        )
        val there = HeardOpening(here.start - first.firstShift, here.end - last.shift)
        if (here.length > OpeningRules.LONGEST_OPENING || !goesOn(other, there)) return null
        return Finding(here, Basis.KNOWN, last.episode, there)
    }

    /** Two parts of one opening, with a middle between them that isn't the same. */
    private fun goesOn(stretch: Stretch, run: Run): Boolean = gap(stretch, run)?.let { it <= min(stretch.shortest, run.length) / 2 } ?: false

    /** The other part has only just begun, so its length says nothing yet. A few points agree by chance for long, and nothing waits for them. */
    private fun mayGoOn(stretch: Stretch, run: Run): Boolean =
        run.strengthOverall >= LEAST_STRENGTH && gap(stretch, run)?.let { it <= stretch.shortest / 2 } ?: false

    /** How long the middle is where it is longer. Null when it can't be one opening. */
    private fun gap(stretch: Stretch, run: Run): Double? {
        if (stretch.last.episode != run.episode || run.last + OVERLAP - stretch.start > OpeningRules.LONGEST_OPENING) return null
        val here = run.first - stretch.last.last
        val there = here - (run.firstShift - stretch.last.shift)
        return max(here, there).takeIf { min(here, there) >= -WINDOW && it <= LONGEST_CHANGE }
    }

    companion object {
        /** What is compared at once, and how often, in seconds. */
        const val WINDOW = 3.0
        const val HOP = 1.0

        /** A window is still recognized with this much of the opening in it, which tells the edges. */
        const val OVERLAP = 1.0

        /** Windows in a row before an opening another episode knows counts as found. */
        const val HITS_TO_KNOW = 3

        /**
         * …and before one that only two episodes told counts as heard in a third: a few seconds of the same
         * music play in more places. Of a short opening it is most of it.
         */
        const val HITS_TO_PROVE = 30.0

        /** The share of the windows that has to agree. */
        const val MOST_HITS = 0.6

        /** A longer silence between hits ends the stretch; speech over the music makes shorter ones. */
        const val PATIENCE = 6.0

        /** So much of an ending is its beginning, in seconds and as a share of it: the jingles come after that. */
        const val BEGINNING_SECONDS = 25.0
        const val BEGINNING_SHARE = 0.6

        /**
         * The sound can arrive a few seconds late, so an opening right at the start is first heard from its
         * middle. Heard this early, it is taken to have begun with the episode.
         */
        const val LATE_START = 10.0

        /** Two episodes count as the same place when their times differ by the same amount. */
        const val TOLERANCE = 0.35

        /**
         * Some title sequences change in the middle from episode to episode, so what comes after it is that
         * much earlier or later. The longest such middle…
         */
        const val LONGEST_CHANGE = 15.0

        /** …the windows in a row that tell the part after it from music that only repeats… */
        const val HITS_TO_CORRECT = 5

        /** …and the shortest part next to it, when nobody knows the opening yet. */
        const val SHORTEST_PART = 8.0

        /** The share of what was heard that has to agree, and the one that leaves no doubt. */
        const val LEAST_STRENGTH = 0.11
        const val CLEAR = 0.2

        /** The same recording without much over it. Music that only repeats a beat agrees less. */
        const val SURE = 0.4

        /** One that agrees so many times better than the one found before takes its place. */
        const val MUCH_STRONGER = 1.5

        /** A window after a hole that agrees less than this share of the ones before it is a stray one. */
        private const val STRAY = 0.5

        /** The windows that tell where an edge is, the one at the edge with them. */
        private const val AT_EDGE = 7

        /** Two episodes have their opening at about the same time, as long as it isn't later than this in one of them. */
        private const val EARLY = 900.0
        private const val LONGEST_MOVE = 600.0

        /** The sound can be over a little before the file is. */
        const val NEAR_END = 10.0
    }
}
