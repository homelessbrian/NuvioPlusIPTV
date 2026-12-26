package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Basis
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.HITS_TO_CORRECT
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.HOP
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.LATE_START
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.LONGEST_CHANGE
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.MOST_HITS
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.OVERLAP
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.PATIENCE
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.TOLERANCE
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Companion.WINDOW
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Finding
import com.nuvio.tv.ui.screens.player.openings.OpeningMatcher.Hit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Follows other seasons' openings in an episode of a season nobody knows yet.
 *
 * A new season often plays the same recording, but not always all of it: a shorter cut, a middle that is
 * longer, or another speed of the picture. So it is told as soon as it begins, and its end is put right as
 * it goes on.
 */
internal class OtherSeasonsMatcher {
    /**
     * The same sound here and there, without a jump.
     *
     * @property firstShift this episode's time less the other's at the first window, and [shift] at the last
     * one. They differ when one of the two plays faster.
     * @property isFirstHeard nothing was heard right before it, so it may have begun earlier.
     */
    private class Run(val episode: Int, val first: Double, val firstShift: Double, val isFirstHeard: Boolean) {
        var shift = firstShift
        var last = first
        var hits = 1

        /** The longest time in it without a hit: somebody talks over the music. */
        var silence = 0.0

        /** The opening it belongs to. */
        var play: Play? = null

        /** Most windows in between have to agree, not just a few. */
        val isDense get() = hits >= MOST_HITS * (last - first) / HOP
    }

    /**
     * Another season's opening as it plays here, in one part or more.
     *
     * @property isWhole it begins like there.
     * @property end as it was told last.
     */
    private class Play(
        val episode: Int, val start: Double, val isWhole: Boolean,
        var shift: Double, var last: Double, var silence: Double, var end: Double,
    ) {
        var isOver = false

        /** The sound jumped, so nobody knows where it ends. */
        var isCutOff = false
    }

    private val runs = mutableListOf<Run>()
    private val plays = mutableListOf<Play>()
    private var isAfterGap = true

    /** The sound jumped (a seek, a lost buffer). */
    fun gap() {
        isAfterGap = true
        runs.clear()
        plays.forEach { if (!it.isOver) it.isCutOff = true }
    }

    /** Takes the window that begins at [time], with the hits in the other seasons' [episodes]. */
    fun add(time: Double, hits: List<Hit>, episodes: List<HeardEpisode>): List<Finding> {
        for (hit in hits) {
            // What plays around the opening in both seasons, a logo or a recap, is no part of it.
            val opening = episodes[hit.episode].opening ?: continue
            if (hit.time > opening.start - WINDOW + OVERLAP && hit.time < opening.end - OVERLAP) note(hit, time)
        }
        isAfterGap = false

        val found = mutableListOf<Finding>()
        for (run in runs) {
            if (run.last != time) continue
            val opening = episodes[run.episode].opening ?: continue
            val play = run.play ?: plays.lastOrNull { goesOn(it, run) }
            run.play = play
            (if (play != null) goOn(play, run, opening) else begin(run, opening))?.let(found::add)
        }
        for (play in plays) {
            if (play.isOver || play.isCutOff || time - play.last <= PATIENCE) continue
            // The next part may have just begun.
            if (runs.any { it.play == null && mayBelong(it, play) }) continue
            play.isOver = true
            episodes[play.episode].opening?.let { end(play, it) }?.let(found::add)
        }
        runs.removeAll { time - it.last > PATIENCE }
        return found
    }

    /** How far the opening was heard, or infinity once it is over. Null when it isn't one of these. */
    fun heardEnd(opening: HeardOpening): Double? {
        val same = plays.filter { abs(it.start - opening.start) <= OpeningRules.SAME_TIMES }
        if (same.isEmpty()) return null
        return same.filter { !it.isOver }.maxOfOrNull { it.last + OVERLAP } ?: Double.POSITIVE_INFINITY
    }

    private fun note(hit: Hit, time: Double) {
        val shift = time - hit.time
        val run = runs.firstOrNull { it.episode == hit.episode && abs(it.shift - shift) <= TOLERANCE && time - it.last <= PATIENCE }
        if (run == null) {
            runs += Run(hit.episode, time, shift, isAfterGap)
        } else if (run.last < time) {
            run.silence = max(run.silence, time - run.last - HOP)
            run.shift = shift
            run.last = time
            run.hits++
        }
    }

    /** Nothing told it yet, and this is it. The button doesn't wait for its end. */
    private fun begin(run: Run, opening: HeardOpening): Finding? {
        val start = opening.start + run.firstShift
        val heard = run.first + WINDOW - OVERLAP
        val isWhole = heard - start <= QUIET_EDGE
        val end = opening.end + run.shift
        if (!run.isDense || run.hits < (if (isWhole || run.isFirstHeard) HITS_TO_BEGIN else HITS_TO_BEGIN_INSIDE)) return null
        // A refrain is there twice, and the opening goes on in the place where it was found first.
        if (plays.any { it.episode == run.episode && !it.isOver && !it.isCutOff }) return null
        val begins = max(0.0, if (isWhole || run.isFirstHeard) start else heard)
        if (end <= begins || end - begins > OpeningRules.LONGEST_OPENING) return null
        val play = Play(run.episode, begins, isWhole || run.isFirstHeard && run.first <= LATE_START, run.shift, run.last, run.silence, end)
        plays += play
        run.play = play
        return finding(play, Basis.GUESSED, isCorrection = false)
    }

    private fun goOn(play: Play, run: Run, opening: HeardOpening): Finding? {
        val wasOver = play.isOver
        val between = if (isSamePlace(run, play)) run.first - play.last - HOP else 0.0
        play.silence = maxOf(play.silence, run.silence, between)
        play.shift = run.shift
        play.last = run.last
        play.isOver = false
        play.isCutOff = false
        val end = opening.end + run.shift
        if (!wasOver && abs(end - play.end) <= OpeningRules.SAME_TIMES) return null
        play.end = end
        return finding(play, Basis.GUESSED, isCorrection = true)
    }

    /** Where it ended here: like there, or where the sound stopped being the same. */
    private fun end(play: Play, opening: HeardOpening): Finding? {
        val last = opening.end + play.shift
        val heard = play.last + OVERLAP
        val hasEnd = last - heard <= QUIET_EDGE + min(play.silence, PATIENCE)
        play.end = if (hasEnd) last else heard
        // A third season plays more of the same opening, and so does this one.
        val isPartOfLonger = plays.any {
            it.episode != play.episode && !it.isOver && it.start <= play.start + OpeningRules.SAME_TIMES && it.last > play.last + OpeningRules.SAME_TIMES
        }
        if (isPartOfLonger) return null
        return finding(play, if (hasEnd && play.isWhole) Basis.INHERITED else Basis.GUESSED, isCorrection = true)
    }

    private fun finding(play: Play, basis: Basis, isCorrection: Boolean) =
        Finding(HeardOpening(play.start, play.end), basis, play.episode, isCorrection = isCorrection)

    /** Whether this run is the next part of the opening, once enough of it was heard after the last one. */
    private fun goesOn(play: Play, run: Run): Boolean =
        mayBelong(run, play) && (isSamePlace(run, play) || run.last - max(run.first, play.last) >= HITS_TO_CORRECT * HOP)

    private fun mayBelong(run: Run, play: Play): Boolean {
        if (run.episode != play.episode || run.last <= play.last || run.last - play.start > OpeningRules.LONGEST_OPENING) return false
        // The same place once more, after somebody talked over it.
        if (isSamePlace(run, play)) return true
        // Another part of it: a middle was left out, or another one put in.
        val begins = max(run.first, play.last)
        val there = begins - run.shift
        return begins - play.last <= LONGEST_CHANGE && there - (play.last - play.shift) >= -LONGEST_CHANGE
    }

    private fun isSamePlace(run: Run, play: Play) = abs(run.firstShift - play.shift) <= TOLERANCE

    companion object {
        /** Windows that agree before an opening counts as begun, when it begins like there… */
        const val HITS_TO_BEGIN = 5

        /** …and when it begins from the middle: a few seconds of the song may only play in a scene. */
        const val HITS_TO_BEGIN_INSIDE = 20

        /** The first and the last seconds are often too quiet to be recognized. */
        const val QUIET_EDGE = 5.0
    }
}
