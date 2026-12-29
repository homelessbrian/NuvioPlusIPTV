package com.nuvio.tv.livetv.sports

import android.content.Context
import com.nuvio.tv.R
import java.util.Locale

// Made once: making a pattern is slow, and these were made again on every call.
private val NOT_PLAIN_LOWER_CHAR = Regex("[^a-z0-9]")

/*
 * The live table: the league table as it would be if every game on right now ended at its
 * current score. Built from the table we already have (ESPN's, or TheSportsDB's for the leagues
 * it covers) and the live scores we already have, so it costs no extra requests.
 *
 * Only for points tables (football: 3 for a win, 1 for a draw). Games that have finished are
 * left to the table itself (counting them here as well would count them twice).
 */

/** One line of the live table. [move]: places up (+) or down (−) from the table before today's games. */
data class LiveTableRow(
    val id: String,
    val name: String,
    val abbr: String,
    val logo: String?,
    val color: Long?,
    val pos: Int,
    val move: Int,
    val played: Int,
    val goalDiff: Int,
    val points: Int,
    /** This team's game on now, from its side ("2–0"), and the clock ("67'"); null when it isn't playing. */
    val liveScore: String? = null,
    val liveClock: String? = null,
    /** One of the teams in the game being watched. */
    val mine: Boolean = false,
    val zone: StandingsZone? = null
)

data class LiveTable(
    val title: String,
    val rows: List<LiveTableRow>,
    /** How many of the league's games are on now (0: the table as it stands). */
    val liveGames: Int
)

internal object SportsLiveTable {

    /** Leagues whose tables work this way (points for a win and a draw). */
    fun supports(sport: Sport?, kind: StandingsKind?): Boolean = sport == Sport.FOOTBALL && kind == StandingsKind.TABLE

    private fun Map<String, String>.int(vararg keys: String): Int? {
        for (k in keys) this[k]?.trim()?.removePrefix("+")?.toDoubleOrNull()?.let { return it.toInt() }
        return null
    }

    private fun norm(s: String?): String = (s ?: "").lowercase(Locale.ROOT).replace(NOT_PLAIN_LOWER_CHAR, "")

    /**
     * [table]'s group with the watched game's teams in it, with every live game in [events] (same
     * league) counted in. Null when the game's teams aren't in the table.
     */
    fun build(table: Standings, events: List<SportsEvent>, watching: SportsEvent, context: Context? = null): LiveTable? {
        val sides = watching.sides
        if (sides.size != 2) return null
        fun rowFor(rows: List<StandingsRow>, team: TeamInfo): StandingsRow? =
            rows.firstOrNull { it.id == team.id } ?: rows.firstOrNull { r ->
                val n = norm(r.name)
                n.isNotEmpty() && (n == norm(team.name) || n == norm(team.fullName) || norm(r.shortName) == norm(team.name))
            }
        val group = table.groups.firstOrNull { g -> sides.all { rowFor(g.rows, it.team) != null } }
            ?: table.groups.firstOrNull { g -> sides.any { rowFor(g.rows, it.team) != null } }
            ?: return null
        val mineIds = sides.mapNotNull { rowFor(group.rows, it.team)?.id }.toSet()

        class Line(val row: StandingsRow, var p: Int, var w: Int, var gd: Int, var gf: Int?, var pts: Int, var score: String? = null, var clock: String? = null)
        val lines = group.rows.map { r ->
            val v = r.values
            Line(r, v.int("gamesPlayed") ?: 0, v.int("wins") ?: 0, v.int("pointDifferential", "differential") ?: 0,
                v.int("pointsFor", "goalsFor"), v.int("points") ?: 0)
        }
        val byId = lines.associateBy { it.row.id }

        // The watched game as it is now (it may be fresher than the league list), then the others.
        val live = (listOf(watching) + events.filter { it.leagueId == watching.leagueId && it.id != watching.id })
            .filter { it.state == GameState.LIVE && it.hasScore && it.home != null && it.away != null }
        var counted = 0
        for (ev in live) {
            val home = rowFor(group.rows, ev.home!!.team)?.let { byId[it.id] }
            val away = rowFor(group.rows, ev.away!!.team)?.let { byId[it.id] }
            if (home == null && away == null) continue
            val hs = ev.home.score?.toDoubleOrNull()?.toInt() ?: continue
            val aws = ev.away.score?.toDoubleOrNull()?.toInt() ?: continue
            counted++
            fun apply(l: Line?, us: Int, them: Int) {
                l ?: return
                l.p += 1
                l.gd += us - them
                l.gf = l.gf?.plus(us)
                when {
                    us > them -> { l.w += 1; l.pts += 3 }
                    us == them -> l.pts += 1
                }
                l.score = "$us–$them"
                // The clock as shown (a minute like "67'"; a code like "live" resolves to the word).
                l.clock = context?.let { displayStatus(it, ev) } ?: ev.status
            }
            apply(home, hs, aws)
            apply(away, aws, hs)
        }

        val sorted = lines.sortedWith(
            compareByDescending<Line> { it.pts }
                .thenByDescending { it.gd }
                .thenByDescending { it.gf ?: 0 }
                .thenByDescending { it.w }
                .thenBy { it.row.pos }
        )
        val rows = sorted.mapIndexed { i, l ->
            LiveTableRow(
                id = l.row.id,
                name = l.row.shortName.ifBlank { l.row.name },
                abbr = l.row.abbr,
                logo = l.row.logo,
                color = l.row.color,
                pos = i + 1,
                move = if (counted == 0) 0 else l.row.pos - (i + 1),
                played = l.p,
                goalDiff = l.gd,
                points = l.pts,
                liveScore = l.score,
                liveClock = l.clock,
                mine = l.row.id in mineIds,
                // Zones (Champions League, relegation…) belong to places, not teams.
                zone = group.rows.firstOrNull { it.pos == i + 1 }?.zone
            )
        }
        val title = group.name.ifBlank { SportsCatalog.league(watching.leagueId)?.name ?: context?.getString(R.string.iptv_sports_tab_table) ?: "Table" }
        return LiveTable(title, rows, counted)
    }
}
