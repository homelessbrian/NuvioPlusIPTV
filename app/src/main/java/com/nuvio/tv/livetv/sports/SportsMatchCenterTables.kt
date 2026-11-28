package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class MatchCenterStandings(val table: Standings, val projected: Boolean)

/** Match Center tables are fetched only while the viewer has the Table tab open. */
internal class SportsMatchCenterTables(private val feeds: SportsFeeds) {
    private data class Official(
        val checkedAt: Long,
        val snapshots: List<Standings>
    )

    private data class MonthResults(val checkedAt: Long, val games: List<SportsEvent>?)

    private val official = object : LinkedHashMap<String, Official>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Official>?) = size > 6
    }
    private val results = object : LinkedHashMap<Pair<String, YearMonth>, MonthResults>(24, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, YearMonth>, MonthResults>?) = size > 24
    }

    suspend fun load(
        league: League,
        event: SportsEvent,
        savedTable: Standings?,
        delayMs: Long,
        displayedGames: () -> List<SportsEvent>
    ): MatchCenterStandings? = withContext(BackgroundWork.quiet) {
        val snapshots = officialTables(league)
        val now = System.currentTimeMillis()
        // A fresh official table may already include a final that Score Delay is still holding back.
        val table = (snapshots + listOfNotNull(savedTable)).filter { it.fetchedAt <= now - delayMs }
            .maxByOrNull { it.fetchedAt } ?: return@withContext null
        val canProject = SportsLiveStandings.supports(league.id) && displayedGames().any {
            it.leagueId == league.id && it.state == GameState.LIVE && it.hasScore
        }
        val history = if (canProject) pastResults(league, table, event, now, delayMs) else null
        val projected = history?.let { (seasonStart, past) ->
            val visible = displayedGames().filter { it.leagueId == league.id && monthAt(it.startMs) >= seasonStart }
            // Older results build the baseline. Recent results and live scores come only from the
            // same delayed stream used by the scoreboard, even if the history request knows more.
            SportsLiveStandings.project(table, (visible + past).distinctBy { game -> game.espnId ?: game.id })
        }
        MatchCenterStandings(projected ?: table, projected != null)
    }

    private fun officialTables(league: League): List<Standings> {
        val old = synchronized(official) { official[league.id] }
        if (old != null && System.currentTimeMillis() - old.checkedAt < REFRESH_MS) return old.snapshots
        val table = runCatching {
            if (league.id.startsWith("tsdb/")) {
                val raw = feeds.footballLeagueRaw(league.id.removePrefix("tsdb/"))
                Standings.parseTsdb(league, raw)
            } else {
                val url = Standings.espnUrl(league) ?: return emptyList()
                val raw = feeds.standingsRaw(url)
                Standings.parseEspn(league, raw)
            }
        }.getOrNull()?.takeIf { it.groups.any { group -> group.rows.isNotEmpty() } }
        val snapshots = (old?.snapshots.orEmpty() + listOfNotNull(table)).takeLast(8)
        synchronized(official) { official[league.id] = Official(System.currentTimeMillis(), snapshots) }
        return snapshots
    }

    private suspend fun pastResults(
        league: League,
        table: Standings,
        event: SportsEvent,
        now: Long,
        delayMs: Long
    ): Pair<YearMonth, List<SportsEvent>>? {
        val year = table.season?.take(4)?.toIntOrNull() ?: return null
        val first = YearMonth.of(year, 7)
        val current = monthAt(now)
        if (current !in first..first.plusMonths(11) || monthAt(event.startMs) !in first..current) return null
        val safeBefore = now - maxOf(delayMs, DAY_MS)
        val last = monthAt(safeBefore)
        return first to buildList {
            var month = first
            while (month <= last) {
                currentCoroutineContext().ensureActive()
                val games = monthResults(league, month, year, current, now) ?: return null
                addAll(games.filter { it.startMs < safeBefore })
                month = month.plusMonths(1)
            }
        }
    }

    private fun monthResults(league: League, month: YearMonth, seasonYear: Int, current: YearMonth, now: Long): List<SportsEvent>? {
        val key = league.id to month
        val old = synchronized(results) { results[key] }
        val maxAge = when {
            old?.games == null -> REFRESH_MS
            month >= current.minusMonths(1) -> 5 * REFRESH_MS
            else -> DAY_MS
        }
        if (old != null && now - old.checkedAt < maxAge) return old.games
        val games = runCatching {
            SportsFeeds.parseScoreboard(league, feeds.scoreboardDayRaw(league, month.format(MONTH_FORMAT)), regularSeasonYear = seasonYear)
                .filter { it.state == GameState.POST && it.hasScore && monthAt(it.startMs) == month }
        }.getOrNull() ?: old?.games
        synchronized(results) { results[key] = MonthResults(System.currentTimeMillis(), games) }
        return games
    }

    private companion object {
        const val REFRESH_MS = 120_000L
        const val DAY_MS = 86_400_000L
        val ESPN_ZONE = ZoneId.of("America/New_York")
        val MONTH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMM", Locale.US)
        fun monthAt(ms: Long): YearMonth = YearMonth.from(Instant.ofEpochMilli(ms).atZone(ESPN_ZONE))
    }
}
