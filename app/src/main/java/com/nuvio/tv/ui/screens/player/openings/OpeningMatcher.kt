package com.nuvio.tv.ui.screens.player.openings

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Tells an opening from the places where an episode sounds the same as another one. */
internal class OpeningMatcher(
    /** More may come while it runs, at the end only: runs know them by their index. */
    var episodes: List<HeardEpisode>,
) {
    /** The episode compared with (an index), and the time in it that sounds the same. */
    data class Hit(val episode: Int, val time: Double)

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
     */
    data class Finding(
        val opening: HeardOpening,
        val basis: Basis,
        val other: Int,
        val taught: HeardOpening? = null,
        val isCorrection: Boolean = false,
        val isOfOtherEpisodes: Boolean = false,
    )

    /**
     * @property shift this episode's time less the other's.
     * @property isFirstHeard nothing was heard right before it, so it may have begun earlier.
     * @property telling the opening it belongs to, once it told one.
     */
    private class Run(val episode: Int, val shift: Double, val first: Double, val isFirstHeard: Boolean) {
        var last = first
        var hits = 1

        /** Of them, those in the opening the other episode knows, and those before it. */
        var hitsInOpening = 0
        var hitsBeforeOpening = 0
        var telling: Telling? = null
        val length get() = last - first
    }

    /** An opening the other episode knows, as it goes on here. [shift] is of the part heard last, and [last] when that was. */
    private class Telling(val episode: Int, val start: Double, var end: Double, var shift: Double, var last: Double, var hits: Int) {
        var isProven = false
    }

    /** The same sound in two episodes, in one part or more. */
    private class Stretch(val first: Run, val last: Run, val shortest: Double, val isTold: Boolean = false) {
        /** Something goes on right after it: it is told once that is over too. */
        var isHeld = true
        val start get() = first.first + WINDOW - OVERLAP
        val end get() = last.last + OVERLAP
    }

    private val runs = mutableListOf<Run>()
    private val tellings = mutableListOf<Telling>()
    private val stretches = mutableListOf<Stretch>()

    /** Two episodes can tell it at once, and each of them counts. */
    private val found = ArrayDeque<Finding>()

    /** Nothing was heard since the last gap in the sound. */
    private var isAfterGap = true
    private val otherSeasons = OtherSeasonsMatcher()

    /** The sound jumped (a seek, a lost buffer): what was going on has no known end. */
    fun gap() {
        isAfterGap = true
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
            var run = runs.firstOrNull { it.episode == hit.episode && abs(it.shift - shift) <= TOLERANCE && time - it.last <= PATIENCE }
            if (run == null) {
                run = Run(hit.episode, shift, time, isFirstHeard = isAfterGap).also(runs::add)
            } else if (run.last < time) {
                run.last = time
                run.hits++
            } else {
                continue
            }
            val opening = episodes[hit.episode].opening ?: continue
            if (hit.time <= opening.start - OVERLAP) run.hitsBeforeOpening++ else if (hit.time < opening.end - OVERLAP) run.hitsInOpening++
        }
        isAfterGap = false

        for (run in runs) if (run.last == time) known(run)?.let(found::add)
        val over = runs.filter { time - it.last > PATIENCE }
        runs -= over.toSet()
        over.forEach(::join)
        for ((index, stretch) in stretches.withIndex()) {
            if (!stretch.isHeld || runs.any { mayGoOn(stretch, it) }) continue
            stretch.isHeld = false
            val finding = (if (episodes[stretch.last.episode].isInherited) whole(stretch) else repeated(stretch)) ?: continue
            found += finding
            stretches[index] = Stretch(stretch.first, stretch.last, stretch.shortest, isTold = true).also { it.isHeld = false }
        }
        return found.removeFirstOrNull()
    }

    /** How far another season's opening was heard, or infinity once it is over. Null when none is there. */
    fun heardEnd(opening: HeardOpening): Double? = otherSeasons.heardEnd(opening)

    /** The other episode knows its opening, and this is it. */
    private fun known(run: Run): Finding? {
        val other = episodes[run.episode]
        val opening = other.opening ?: return null
        // Two episodes that go alike before it may share the whole scene, with the music in it.
        val needed = if (run.hitsBeforeOpening >= HITS_TO_KNOW) opening.hitsToProve else HITS_TO_KNOW.toDouble()
        if (run.hitsInOpening < needed) return null
        val there = run.last - run.shift
        val end = opening.end + run.shift
        if (there <= opening.start - OVERLAP || there >= opening.end - OVERLAP || end <= 0) return null
        if (other.isToldByBeginning && there > opening.start + min(BEGINNING_SECONDS, BEGINNING_SHARE * opening.length)) return null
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
                isCorrection = isCorrection, isOfOtherEpisodes = other.isOfOtherEpisodes,
            )

        val telling = run.telling
        if (telling == null) {
            tellings.lastOrNull { it.episode == run.episode && abs(it.shift - run.shift) <= TOLERANCE }?.let { same ->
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
            val start = opening.start + run.shift
            // A few notes of it in a scene at the very beginning: all of it wouldn't fit before them.
            if (start < -LATE_START) return null
            val new = Telling(run.episode, max(0.0, start), end, run.shift, run.last, run.hitsInOpening)
            tellings += new
            run.telling = new
            return finding(new, basis)
        }
        if (abs(telling.shift - run.shift) > TOLERANCE) return null
        telling.hits++
        telling.last = run.last
        // Enough of what two other episodes told was heard here as well.
        if (other.sameIn == null || telling.isProven || telling.hits < opening.hitsToProve) return null
        telling.isProven = true
        return finding(telling, Basis.KNOWN)
    }

    private val HeardOpening.hitsToProve get() = min(HITS_TO_PROVE, MOST_HITS * length / HOP)

    /**
     * The rest of an opening after a middle that is longer or shorter here. The part before it has to be
     * over: a refrain is in the other episode twice.
     */
    private fun goesOn(telling: Telling, run: Run): Boolean {
        val gap = run.first - telling.last
        return gap >= -WINDOW && gap - (run.shift - telling.shift) >= -WINDOW && abs(run.shift - telling.shift) <= LONGEST_CHANGE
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
        val before = stretches.filter { goesOn(it, run) }.maxByOrNull { it.end - it.start }
        if (before != null) stretches -= before
        stretches += if (before == null) Stretch(run, run, run.length) else Stretch(before.first, run, min(before.shortest, run.length), before.isTold)
    }

    /** Both episodes play the same sound for as long as an opening lasts. */
    private fun repeated(stretch: Stretch): Finding? {
        val other = episodes[stretch.last.episode]
        var start = stretch.start
        val otherBeginning = other.pieces.minOfOrNull { it.start } ?: 0.0
        if (stretch.first.isFirstHeard || otherBeginning <= LATE_START && start - stretch.first.shift <= otherBeginning + WINDOW) {
            // As early as both episodes go.
            start = max(0.0, stretch.first.shift)
        }
        val here = HeardOpening(start, stretch.end)
        if (here.length < OpeningRules.SHORTEST_REPEAT || here.length > OpeningRules.LONGEST_OPENING) return null
        val there = HeardOpening(here.start - stretch.first.shift, here.end - stretch.last.shift)
        if (!goesOn(other, there)) return null
        return Finding(here, Basis.REPEATED, stretch.last.episode, there, stretch.isTold)
    }

    /** Where only the sound of the other episode stops, the opening may not. */
    private fun goesOn(other: HeardEpisode, there: HeardOpening): Boolean {
        val beginning = other.pieces.minOfOrNull { it.start } ?: 0.0
        return there.start >= 0 && other.covers(max(if (beginning <= LATE_START) beginning else 0.0, there.start - WINDOW), there.end + WINDOW)
    }

    /**
     * The opening another season told the other episode, as long as both episodes play it. What they both
     * play right before it or after it belongs to it as well.
     */
    private fun whole(stretch: Stretch): Finding? {
        val other = episodes[stretch.last.episode]
        val opening = other.opening ?: return null
        val (first, last) = stretch.first to stretch.last
        if (first.last - first.shift <= opening.start || last.first - last.shift >= opening.end + WINDOW) return null
        val start = opening.start + first.shift
        val end = opening.end + last.shift
        // After a skip it is heard from its end.
        if (!first.isFirstHeard && stretch.start > start + OtherSeasonsMatcher.QUIET_EDGE || stretch.end < end - OtherSeasonsMatcher.QUIET_EDGE) return null
        val here = HeardOpening(
            start = max(0.0, if (stretch.start < start - OpeningRules.SAME_TIMES) stretch.start else start),
            end = if (stretch.end > end + OpeningRules.SAME_TIMES) stretch.end else end,
        )
        val there = HeardOpening(here.start - first.shift, here.end - last.shift)
        if (here.length > OpeningRules.LONGEST_OPENING || !goesOn(other, there)) return null
        return Finding(here, Basis.KNOWN, last.episode, there)
    }

    /** Two parts of one opening, with a middle between them that isn't the same. */
    private fun goesOn(stretch: Stretch, run: Run): Boolean = gap(stretch, run)?.let { it <= min(stretch.shortest, run.length) / 2 } ?: false

    /** The other part has only just begun, so its length says nothing yet. */
    private fun mayGoOn(stretch: Stretch, run: Run): Boolean = gap(stretch, run)?.let { it <= stretch.shortest / 2 } ?: false

    /** How long the middle is where it is longer. Null when it can't be one opening. */
    private fun gap(stretch: Stretch, run: Run): Double? {
        if (stretch.last.episode != run.episode || run.last + OVERLAP - stretch.start > OpeningRules.LONGEST_OPENING) return null
        val here = run.first - stretch.last.last
        val there = here - (run.shift - stretch.last.shift)
        return max(here, there).takeIf { min(here, there) >= -WINDOW && it <= LONGEST_CHANGE }
    }

    companion object {
        /** What is compared at once, and how often, in seconds. */
        const val WINDOW = 3.0
        const val HOP = 1.0

        /** A window is still recognized with this much of the opening in it, which tells the edges. */
        const val OVERLAP = 2.0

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
    }
}
