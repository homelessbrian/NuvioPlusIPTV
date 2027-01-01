package com.nuvio.tv.ui.screens.player.openings

import com.nuvio.tv.data.repository.SkipInterval
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What this device found out about one episode's file, for everybody else who will watch it. Sent only when
 * sharing is turned on. Nothing in it tells which add-on or link it came from, and the file's name is there
 * only as a hash.
 */
@Serializable
internal data class OpeningContribution(
    val format: Int = 1,
    val app: String,
    /** The database keeps it with everything this finding says, so that what Android told can be picked out. */
    val platform: String = "android",
    /** The database's file and the episode in it ([OpeningEpisode]). */
    val show: String,
    val season: Int,
    val episode: Int,
    /** "season" and "episode" as Nuvio shows them, and the show at "imdb", "mal", "anilist", "kitsu". */
    val ids: Map<String, String>,
    val title: String,
    /** Together they tell the same file again. */
    val size: Long? = null,
    val duration: Double,
    /** [SharedOpenings.nameHash]. */
    val nameHash: String? = null,
    /** Of the sound that played: a dub can have an opening of its own. */
    val audioLanguage: String? = null,
    val opening: Times? = null,
    val ending: Times? = null,
    val recap: Times? = null,
    /** How the opening sounds, when the database has no song for it. */
    val learned: HeardEpisode? = null,
    /** How a part of the recap sounds: another release of the episode is known by it. */
    val recapSound: HeardEpisode? = null,
    /** "opening", "ending" and "recap": what another viewer told doesn't fit, and nothing else is there. */
    val wrong: List<String>? = null,
    val refused: List<Refusal>? = null,
    val themes: List<String> = emptyList(),
) {
    /**
     * A time the viewer said doesn't fit, as it was: with it the mistake can be looked into. It is no voice about
     * the right time, that's what [wrong] is for. [basis] is what the sound went by, [at] where the viewer was.
     */
    @Serializable
    data class Refusal(
        val kind: String, val start: Double, val end: Double, val source: String, val basis: String? = null, val at: Double, val engine: String,
    )

    /** [source] is what told it: "sound" or "chapters". */
    @Serializable
    data class Times(val start: Double, val end: Double, val source: String)

    /** Times say nothing without a way to tell the file, and the opening's fingerprint nothing without its times. */
    val isEmpty: Boolean
        get() = recapSound == null &&
            (opening == null && ending == null && recap == null && wrong == null && refused == null || (size ?: 0) <= 0 && nameHash == null)

    /** What waits for a third episode; the rest goes at once. */
    val onlyOpening: OpeningContribution get() = copy(ending = null, recap = null, recapSound = null, wrong = null, refused = null)

    /** The inbox takes 65,536 characters at once, and each of the two fingerprints is up to a half of it. */
    val parts: List<OpeningContribution>
        get() = listOf(
            copy(recapSound = null), copy(opening = null, ending = null, recap = null, learned = null, wrong = null, refused = null),
        ).filterNot { it.isEmpty }

    /** Without what the database has already; null when nothing is left. [others] is what those who share the other way told. */
    fun adding(shared: SharedOpenings?, others: SharedOpenings?): OpeningContribution? {
        val files = listOfNotNull(shared, others).mapNotNull { it.file(season, episode, size, duration, nameHash) }
        fun isKnown(times: Times?, known: HeardOpening?) = times != null && known != null && HeardOpening(times.start, times.end).hasSameTimes(known)
        val known = listOfNotNull(shared, others).flatMap { it.openings }.count { it.season == season && it.language == audioLanguage }
        val recaps = listOfNotNull(shared, others).flatMap { it.recaps }
        val missing = learned.takeIf { known < OpeningSoundStore.MOST_KNOWN }
        // Somebody may have put it right by now.
        val there = shared?.file(season, episode, size, duration, nameHash)
        val stillWrong = wrong?.filter { kind -> (if (kind == "opening") there?.opening else if (kind == "recap") there?.recap else there?.ending) != null }
        val new = copy(
            // The database takes a fingerprint only with the opening's times. Other times are sent: with
            // enough of them the database corrects itself.
            opening = opening.takeIf { missing != null || files.none { file -> isKnown(opening, file.opening) } },
            ending = ending.takeIf { files.none { file -> isKnown(ending, file.ending) } },
            recap = recap.takeIf { files.none { file -> isKnown(recap, file.recap) } },
            learned = missing,
            recapSound = recapSound.takeIf { SharedOpenings.Recap(season, episode, audioLanguage) !in recaps },
            wrong = stillWrong?.ifEmpty { null },
        )
        return new.takeUnless { it.isEmpty }
    }

    /** The same finding isn't sent twice, but another time for the same file is. */
    val key: String
        get() {
            fun about(times: Times) = (times.start / 5).roundToInt()
            val what = listOfNotNull(opening?.let { "opening${about(it)}" }, ending?.let { "ending${about(it)}" }, learned?.let { "learned" },
                recap?.let { "recap${about(it)}" }, recapSound?.let { "recap-sound" }) +
                wrong.orEmpty().map { "wrong-$it" } + refused.orEmpty().map { "refused-${it.kind}${it.start.roundToInt()}" }
            return sha256("$show:$season:$episode:${size ?: 0}:${duration.toInt()}:${what.joinToString(",")}").take(24)
        }

    companion object {
        /** Times measured on the file itself. A community database's are its own, and may come from another release. */
        private val SOURCES = setOf(OpeningRules.SOUND, "chapters")

        fun times(interval: SkipInterval?, duration: Double): Times? {
            if (interval == null || interval.provider !in SOURCES || interval.startTime < 0 || interval.endTime > duration + 1) return null
            if (OpeningRules.isRecap(interval) && OpeningRules.toldRecap(HeardOpening(interval.startTime, interval.endTime), duration, "") == null) return null
            if (interval.endTime - interval.startTime < OpeningRules.SHORTEST_SKIP) return null
            return Times(rounded(interval.startTime), rounded(min(interval.endTime, duration)), interval.provider)
        }

        /** The opening's part of the episode, without what only this device needs to know. */
        fun learned(heard: HeardEpisode): HeardEpisode? {
            val opening = heard.opening?.takeIf { heard.hasWholeOpening } ?: return null
            return HeardEpisode(heard.episode, heard.trimmed.pieces, HeardOpening(rounded(opening.start), rounded(opening.end)))
        }

        fun rounded(seconds: Double) = (seconds * 100).roundToLong() / 100.0
    }
}

/** What waits to be sent, and what must not be sent yet. Not thread-safe. */
internal class OpeningOutbox(private val folder: File) {
    enum class Answer { ACCEPTED, /** It never will be. */ REFUSED, NOT_NOW }

    /** An opening only two episodes told ([toldBy]), by the show and season Nuvio keeps their sound under. */
    @Serializable
    data class Held(val show: String, val season: Int, val episode: Int, val toldBy: List<Int>, val finding: OpeningContribution)

    private val held = File(folder, "held")
    private val sentFile = File(folder, "sent")

    fun add(finding: OpeningContribution) {
        val known = sent()
        for (part in finding.parts) if (part.key !in known) File(folder, "${part.key}.json").replaceText(json.encodeToString(part))
        folder.pruneWaiting()
    }

    suspend fun flush(send: suspend (String) -> Answer) {
        for (file in folder.waiting()) {
            val text = runCatching { file.readText() }.getOrNull() ?: continue
            if (send(text) == Answer.NOT_NOW) return
            file.delete()
            sentFile.replaceText((sent() + file.nameWithoutExtension).takeLast(MOST_REMEMBERED).joinToString("\n"))
        }
    }

    /** Until a third episode has it too: two of them can share a scene. */
    fun hold(finding: OpeningContribution, show: String, season: Int, episode: Int, toldBy: List<Int>) {
        if (finding.isEmpty) return
        File(held, "${finding.key}.json").replaceText(json.encodeToString(Held(show, season, episode, toldBy, finding)))
        held.pruneWaiting()
    }

    /** What the [proven] episodes told, to be sent now. */
    fun release(show: String, season: Int, proven: Set<Int>): List<OpeningContribution> =
        held(show, season).filter { (_, one) -> proven.containsAll(one.toldBy) }.map { (file, one) ->
            file.delete()
            one.finding
        }

    /** The episode's opening is another one; without an [episode] all of the season's. */
    fun drop(show: String, season: Int, episode: Int?) =
        held(show, season).forEach { (file, one) -> if (episode == null || one.episode == episode) file.delete() }

    private fun held(show: String, season: Int): List<Pair<File, Held>> = held.waiting().mapNotNull { file ->
        runCatching { file to json.decodeFromString<Held>(file.readText()) }.getOrNull()
    }.filter { (_, one) -> one.show == show && one.season == season }

    private fun sent(): List<String> = runCatching { sentFile.readLines() }.getOrDefault(emptyList())

    /** The oldest first. */
    private fun File.waiting(): List<File> = listFiles { file -> file.extension == "json" }.orEmpty().sortedBy { it.lastModified() }

    private fun File.pruneWaiting() = waiting().dropLast(MOST_WAITING).forEach { it.delete() }

    companion object {
        private const val MOST_WAITING = 50
        private const val MOST_REMEMBERED = 500

        /** The database wants the format's number and an empty list too. */
        private val json = Json(OpeningJson) { encodeDefaults = true }
    }
}
