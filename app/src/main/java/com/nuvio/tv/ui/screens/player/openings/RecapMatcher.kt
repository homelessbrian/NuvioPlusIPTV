package com.nuvio.tv.ui.screens.player.openings

import kotlin.math.abs
import kotlin.math.max

/**
 * Tells where an episode's recap is from how the same episode sounded in another release. The two go alike from
 * one end to the other, so a few seconds of the recap in the same place say where all of it is.
 */
internal class RecapMatcher(sounds: List<HeardEpisode>) {
    private class Run(val recap: Int, val shift: Double, var last: Double, var strengthOfAll: Double) {
        var hits = 1
    }

    private val recaps = sounds.map { it.opening }
    private val runs = mutableListOf<Run>()

    /** Takes the window that begins at [time]; returns the recap once it is certain. */
    fun add(time: Double, hits: List<OpeningMatcher.Hit>): HeardOpening? {
        runs.removeAll { time - it.last > OpeningMatcher.PATIENCE }
        for (hit in hits) {
            // The scenes around it are in the pieces as well, but only the recap itself counts.
            val recap = recaps.getOrNull(hit.episode)?.takeIf { hit.time >= it.start - OpeningMatcher.WINDOW && hit.time < it.end } ?: continue
            val shift = time - hit.time
            val run = runs.firstOrNull { it.recap == hit.episode && abs(it.shift - shift) <= OpeningMatcher.TOLERANCE }
            if (run == null) {
                runs += Run(hit.episode, shift, time, hit.strength)
                continue
            }
            if (run.last < time) {
                run.last = time
                run.hits++
                run.strengthOfAll += hit.strength
            }
            if (run.hits >= HITS_TO_KNOW && run.strengthOfAll >= OpeningMatcher.LEAST_STRENGTH * run.hits) return HeardOpening(max(0.0, recap.start + shift), recap.end + shift)
        }
        return null
    }

    companion object {
        const val HITS_TO_KNOW = 4

        /** What is kept of a recap, in minutes and in seconds. */
        const val MOST_PIECES = 2
        const val LEAST_HEARD = 20.0
    }
}
