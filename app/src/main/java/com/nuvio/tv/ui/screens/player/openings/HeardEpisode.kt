package com.nuvio.tv.ui.screens.player.openings

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.Serializable

/** Where an opening is, in seconds of the episode. */
@Serializable
internal data class HeardOpening(val start: Double, val end: Double) {
    val length: Double get() = end - start

    fun hasSameTimes(other: HeardOpening): Boolean =
        abs(start - other.start) < OpeningRules.SAME_TIMES && abs(end - other.end) < OpeningRules.SAME_TIMES

    /** Two that tell the same opening, if not to the second. */
    fun isSamePlace(other: HeardOpening): Boolean =
        min(end, other.end) - max(start, other.start) >= OpeningRules.SAME_PLACE * max(length, other.length)
}

/**
 * How the beginning of one episode sounded, to know the same opening in other episodes. Only its
 * fingerprints are kept (about 11 KB a minute); no sound can be made from them.
 */
@Serializable
internal data class HeardEpisode(
    val episode: Int,
    val pieces: List<Piece> = emptyList(),
    /** Null while nothing has told where it is. */
    val opening: HeardOpening? = null,
    /** Only a community database or another viewer told where it is, or an episode like that did. */
    val isUnsure: Boolean = false,
    /** Two episodes told it together, and it's none of the season's ready-made ones: a dub's own song. */
    val isNewSong: Boolean = false,
    /**
     * The episodes that told the opening only by sounding the same. Two of them can share a scene or a
     * piece of music as well: null once a third one has it too, and when something else told it.
     */
    val sameIn: List<Int>? = null,
    /**
     * Set only to compare with, never kept: another season may play a shorter cut of the same recording,
     * so where it ends is measured and not taken over.
     */
    val isOfAnotherSeason: Boolean = false,
    /**
     * Only another season told it so far, and this one may play more: false once two of its episodes
     * were compared past both ends.
     */
    val isInherited: Boolean = false,
) {
    /** Sound without a gap, at most [OpeningListener.PIECE_SECONDS] of it. [signature] is its fingerprint in Base64. */
    @Serializable
    data class Piece(val start: Double, val duration: Double, val signature: String) {
        val end: Double get() = start + duration
    }

    val hasSureOpening: Boolean get() = opening != null && !isUnsure

    /** Good enough for other viewers. */
    val isCertain: Boolean get() = hasSureOpening && sameIn == null

    val seconds: Double get() = pieces.sumOf { it.duration }

    /** Seconds of the opening that were heard: what the next episodes are compared with. */
    val heardOpeningSeconds: Double
        get() = opening?.let { opening -> pieces.sumOf { max(0.0, min(it.end, opening.end) - max(it.start, opening.start)) } } ?: 0.0

    /** A part of the opening helps on this device, but would take the place of a whole one in the database. */
    val hasWholeOpening: Boolean get() = opening != null && heardOpeningSeconds >= 0.9 * opening.length

    /** Without the pieces the opening has no part in, once it is known. */
    val trimmed: HeardEpisode
        get() = opening?.let { opening -> copy(pieces = pieces.filter { it.end > opening.start && it.start < opening.end }) } ?: this

    /** Whether everything between the two times was heard. */
    fun covers(start: Double, end: Double): Boolean {
        var reached = start
        for (piece in pieces.sortedBy { it.start }) {
            if (piece.end <= reached) continue
            if (piece.start > reached + 0.5) return false
            reached = piece.end
            if (reached >= end) return true
        }
        return reached >= end
    }
}
