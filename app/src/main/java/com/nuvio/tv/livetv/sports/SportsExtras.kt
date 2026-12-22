package com.nuvio.tv.livetv.sports

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/*
 * More about a game, for the bottom of its page: the same ESPN summary the latest scoring comes
 * from (one request for both). Every part is optional: ESPN gives different things for different
 * sports and at different times, and a part it doesn't give simply isn't shown.
 */

/** One team stat, side by side ("TOTAL YARDS 214 · 331"). Values for the bars when they're numbers. */
data class StatLine(val label: String, val away: String, val home: String, val awayValue: Double?, val homeValue: Double?)

/**
 * A game's leader: "PASSING · Patrick Mahomes · 22/31, 236 YDS, 1 TD". [teamId]: whose (for the colour).
 * [value]: the number to compare the two teams' leaders by; [photo] the player's headshot when ESPN has one.
 */
data class Performer(
    val category: String,
    val name: String,
    val line: String,
    val teamId: String?,
    val athleteId: String? = null,
    val photo: String? = null,
    val jersey: String? = null,
    val position: String? = null,
    val value: Double? = null
)

/** A player who did well beyond the leaders (from the box score): "24 PTS · 6 REB · 3 AST". */
data class Standout(val name: String, val line: String, val teamId: String?, val athleteId: String?, val photo: String?, val jersey: String?, val position: String?)

/** A team's last results, newest last ("W", "L", "D"). */
data class FormRow(val teamId: String?, val team: String, val results: List<String>)

/** One earlier meeting: when, and how it went ("Everton 0–2 Arsenal"). */
data class Meeting(val dateMs: Long?, val text: String)

/** A line of the league table. [mine]: one of this game's teams. */
data class TableRow(
    val pos: String, val team: String, val a: String, val b: String, val c: String, val mine: Boolean,
    /** Set on the first row of a second group (the other team's division): its name, shown above it. */
    val group: String? = null
)

/** A team's starting line-up (football). */
data class Lineup(val team: String, val teamId: String?, val formation: String?, val players: List<String>)

/** What happened in a game, for its Events list: goals, cards, substitutions and the breaks. */
enum class MomentKind { GOAL, YELLOW, RED, SUB, BREAK, INJURY, TACTIC }

/**
 * One moment of a game ("67' · GOAL · Erling Haaland · Assist: Phil Foden"). [home]: which side it
 * was (null for the breaks: half time, full time). [title]: who; [detail]: the rest ("Penalty",
 * when there's any — never the own-goal, assist or off-player parts, which are carried separately
 * so they can be shown in the language on screen). [breakCode]: "halftime" | "second_half" |
 * "extra_time" | "penalties" | "full_time". [titleCode]: "goal" | "substitution", when [title] is
 * the English fallback word rather than a name.
 */
data class GameMoment(
    val clock: String, val kind: MomentKind, val home: Boolean?, val title: String, val detail: String? = null,
    val breakCode: String? = null, val titleCode: String? = null, val ownGoal: Boolean = false,
    val assist: String? = null, val offPlayer: String? = null
)

data class GameExtras(
    val stats: List<StatLine> = emptyList(),
    val performers: List<Performer> = emptyList(),
    val standouts: List<Standout> = emptyList(),
    val form: List<FormRow> = emptyList(),
    val meetings: List<Meeting> = emptyList(),
    val tableTitle: String? = null,
    val tableHead: List<String> = emptyList(),
    /** What [tableHead] means ("soccer" | "us"), so the heads can be shown in the language on screen. Null: show [tableHead] as stored. */
    val tableHeadCode: String? = null,
    val table: List<TableRow> = emptyList(),
    val venue: String? = null,
    val city: String? = null,
    val tempF: Int? = null,
    val conditions: String? = null,
    val referee: String? = null,
    val attendance: Int? = null,
    /** Chances before (or during) the game, in percent: home, away, draw. */
    val homeWin: Double? = null,
    val awayWin: Double? = null,
    val draw: Double? = null,
    /** The home team's chance through the game (0–1), oldest first. */
    val winHistory: List<Float> = emptyList(),
    val lineups: List<Lineup> = emptyList(),
    /** Goals, cards, substitutions and breaks, in game order (football and rugby; see [GameMoment]). */
    val moments: List<GameMoment> = emptyList(),
    /** Every sport's reported events (scores, cards, subs, injuries, tactical changes), oldest first. */
    val incidents: List<MatchIncident> = emptyList()
) {
    val hasMatchInfo: Boolean get() = venue != null || tempF != null || referee != null || attendance != null
    val hasOdds: Boolean get() = homeWin != null && awayWin != null
}

internal object SportsExtras {

    private fun JSONObject.s(name: String): String? = optString(name, "").takeIf { it.isNotBlank() && it != "null" }
    private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    /** "54.2%", "24:12", "4-11", "331" -> a number for the bars (the first one in "4-11"). */
    private fun num(v: String?): Double? {
        val t = v?.trim()?.removeSuffix("%") ?: return null
        MINUTES.find(t)?.let { m -> return m.groupValues[1].toDouble() * 60 + m.groupValues[2].toDouble() }
        return LEADING_NUMBER.find(t)?.value?.toDoubleOrNull()
    }
    private val MINUTES = Regex("""^(\d+):(\d{2})$""")
    private val LEADING_NUMBER = Regex("""^-?\d+(?:\.\d+)?""")

    /** The stats worth a line, per sport, in order (ESPN's own names). Others fill in up to six. */
    private fun preferred(sport: Sport): List<String> = when (sport) {
        Sport.AMERICAN_FOOTBALL -> listOf("totalYards", "netPassingYards", "rushingYards", "turnovers", "possessionTime", "thirdDownEff")
        Sport.FOOTBALL -> listOf("possessionPct", "totalShots", "shotsOnTarget", "wonCorners", "foulsCommitted", "saves")
        Sport.BASKETBALL -> listOf("fieldGoalPct", "threePointFieldGoalPct", "totalRebounds", "assists", "turnovers", "steals")
        Sport.HOCKEY -> listOf("shotsTotal", "powerPlayGoals", "hits", "blockedShots", "takeaways", "faceoffPercent")
        Sport.BASEBALL -> listOf("hits", "runs", "errors", "homeRuns", "strikeouts", "walks")
        else -> emptyList()
    }

    fun parse(root: JSONObject, ev: SportsEvent, sport: Sport, context: Context? = null): GameExtras {
        val homeId = ev.home?.team?.id
        val awayId = ev.away?.team?.id
        val names = listOfNotNull(ev.home?.team, ev.away?.team).associate { it.id to it.name }
        fun nameOf(id: String?, fallback: String?) = names[id] ?: fallback ?: ""
        return GameExtras(
            stats = runCatching { stats(root, sport, homeId) }.getOrDefault(emptyList()),
            performers = runCatching { performers(root) }.getOrDefault(emptyList()),
            standouts = runCatching { standouts(root) }.getOrDefault(emptyList()),
            form = runCatching { form(root, ::nameOf) }.getOrDefault(emptyList()),
            meetings = runCatching { meetings(root, ::nameOf) }.getOrDefault(emptyList()),
            lineups = runCatching { lineups(root, ::nameOf) }.getOrDefault(emptyList()),
            moments = runCatching { moments(root, homeId) }.getOrDefault(emptyList()),
            incidents = runCatching { SportsMatchIncidents.parse(root, ev, sport, context) }.getOrDefault(emptyList())
        ).let { e -> runCatching { table(root, e, setOfNotNull(homeId, awayId), names.values.toSet()) }.getOrDefault(e) }
            .let { e -> runCatching { info(root, e) }.getOrDefault(e) }
            .let { e -> runCatching { odds(root, e) }.getOrDefault(e) }
    }

    // ---- team stats (boxscore)
    private fun stats(root: JSONObject, sport: Sport, homeId: String?): List<StatLine> {
        val teams = root.optJSONObject("boxscore")?.optJSONArray("teams").objs()
        if (teams.size != 2) return emptyList()
        fun isHome(t: JSONObject) = t.s("homeAway") == "home" || (t.optJSONObject("team")?.s("id") == homeId && homeId != null)
        val home = teams.firstOrNull(::isHome) ?: teams[1]
        val away = teams.firstOrNull { it !== home } ?: teams[0]
        // Some sports group their stats ("batting": [...]): one flat list either way.
        fun flat(t: JSONObject): Map<String, Pair<String, String>> {
            val out = LinkedHashMap<String, Pair<String, String>>()
            fun add(o: JSONObject) {
                val name = o.s("name") ?: return
                val value = o.s("displayValue") ?: return
                out.putIfAbsent(name, (o.s("label") ?: o.s("displayName") ?: name) to value)
            }
            t.optJSONArray("statistics").objs().forEach { o ->
                val inner = o.optJSONArray("stats")
                if (inner != null) inner.objs().forEach(::add) else add(o)
            }
            return out
        }
        val h = flat(home)
        val a = flat(away)
        val keys = preferred(sport).filter { it in h && it in a }.toMutableList()
        if (keys.size < 4) h.keys.filter { it in a && it !in keys }.take(6 - keys.size).forEach { keys += it }
        return keys.take(6).map { k ->
            val label = (h[k]?.first ?: k).uppercase(Locale.ROOT)
            val av = a[k]!!.second
            val hv = h[k]!!.second
            StatLine(label, av, hv, num(av), num(hv))
        }
    }

    // ---- leaders
    private fun performers(root: JSONObject): List<Performer> {
        val perTeam = root.optJSONArray("leaders").objs()
        if (perTeam.isEmpty()) return emptyList()
        // [{team, leaders: [{displayName, leaders: [{displayValue, value, athlete}]}]}], one per team.
        val byTeam = perTeam.map { t ->
            val teamId = t.optJSONObject("team")?.s("id")
            t.optJSONArray("leaders").objs().mapNotNull { cat ->
                val top = cat.optJSONArray("leaders").objs().firstOrNull() ?: return@mapNotNull null
                val athlete = top.optJSONObject("athlete")
                val name = athlete?.let { it.s("displayName") ?: it.s("shortName") } ?: return@mapNotNull null
                val shown = top.s("displayValue") ?: ""
                Performer(
                    category = (cat.s("shortDisplayName") ?: cat.s("displayName") ?: cat.s("name") ?: "").uppercase(Locale.ROOT)
                        .replace(" YARDS", "").replace("YARDS", "").trim(),
                    name = name,
                    line = shown,
                    teamId = teamId,
                    athleteId = athlete.s("id"),
                    photo = athlete.optJSONObject("headshot")?.s("href"),
                    jersey = athlete.s("jersey"),
                    position = athlete.optJSONObject("position")?.let { it.s("abbreviation") ?: it.s("displayName") },
                    value = top.optDouble("value").takeIf { !it.isNaN() } ?: num(shown)
                )
            }.distinctBy { it.category }.take(5)
        }
        // Every kind both teams have (points, rebounds, assists…), each team's leader in turn.
        val out = ArrayList<Performer>()
        for (i in 0 until 5) for (list in byTeam) list.getOrNull(i)?.let { out += it }
        return out.distinctBy { it.name + it.category }
    }

    // ---- other players who did well (box scores with points: basketball)
    private fun standouts(root: JSONObject): List<Standout> {
        data class Row(val s: Standout, val pts: Double)
        val rows = root.optJSONObject("boxscore")?.optJSONArray("players").objs().flatMap { t ->
            val teamId = t.optJSONObject("team")?.s("id")
            val group = t.optJSONArray("statistics").objs().firstOrNull() ?: return@flatMap emptyList()
            val labels = (group.optJSONArray("labels") ?: group.optJSONArray("names"))?.let { a -> (0 until a.length()).map { a.optString(it).uppercase(Locale.ROOT) } }.orEmpty()
            val iPts = labels.indexOf("PTS").takeIf { it >= 0 } ?: return@flatMap emptyList()
            val shown = listOf("PTS", "REB", "AST").map { it to labels.indexOf(it) }.filter { it.second >= 0 }
            group.optJSONArray("athletes").objs().mapNotNull { a ->
                if (a.optBoolean("didNotPlay", false)) return@mapNotNull null
                val stats = a.optJSONArray("stats") ?: return@mapNotNull null
                val ath = a.optJSONObject("athlete") ?: return@mapNotNull null
                val name = ath.s("displayName") ?: ath.s("shortName") ?: return@mapNotNull null
                val pts = num(stats.optString(iPts)) ?: return@mapNotNull null
                val line = shown.mapNotNull { (k, i) -> stats.optString(i).takeIf { it.isNotBlank() && it != "--" }?.let { "$it $k" } }.joinToString(" · ")
                Row(
                    Standout(name, line, teamId, ath.s("id"), ath.optJSONObject("headshot")?.s("href"), ath.s("jersey"),
                        ath.optJSONObject("position")?.let { it.s("abbreviation") ?: it.s("displayName") }),
                    pts
                )
            }
        }
        return rows.sortedByDescending { it.pts }.map { it.s }.take(8)
    }

    // ---- last five
    private fun form(root: JSONObject, nameOf: (String?, String?) -> String): List<FormRow> {
        val lists = root.optJSONArray("lastFiveGames").objs().ifEmpty { root.optJSONObject("boxscore")?.optJSONArray("form").objs() }
        return lists.mapNotNull { t ->
            val team = t.optJSONObject("team")
            val id = team?.s("id")
            val results = t.optJSONArray("events").objs().mapNotNull { e -> e.s("gameResult")?.uppercase(Locale.ROOT)?.take(1) }
            if (results.isEmpty()) null else FormRow(id, nameOf(id, team?.s("displayName") ?: team?.s("shortDisplayName")), results.take(5).reversed())
        }.take(2)
    }

    private val dayFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private fun dateOf(s: String?): Long? = s?.let { runCatching { synchronized(dayFormat) { dayFormat.parse(it.take(16)) }?.time }.getOrNull() }

    // ---- earlier meetings
    private fun meetings(root: JSONObject, nameOf: (String?, String?) -> String): List<Meeting> {
        val t = root.optJSONArray("headToHeadGames").objs().firstOrNull() ?: return emptyList()
        val teamId = t.optJSONObject("team")?.s("id")
        val teamName = nameOf(teamId, t.optJSONObject("team")?.s("displayName"))
        return t.optJSONArray("events").objs().mapNotNull { e ->
            val opp = e.optJSONObject("opponent")
            val oppName = nameOf(opp?.s("id"), opp?.s("displayName") ?: opp?.s("abbreviation"))
            val hs = e.s("homeTeamScore")
            val ascore = e.s("awayTeamScore")
            val homeIsTeam = e.s("homeTeamId") == teamId
            val text = if (hs != null && ascore != null) {
                if (homeIsTeam) "$teamName $hs–$ascore $oppName" else "$oppName $hs–$ascore $teamName"
            } else e.s("score")?.let { "$teamName $it $oppName" } ?: return@mapNotNull null
            Meeting(dateOf(e.s("gameDate")), text)
        }.take(3)
    }

    // ---- line-ups (football)
    private fun lineups(root: JSONObject, nameOf: (String?, String?) -> String): List<Lineup> =
        root.optJSONArray("rosters").objs().mapNotNull { r ->
            val team = r.optJSONObject("team")
            val starters = r.optJSONArray("roster").objs().filter { it.optBoolean("starter", false) }.mapNotNull { p ->
                val n = p.optJSONObject("athlete")?.let { it.s("shortName") ?: it.s("displayName") } ?: return@mapNotNull null
                listOfNotNull(p.s("jersey"), n).joinToString(" ")
            }
            if (starters.size < 5) null else Lineup(nameOf(team?.s("id"), team?.s("displayName")), team?.s("id"), r.s("formation"), starters)
        }.take(2)

    // ---- the Events list: ESPN's key events (football, rugby), or the same shape from TheSportsDB
    // (see SportsFeeds.tsdbSummary). Delays, kick-off and other bookkeeping are left out.
    private val MISSED = Regex("(?i)miss|saved|disallow|cancel")

    /** Half time, the second half, full time…: the breaks worth a line (null for anything else). */
    private fun breakName(slug: String, words: String): String? = when {
        slug == "halftime" || slug == "end-1st-half" || words.contains("half time") || words.contains("halftime") -> "Half time"
        slug.startsWith("start-2nd") -> "Second half"
        slug.startsWith("start-extra") || slug == "start-1st-extra-time" -> "Extra time"
        slug.startsWith("start-shootout") || slug.contains("shootout") && slug.startsWith("start") -> "Penalties"
        slug == "end-regular-time" || slug == "end-extra-time" || slug == "end-game" || slug == "end" ||
            words.contains("full time") || words.contains("full-time") -> "Full time"
        else -> null
    }

    internal fun moments(root: JSONObject, homeId: String?): List<GameMoment> =
        root.optJSONArray("keyEvents").objs().mapNotNull { k ->
            val type = k.optJSONObject("type")
            val slug = (type?.s("type") ?: "").lowercase(Locale.ROOT)
            val label = type?.s("text") ?: ""
            val words = "$slug $label".lowercase(Locale.ROOT)
            val breakName = breakName(slug, words)
            val kind = when {
                words.contains("delay") -> return@mapNotNull null
                breakName != null -> MomentKind.BREAK
                words.contains("substitution") -> MomentKind.SUB
                words.contains("red card") || words.contains("red-card") -> MomentKind.RED
                words.contains("yellow card") || words.contains("yellow-card") -> MomentKind.YELLOW
                (k.optBoolean("scoringPlay", false) || words.contains("goal") || words.contains("try")) && !MISSED.containsMatchIn(words) -> MomentKind.GOAL
                else -> return@mapNotNull null
            }
            val clock = k.optJSONObject("clock")?.s("displayValue") ?: ""
            val teamId = k.optJSONObject("team")?.s("id")
            val home = if (kind == MomentKind.BREAK || teamId == null) null else (k.s("homeAway")?.let { it == "home" } ?: (homeId != null && teamId == homeId))
            val people = k.optJSONArray("participants").objs().mapNotNull { it.optJSONObject("athlete")?.let { a -> a.s("displayName") ?: a.s("shortName") } }
            when (kind) {
                MomentKind.BREAK -> GameMoment(clock, kind, null, breakName ?: "",
                    breakCode = when (breakName) {
                        "Half time" -> "halftime"
                        "Second half" -> "second_half"
                        "Extra time" -> "extra_time"
                        "Penalties" -> "penalties"
                        "Full time" -> "full_time"
                        else -> null
                    })
                MomentKind.SUB -> {
                    // "Substitution, Arsenal. Harry Maguire replaces Bryan Mbeumo." — on first, off second.
                    val on = people.getOrNull(0) ?: Regex("""\.\s*(.+?) replaces""").find(k.s("text") ?: "")?.groupValues?.get(1)
                    val off = people.getOrNull(1) ?: Regex("""replaces (.+?)\.?$""").find(k.s("text") ?: "")?.groupValues?.get(1)
                    GameMoment(clock, kind, home, on ?: "Substitution",
                        titleCode = if (on == null) "substitution" else null, offPlayer = off)
                }
                MomentKind.GOAL -> {
                    val how = label.substringAfter(" - ", "").takeIf { it.isNotBlank() && label.contains(" - ") }
                    val own = words.contains("own goal") || words.contains("own-goal")
                    val scorer = people.firstOrNull()
                    val assist = people.getOrNull(1)?.takeIf { !own }
                    GameMoment(clock, kind, home, scorer ?: label.ifBlank { "Goal" },
                        listOfNotNull(how, k.s("detail")).joinToString(" · ").ifBlank { null },
                        titleCode = if (scorer == null && label.isBlank()) "goal" else null,
                        ownGoal = own, assist = assist)
                }
                else -> GameMoment(clock, kind, home, people.firstOrNull() ?: k.s("shortText") ?: label, k.s("detail"))
            }
        }

    // ---- standings: the top three and the rows around this game's teams
    private fun table(root: JSONObject, e: GameExtras, ids: Set<String>, teamNames: Set<String>): GameExtras {
        val st = root.optJSONObject("standings") ?: return e
        val groups = st.optJSONArray("groups").objs()
        fun entries(g: JSONObject) = g.optJSONObject("standings")?.optJSONArray("entries").objs()
        fun isMine(en: JSONObject) = en.s("id") in ids || (en.s("team") ?: en.optJSONObject("team")?.s("displayName")) in teamNames
        // Each team's own group: two divisions when the teams are in different ones (an NFL game
        // between two divisions used to show only the first team's).
        val mineGroups = groups.filter { g -> entries(g).any(::isMine) }.take(2)
            .ifEmpty { listOfNotNull(groups.firstOrNull()) }
        if (mineGroups.isEmpty() || mineGroups.all { entries(it).isEmpty() }) return e
        fun stat(en: JSONObject, vararg n: String): String? {
            val stats = en.optJSONArray("stats").objs()
            for (name in n) stats.firstOrNull { it.s("name") == name || it.s("type") == name }?.let { s -> s.s("displayValue")?.let { return it } }
            return null
        }
        val sample = mineGroups.flatMap { entries(it) }
        val soccerLike = sample.any { stat(it, "points") != null && stat(it, "gamesPlayed") != null }
        val head = if (soccerLike) listOf("P", "GD", "Pts") else listOf("W", "L", "PCT")
        fun rowsOf(g: JSONObject) = entries(g).mapIndexed { i, en ->
            val name = en.s("team") ?: en.optJSONObject("team")?.s("displayName") ?: "?"
            val pos = stat(en, "rank", "position") ?: (i + 1).toString()
            if (soccerLike) TableRow(pos, name, stat(en, "gamesPlayed") ?: "", stat(en, "pointDifferential", "differential") ?: "", stat(en, "points") ?: "", isMine(en))
            else TableRow(pos, name, stat(en, "wins") ?: "", stat(en, "losses") ?: "", stat(en, "winPercent", "leagueWinPercent") ?: "", isMine(en))
        }
        // A small group (a division of four) is shown whole. A bigger one: the top three, and one
        // either side of this game's teams (in table order), within [limit] rows.
        fun cut(rows: List<TableRow>, limit: Int): List<TableRow> {
            if (rows.size <= limit) return rows
            val keep = sortedSetOf(0, 1, 2)
            rows.forEachIndexed { i, r -> if (r.mine) { keep += i - 1; keep += i; keep += i + 1 } }
            return keep.filter { it in rows.indices }.map { rows[it] }.take(limit)
        }
        val limit = if (mineGroups.size > 1) 5 else 8
        val slice = mineGroups.flatMapIndexed { gi, g ->
            val rows = cut(rowsOf(g), limit)
            if (gi == 0 || rows.isEmpty()) rows
            else listOf(rows[0].copy(group = g.s("header") ?: g.s("name") ?: "")) + rows.drop(1)
        }
        if (slice.isEmpty()) return e
        val title = mineGroups[0].s("header") ?: st.s("header")
        return e.copy(tableTitle = title, tableHead = head, tableHeadCode = if (soccerLike) "soccer" else "us", table = slice)
    }

    // ---- venue, weather, referee, attendance
    private fun info(root: JSONObject, e: GameExtras): GameExtras {
        val gi = root.optJSONObject("gameInfo") ?: return e
        val venue = gi.optJSONObject("venue")
        val addr = venue?.optJSONObject("address")
        val weather = gi.optJSONObject("weather")
        val refs = gi.optJSONArray("officials").objs()
        val ref = (refs.firstOrNull { it.optJSONObject("position")?.s("name")?.equals("Referee", true) == true } ?: refs.minByOrNull { it.optInt("order", 99) })
            ?.let { it.s("displayName") ?: it.s("fullName") }
        return e.copy(
            venue = venue?.s("fullName"),
            city = listOfNotNull(addr?.s("city"), addr?.s("state") ?: addr?.s("country")).joinToString(", ").ifBlank { null },
            tempF = weather?.let { w -> if (w.has("temperature")) w.optInt("temperature") else null },
            conditions = weather?.let { it.s("displayValue") ?: it.s("conditionId")?.takeIf { c -> c.any(Char::isLetter) } },
            referee = ref,
            attendance = gi.optInt("attendance", 0).takeIf { it > 0 }
        )
    }

    // ---- chances: ESPN's prediction before the game, its win probability during it
    private fun odds(root: JSONObject, e: GameExtras): GameExtras {
        val history = root.optJSONArray("winprobability").objs().mapNotNull { p ->
            if (p.has("homeWinPercentage")) p.optDouble("homeWinPercentage").toFloat() else null
        }
        val sampled = if (history.size <= 60) history else (0 until 60).map { history[it * (history.size - 1) / 59] }
        var home: Double? = null
        var away: Double? = null
        var draw: Double? = null
        root.optJSONObject("predictor")?.let { p ->
            home = p.optJSONObject("homeTeam")?.s("gameProjection")?.toDoubleOrNull()
            away = p.optJSONObject("awayTeam")?.s("gameProjection")?.toDoubleOrNull()
            draw = p.s("tieProjection")?.toDoubleOrNull() ?: p.optJSONObject("homeTeam")?.s("tieProjection")?.toDoubleOrNull()
        }
        // During the game: the latest probability wins over the prediction.
        root.optJSONArray("winprobability").objs().lastOrNull()?.let { last ->
            if (last.has("homeWinPercentage")) {
                val h = last.optDouble("homeWinPercentage") * 100
                val t = if (last.has("tiePercentage")) last.optDouble("tiePercentage") * 100 else 0.0
                home = h; draw = t.takeIf { it > 0.5 }; away = (100 - h - t).coerceAtLeast(0.0)
            }
        }
        if (draw == null && home != null && away != null && 100 - home!! - away!! > 1.0) draw = 100 - home!! - away!!
        return e.copy(homeWin = home, awayWin = away, draw = draw, winHistory = sampled)
    }
}
