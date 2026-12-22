package com.nuvio.tv.livetv.sports

import android.content.Context
import android.icu.text.MessageFormat
import com.nuvio.tv.R
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

enum class MatchIncidentKind { SCORE, SUBSTITUTION, YELLOW_CARD, RED_CARD, CARD, INJURY, TACTICAL_CHANGE }

enum class MatchIncidentSource { ESPN, THE_SPORTS_DB, HOCKEYTECH, MILB }

data class MatchIncident(
    val id: String,
    val kind: MatchIncidentKind,
    val clock: String,
    val teamId: String?,
    val teamAbbr: String?,
    val text: String,
    val source: MatchIncidentSource,
    val awayScore: String? = null,
    val homeScore: String? = null,
)

internal object SportsMatchIncidents {
    const val SOURCE_FIELD = "nuvioMatchIncidentSource"
    const val MOMENTS_FIELD = "nuvioMatchMoments"

    private val matchMinute = Regex("""(\d{1,3})\s*['’]?\s*(?:\+\s*(\d{1,2})\s*['’]?)?""")
    private val inningClock = Regex("""(?i)(?:(top|bot(?:tom)?)\s+)?(\d+)(?:st|nd|rd|th)?""")
    private val timeClock = Regex("""(\d{1,3}):(\d{2}(?:\.\d+)?)""")
    private val camelCase = Regex("([a-z0-9])([A-Z])")
    private val separator = Regex("[^a-z0-9]+")
    private val spaces = Regex("\\s+")
    private val injuryDelay = Regex("""^Delay in (?:the )?match because of an injury\b""", RegexOption.IGNORE_CASE)
    private val invalidScore = Regex("""\b(disallowed|overturned|cancelled|canceled|miss(?:ed)?|saved|attempt|no goal|goal kick)\b""")
    private val scoringTypes = setOf(
        "goal", "normal goal", "own goal", "penalty goal", "penalty scored", "made penalty",
        "goal header", "goal penalty", "goal free kick", "goal right footed", "goal left footed", "goal volley",
        "try", "penalty try", "conversion", "drop goal", "touchdown", "field goal",
    )

    private data class Candidate(
        val incident: MatchIncident,
        val path: String,
        val providerId: String?,
        val order: Long?,
        val sequence: Long?,
        val descriptionKey: String,
    )

    fun parse(root: JSONObject, event: SportsEvent, sport: Sport, context: Context? = null): List<MatchIncident> {
        val source = MatchIncidentSource.entries.firstOrNull { it.name == root.field(SOURCE_FIELD) }
            ?: MatchIncidentSource.ESPN
        // Period ordinals ("1st", "2nd"…) in the language on screen; English when no Context
        // is passed (tests, or callers that have none).
        val ordinalFormat = Standings.ordinalFormat(context)
        val competition = root.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)
        val abbreviations = buildMap {
            for (side in event.sides) put(side.team.id, side.team.abbr.ifBlank { side.team.name })
            for (competitor in competition?.optJSONArray("competitors").objects()) {
                val team = competitor.optJSONObject("team") ?: continue
                val id = team.field("id") ?: continue
                val abbr = team.field("abbreviation") ?: team.field("shortDisplayName") ?: continue
                put(id, abbr)
            }
        }
        val candidates = if (source == MatchIncidentSource.THE_SPORTS_DB) {
            root.optJSONArray(MOMENTS_FIELD).objects().mapIndexedNotNull { index, moment ->
                tsdbMoment(moment, event, sport, index, context)
            }
        } else buildList {
            for ((path, rows) in listOf(
                "plays" to root.optJSONArray("plays"),
                "keyEvents" to root.optJSONArray("keyEvents"),
                "scoringPlays" to root.optJSONArray("scoringPlays"),
                "details" to competition?.optJSONArray("details"),
                "commentary" to root.optJSONArray("commentary"),
            )) {
                rows.objects().forEachIndexed { index, row ->
                    summaryIncident(row, source, sport, path, index, abbreviations, ordinalFormat)?.let(::add)
                }
            }
        }
        return unique(candidates).sortedWith(compareBy({ it.order ?: Long.MAX_VALUE }, { it.sequence ?: Long.MAX_VALUE }))
            .map { it.incident }
    }

    private fun summaryIncident(
        row: JSONObject,
        source: MatchIncidentSource,
        sport: Sport,
        path: String,
        index: Int,
        abbreviations: Map<String, String>,
        ordinalFormat: MessageFormat?,
    ): Candidate? {
        // Commentary entries may carry their structured event under "play".
        val play = row.optJSONObject("play") ?: row
        val type = play.optJSONObject("type")
        val labels = listOfNotNull(type?.field("text"), type?.field("type"), type?.field("name"), play.field("type"))
        val commentaryText = row.field("text")
        val kind = when {
            play.optBoolean("redCard") -> MatchIncidentKind.RED_CARD
            play.optBoolean("yellowCard") -> MatchIncidentKind.YELLOW_CARD
            // ESPN supplies explicitly announced injury stoppages as commentary without a play object.
            path == "commentary" && row === play && commentaryText?.let(injuryDelay::containsMatchIn) == true ->
                MatchIncidentKind.INJURY
            else -> classify(labels, if (path == "scoringPlays") true else play.opt("scoringPlay") as? Boolean)
        } ?: return null
        val team = play.optJSONObject("team")
        val teamId = team?.field("id") ?: play.field("teamId")
        val teamName = team?.field("abbreviation") ?: abbreviations[teamId] ?: team?.field("displayName")
        val clockObject = play.optJSONObject("clock") ?: row.optJSONObject("time")
        val rawClock = clockObject?.field("displayValue") ?: play.field("clock") ?: row.field("time").orEmpty()
        val period = play.optJSONObject("period")
        val periodNumber = period?.optInt("number")?.takeIf { it > 0 }
        val periodLabel = period?.field("displayValue") ?: periodNumber?.let { ordinal(it, ordinalFormat) }
        val clock = if (sport.homeFirst || sport == Sport.BASEBALL && inningClock.matches(rawClock)) rawClock
            else listOfNotNull(periodLabel, rawClock.takeIf { it.isNotEmpty() }).joinToString(" · ")
        val people = play.optJSONArray("participants") ?: play.optJSONArray("athletesInvolved")
        val players = people.objects().mapNotNull { athlete ->
            (athlete.optJSONObject("athlete") ?: athlete).let { it.field("displayName") ?: it.field("shortName") }
        }.joinToString(" · ")
        val description = play.field("text") ?: commentaryText ?: play.field("shortText")
            ?: play.field("description") ?: players.ifEmpty { labels.firstOrNull() } ?: return null
        val providerId = play.field("id")
        val awayScore = play.field("awayScore")
        val homeScore = play.field("homeScore")
        return Candidate(
            incident = MatchIncident(
                id = "${source.name}:${providerId?.let { "id:$it" } ?: "$path:$index"}",
                kind = kind,
                clock = clock,
                teamId = teamId,
                teamAbbr = teamName,
                text = description,
                source = source,
                awayScore = awayScore,
                homeScore = homeScore,
            ),
            path = path,
            providerId = providerId,
            order = matchOrder(sport, source, rawClock, periodNumber, periodLabel, clockObject?.optDouble("value")),
            sequence = (play.field("sequenceNumber") ?: row.field("sequence"))?.toLongOrNull(),
            descriptionKey = description.lowercase(Locale.ROOT).replace(spaces, " "),
        )
    }

    private fun tsdbMoment(row: JSONObject, event: SportsEvent, sport: Sport, index: Int, context: Context?): Candidate? {
        val label = row.field("kind") ?: return null
        val detail = row.field("detail")
        val kind = classify(listOfNotNull(detail, label)) ?: return null
        val rawClock = row.field("min").orEmpty()
        val clock = rawClock.takeIf { it.isNotEmpty() }?.let { if (it.endsWith("'")) it else "$it'" }.orEmpty()
        val team = if (!row.has("home")) null else (if (row.optBoolean("home")) event.home else event.away)?.team
        val player = row.field("player")
        val description = listOfNotNull(
            player,
            row.field("assist")?.takeIf { kind == MatchIncidentKind.SCORE }?.let { context?.getString(R.string.iptv_sports_moment_assist, it) ?: "(assist: $it)" },
            detail?.takeUnless { it.equals("Normal Goal", ignoreCase = true) },
        ).joinToString(" ").ifEmpty { label }
        return Candidate(
            incident = MatchIncident("${MatchIncidentSource.THE_SPORTS_DB.name}:moments:$index", kind,
                clock, team?.id, team?.abbr, description, MatchIncidentSource.THE_SPORTS_DB),
            path = "moments",
            providerId = null,
            order = matchOrder(sport, MatchIncidentSource.THE_SPORTS_DB, rawClock, null, null, null),
            sequence = null,
            descriptionKey = description.lowercase(Locale.ROOT).replace(spaces, " "),
        )
    }

    private fun classify(labels: List<String>, explicitScore: Boolean? = null): MatchIncidentKind? {
        val words = labels.map(::wordsOf)
        for (word in words) when (word.text) {
            "second yellow", "second yellow card", "yellow red card", "red card", "red" -> return MatchIncidentKind.RED_CARD
            "yellow card", "yellow", "booking" -> return MatchIncidentKind.YELLOW_CARD
            "sub", "subst", "substitution", "substitute", "player substitution", "injury substitution", "tactical substitution",
            "offensive substitution", "defensive substitution", "pitching substitution" -> return MatchIncidentKind.SUBSTITUTION
            "injury", "injury delay", "injury timeout", "injury stoppage" -> return MatchIncidentKind.INJURY
            "formation change", "change of formation", "tactical change", "tactical adjustment" -> return MatchIncidentKind.TACTICAL_CHANGE
        }
        if (words.any { it.text == "card" }) return MatchIncidentKind.CARD
        if (words.any { it.notAScore }) return null
        val isScore = explicitScore ?: words.any { it.text in scoringTypes }
        return MatchIncidentKind.SCORE.takeIf { isScore }
    }

    /** A label in plain words ("formationChange" -> "formation change"), and whether it says a score didn't count. */
    private class LabelWords(val text: String, val notAScore: Boolean)

    /** A game's hundreds of plays share a few dozen labels ("Jump Shot"), and are read again every 25 seconds. */
    private val labelWords = java.util.concurrent.ConcurrentHashMap<String, LabelWords>()

    private fun wordsOf(label: String): LabelWords = labelWords[label] ?: run {
        val text = label.replace(camelCase, "$1 $2").lowercase(Locale.ROOT).replace(separator, " ").trim()
        LabelWords(text, invalidScore.containsMatchIn(text)).also { if (labelWords.size < 1_000) labelWords[label] = it }
    }

    private fun matchOrder(
        sport: Sport,
        source: MatchIncidentSource,
        clock: String,
        period: Int?,
        periodLabel: String?,
        clockValue: Double?,
    ): Long? {
        // A new half can start on the same displayed minute as the preceding half's stoppage time.
        if (sport.homeFirst || source == MatchIncidentSource.THE_SPORTS_DB) {
            matchMinute.matchEntire(clock)?.let { m ->
                val minute = m.groupValues[1].toLong()
                val stoppage = m.groupValues[2].toLongOrNull() ?: 0L
                val startsNewPeriod = sport == Sport.FOOTBALL && minute == when (period) {
                    2 -> 45L
                    3 -> 90L
                    4 -> 105L
                    5 -> 120L
                    else -> -1L
                }
                val secondsPart = clockValue?.takeIf { it.isFinite() && it >= 0 }?.toLong()?.rem(60) ?: 0L
                return minute * 6_000 + if (startsNewPeriod) 5_999 else stoppage * 60 + secondsPart
            }
        }
        if (sport == Sport.BASEBALL) {
            val inning = inningClock.matchEntire(clock) ?: periodLabel?.let(inningClock::matchEntire)
            val number = inning?.groupValues?.get(2)?.toIntOrNull() ?: period ?: return null
            return number * 2L + if (inning?.groupValues?.get(1)?.startsWith("bot", true) == true) 1L else 0L
        }
        val seconds = timeClock.matchEntire(clock)?.let { m -> m.groupValues[1].toInt() * 60 + m.groupValues[2].toDouble() }
            ?: clockValue?.takeIf { it.isFinite() && it >= 0 }
            ?: clock.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
        if (seconds == null && period == null) return null
        if (sport.homeFirst && seconds != null) return seconds.toLong() / 60 * 6_000 + seconds.toLong() % 60
        // ESPN and HockeyTech hockey summaries use time elapsed; football and basketball count down.
        val elapsed = seconds?.let { if (sport == Sport.HOCKEY) it else -it }
        return (period ?: 0) * 100_000_000L + (elapsed?.times(1_000)?.toLong() ?: 50_000_000L)
    }

    private fun unique(candidates: List<Candidate>): List<Candidate> {
        val result = mutableListOf<Candidate>()
        val ids = mutableMapOf<String, Int>()
        val descriptions = mutableMapOf<List<Any?>, Int>()
        for (candidate in candidates) {
            val row = candidate.incident
            val id = candidate.providerId
            val key = listOf(row.kind, row.teamAbbr ?: row.teamId, row.clock, candidate.descriptionKey)
            val index = id?.let(ids::get) ?: descriptions[key]?.takeIf { index ->
                result[index].path != candidate.path && row.clock.isNotEmpty()
            }
            if (index == null) {
                val next = result.size
                if (id != null) ids[id] = next
                descriptions.putIfAbsent(key, next)
                result.add(candidate)
            } else {
                if (id != null) ids[id] = index
                val previous = result[index]
                result[index] = previous.copy(
                    incident = previous.incident.copy(
                        kind = row.kind.takeIf { previous.incident.kind == MatchIncidentKind.CARD } ?: previous.incident.kind,
                        clock = previous.incident.clock.ifEmpty { row.clock },
                        teamId = previous.incident.teamId ?: row.teamId,
                        teamAbbr = previous.incident.teamAbbr ?: row.teamAbbr,
                        awayScore = previous.incident.awayScore ?: row.awayScore,
                        homeScore = previous.incident.homeScore ?: row.homeScore,
                    ),
                    order = previous.order ?: candidate.order,
                    sequence = previous.sequence ?: candidate.sequence,
                )
            }
        }
        return result
    }

    /** A period ordinal in the language on screen (ICU knows "1er", "1.", "第1"…); English when no format is passed. */
    private fun ordinal(number: Int, format: MessageFormat?): String =
        format?.format(arrayOf(number)) ?: when (number) {
            1 -> "1st"
            2 -> "2nd"
            3 -> "3rd"
            else -> "${number}th"
        }

    private fun JSONObject.field(key: String): String? = when (val value = opt(key)) {
        is String -> value.trim().takeIf { it.isNotEmpty() && it != "null" }
        is Number -> value.toString()
        else -> null
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList()
        else (0 until length()).mapNotNull(::optJSONObject)
}
