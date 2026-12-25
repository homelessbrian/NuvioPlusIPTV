package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

internal class SportsUpdates {
    val events = HashMap<String, SportsEvent>()
    val known = HashMap<String, SportsEvent>()
}

/** All page variants in one generation share the same immutable event and match inputs. */
internal class SportsPageInputs(
    val query: SportsPageQuery,
    val events: List<SportsEvent>,
    val known: List<SportsEvent>,
    val matches: Map<String, List<ChannelMatch>>,
    val follows: SportsFollows,
    val settings: SportsSettings,
    val hasChannels: Boolean,
    val profile: Int,
    val now: Long
) {
    val clockStamp: Long by lazy { SportsClock.pageStamp(events, known, matches, now) }

    /** Nothing that goes into the page's lists differs from [other]. */
    fun sameLists(other: SportsPageInputs): Boolean =
        query == other.query && events === other.events && known === other.known && matches === other.matches &&
            follows == other.follows && settings == other.settings && hasChannels == other.hasChannels &&
            profile == other.profile && clockStamp == other.clockStamp

    fun prediction(): SportsPageQuery? = when {
        events.isEmpty() -> null
        query.rowsPage -> SportsPageQuery(query.day, CHIP_ALL, query.allSportPick, null, query.leaguePick)
        query.chip != CHIP_ALL -> null
        query.day == 0 && query.allSportPick == null && !follows.isEmpty -> query.copy(chip = CHIP_MINE)
        query.day < SportsRepository.DAYS_AHEAD -> query.copy(day = query.day + 1)
        else -> null
    }

    // Scores can arrive separately in the day and season feeds. Preserve each feed's own
    // event objects, including cases where the same ID has two different presentations.
    fun replacements(previous: SportsPageInputs): SportsUpdates? {
        if (profile != previous.profile || settings != previous.settings || follows != previous.follows ||
            hasChannels != previous.hasChannels || matches !== previous.matches ||
            clockStamp != previous.clockStamp) return null
        val changes = SportsUpdates()
        fun compare(before: List<SportsEvent>, after: List<SportsEvent>, updates: MutableMap<String, SportsEvent>): Boolean {
            if (before === after) return true
            if (before.size != after.size) return false
            for (i in before.indices) {
                val old = before[i]
                val new = after[i]
                if (old === new) continue
                if (old.id != new.id || old.leagueId != new.leagueId || old.startMs != new.startMs ||
                    old.endMs != new.endMs || old.state != new.state || old.hasTime != new.hasTime ||
                    old.source != new.source || old.word != new.word ||
                    old.away?.team?.id != new.away?.team?.id || old.home?.team?.id != new.home?.team?.id) return false
                if (old != new) updates[old.id] = new
            }
            return true
        }
        if (!compare(previous.events, events, changes.events) || !compare(previous.known, known, changes.known)) return null
        if (changes.known.isNotEmpty() && follows.listingSources.isNotEmpty()) return null
        return changes
    }
}

/** Copy only containers that contain a changed card. No sorting or channel matching here. */
internal fun SportsPageData.refresh(changes: SportsUpdates): SportsPageData {
    if (changes.events.isEmpty() && changes.known.isEmpty()) return this
    fun List<SportsEvent>.updated(updates: Map<String, SportsEvent> = changes.events): List<SportsEvent> {
        if (updates.isEmpty() || none { it.id in updates }) return this
        return map { updates[it.id] ?: it }
    }
    val day = dayEvents.updated()
    val week = sections.weekLong.updated()
    val live = sections.live.updated()
    val upcoming = sections.upcoming.updated()
    val finished = sections.finished.updated()
    val updatedSections = if (week === sections.weekLong && live === sections.live &&
        upcoming === sections.upcoming && finished === sections.finished) sections
        else DaySections(week, live, upcoming, finished, sections.liveCount)
    val updatedRows = rows?.let { page ->
        val heroes = page.heroes.updated(changes.known)
        var changed = heroes !== page.heroes
        val result = page.rows.map { row ->
            val events = row.events.updated(changes.known)
            if (events === row.events) row else {
                changed = true
                SportsRow(row.key, row.title, row.kind, row.team, row.league, events, row.startIndex)
            }
        }
        if (changed) MyTeamsPage(heroes, result) else page
    }
    if (day === dayEvents && updatedSections === sections && updatedRows === rows) return this
    return SportsPageData(query, day, allSports, allSport, updatedSections, updatedRows, sportLeagues, league, nextDay)
}

internal class SportsPageSet(val profile: Int, val current: SportsPageData, val pages: Map<SportsPageQuery, SportsPageData>)

/** Per-collector cache. Cancellation on selection or profile changes stops speculative work. */
internal fun Flow<SportsPageInputs>.prepareHubPages(
    snapshot: SportsRowSnapshot?,
    build: (SportsPageInputs, SportsPageQuery, MyTeamsPage?) -> SportsPageData
): Flow<SportsPageSet> = channelFlow {
    val pages = LinkedHashMap<SportsPageQuery, SportsPageData>(4, 0.75f, true)
    var previous: SportsPageInputs? = null
    var restoredProfile: Int? = null
    this@prepareHubPages.collectLatest { input ->
        val changes = previous?.let { input.replacements(it) }
        if (changes == null) pages.clear()
        else pages.entries.forEach { it.setValue(it.value.refresh(changes)) }
        previous = input
        val query = input.query
        val restore = snapshot != null && query.chip == CHIP_MINE && input.known.isNotEmpty() &&
            restoredProfile != input.profile && !pages.containsKey(query)
        val saved = if (restore) {
            val rows = withContext(Dispatchers.IO) { snapshot?.read(input) }
            restoredProfile = input.profile
            rows
        } else null
        fun prepare(q: SportsPageQuery, rows: MyTeamsPage? = null): SportsPageData {
            val result = pages.getOrPut(q) { build(input, q, rows) }
            if (pages.size > 3) pages.remove(pages.keys.first())
            return result
        }
        val current = prepare(query, saved)
        currentCoroutineContext().ensureActive()
        send(SportsPageSet(input.profile, current, pages.toMap()))
        // Let the selected page render before doing any optional work.
        delay(250)
        val next = input.prediction()
        if (next != null && !pages.containsKey(next)) {
            prepare(next)
            currentCoroutineContext().ensureActive()
            send(SportsPageSet(input.profile, current, pages.toMap()))
        }
        if (snapshot != null && current.rows != null && query.chip == CHIP_MINE && saved == null) {
            withContext(Dispatchers.IO) { snapshot.write(input, current.rows) }
        }
    }
}.flowOn(Dispatchers.Default)
