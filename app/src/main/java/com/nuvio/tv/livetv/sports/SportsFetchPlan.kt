package com.nuvio.tv.livetv.sports

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * ESPN takes one day per request, so a league's yesterday-today-tomorrow costs three requests
 * every time. Yesterday and tomorrow hardly change while a game is on, so a league that is being
 * asked directly and already has all three days asks for today alone, and all three again only
 * now and then. These helpers hold that decision and the merge, apart from the network code.
 */
internal object SportsFetchPlan {
    /** A league asked for today alone still gets all its days again this often. */
    const val FULL_EVERY_MS = 20 * 60_000L

    /**
     * The days to ask for. [all] is yesterday, today, tomorrow (in that order). Today alone when
     * the league's own games show it is busy, it has data already, and the last full read was
     * recent; otherwise everything. [busyDays] are the ESPN days of the games that make it busy:
     * a game still on after midnight US Eastern is filed under yesterday, so that day is asked too.
     */
    fun daysToFetch(
        all: List<String>,
        busy: Boolean,
        haveData: Boolean,
        lastFullAt: Long,
        now: Long,
        busyDays: Collection<String> = emptyList()
    ): List<String> =
        if (all.size == 3 && busy && haveData && now - lastFullAt < FULL_EVERY_MS) all.filter { it == all[1] || it in busyDays } else all

    /**
     * [fresh] games read for [fetchedDays] replace what [old] had for those days; [old] games of
     * the days that weren't asked for are kept. [dayOf] gives a game's ESPN day ("yyyyMMdd").
     */
    fun merge(old: List<SportsEvent>?, fresh: List<SportsEvent>, fetchedDays: Collection<String>, dayOf: (Long) -> String): List<SportsEvent> {
        if (old.isNullOrEmpty()) return fresh
        val days = fetchedDays.toHashSet()
        val seen = HashSet<String>(fresh.size * 2)
        fresh.forEach { seen += it.id }
        val kept = old.filter { it.id !in seen && dayOf(it.startMs) !in days }
        return if (kept.isEmpty()) fresh else fresh + kept
    }

    /**
     * [merge] when some requests may have failed: of the [asked] days, only those [answered] are
     * replaced by [fresh], and the rest keep their [old] games. After a failure on a request for
     * the whole [window], [old] games of days outside it are dropped, as a full read would.
     * Months work the same way, with [dayOf] giving a month.
     */
    fun mergeAnswered(
        old: List<SportsEvent>?,
        fresh: List<SportsEvent>,
        window: List<String>,
        asked: List<String>,
        answered: Set<String>,
        dayOf: (Long) -> String
    ): List<SportsEvent> {
        val partOnly = asked.size < window.size
        if (answered.containsAll(asked)) return if (partOnly) merge(old, fresh, asked, dayOf) else fresh
        val keepable = if (partOnly) old else old?.filter { dayOf(it.startMs) in window }
        return merge(keepable, fresh, answered, dayOf)
    }

    /**
     * A team's schedule when some of its requests failed: the [old] games still to come are kept
     * if a fixtures request failed, and the played ones if a results request failed.
     */
    fun keepSchedule(
        old: List<SportsEvent>?,
        fresh: List<SportsEvent>,
        lostResults: Boolean,
        lostFixtures: Boolean,
        now: Long
    ): List<SportsEvent> {
        if (old.isNullOrEmpty() || (!lostResults && !lostFixtures)) return fresh
        val seen = fresh.mapTo(HashSet()) { it.espnId ?: it.id }
        val kept = old.filter {
            (it.espnId ?: it.id) !in seen && !SportsStale.isStale(it, now) && when (it.state) {
                GameState.PRE -> lostFixtures
                GameState.POST -> lostResults
                else -> lostFixtures || lostResults
            }
        }
        return if (kept.isEmpty()) fresh else (fresh + kept).sortedBy { it.startMs }
    }

    /** ESPN's day (US Eastern) of a time. */
    fun espnDay(ms: Long): String =
        SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("America/New_York") }.format(java.util.Date(ms))
}
