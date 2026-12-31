package com.nuvio.tv.livetv.sports

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import java.util.concurrent.atomic.AtomicBoolean

/** Events come from SportsRepository.events, including its existing score delay. */
internal data class SportsWatchGame(val event: SportsEvent, val channels: List<ChannelMatch>)

/** The Sports page's row/section order, with only games that can be watched now or shortly. */
internal data class SportsWatchRow(val key: String, val title: String, val games: List<SportsWatchGame>)

/** A filter chip over Multiview's Sports list: My Sports, All Events, Live Now, or one sport. */
internal data class SportsWatchFilter(val key: String, val icon: String, val label: String)

internal data class SportsWatchRules(
    val user: LiveUserState,
    val live: LiveTvSettings,
    val sports: SportsSettings,
    val enabledAddonPrefixes: Set<String>,
    val unlockedGroups: Set<String>,
) {
    private val explicitChannels = SportsPickedChannels.keys(sports)
    // The same picks by playlist + tvg-id, for channels the provider renamed since.
    private val explicitStable = explicitChannels.mapNotNullTo(HashSet()) { SportsPickedChannels.stableId(it) }

    private fun picked(channel: LiveChannel): Boolean =
        channel.key in explicitChannels ||
            (explicitStable.isNotEmpty() && SportsPickedChannels.stableId(channel.key)?.let { it in explicitStable } == true)

    fun permits(channel: LiveChannel): Boolean {
        if (!sports.showInSidebar) return false
        if (user.hidesPlaylistOf(channel)) return false
        if (!picked(channel) &&
            (channel.key in user.hiddenChannels ||
                (channel.groupId in user.hiddenGroups && !sports.includeHiddenGroups))) return false
        if (ParentalControls.enabled(live)) {
            // The same group rule as Live TV, which also knows a renamed group by its playlist's name.
            if (channel.groupId !in unlockedGroups &&
                ParentalControls.needsPin(channel.groupId, channel.group, live, user.lockedGroups)) return false
            // Match Sports' existing adult-channel rule, including manually chosen channels.
            if (live.lockAdultContent && ParentalControls.isAdult(channel.name)) return false
        }
        return true
    }

    fun permitsAddon(channel: LiveChannel): Boolean =
        channel.sourceId == SportsAddonSource.SOURCE_ID &&
            enabledAddonPrefixes.any { channel.key.startsWith(it) } && permits(channel)
}

/** Uses already matched Sports sources; it never searches the guide or opens a player. */
internal object SportsWatchPolicy {
    private const val MINUTE = 60_000L
    internal const val STARTING_SOON_MS = 30 * MINUTE
    internal const val STARTED_GRACE_MS = 15 * MINUTE

    fun liveEvent(event: SportsEvent, now: Long): Boolean = when (event.state) {
        GameState.LIVE -> true
        GameState.PRE -> event.hasTime && event.startMs >= now - STARTED_GRACE_MS &&
            event.startMs <= now + STARTING_SOON_MS
        GameState.POST, GameState.OFF -> false
    }

    fun needsEndedChannelPicker(event: SportsEvent, match: ChannelMatch?) =
        event.state == GameState.POST && match?.catchup != true

    /** Ask live add-on catalogs only near this game's scheduled broadcast. */
    fun lookupOvertimeAddons(event: SportsEvent, now: Long): Boolean {
        if (event.state != GameState.POST || !event.hasTime || event.startMs > now) return false
        return now - event.startMs <= 8 * 60 * MINUTE || now - endEstimate(event) <= 2 * 60 * MINUTE
    }

    /** Search the allowed playlists. Blank searches suggest this game's current broadcasts in match order. */
    data class EndedChannels(val searchable: List<LiveChannel>, val suggested: List<LiveChannel>)
    fun endedChannels(
        allowed: List<LiveChannel>, matches: List<ChannelMatch>, freshAddons: List<LiveChannel>,
    ): EndedChannels {
        val playlists = allowed.filter { it.sourceId != SportsAddonSource.SOURCE_ID }
        val byKey = playlists.associateBy { it.key }
        val addons = freshAddons.distinctBy { it.key }
        val suggested = matches.mapNotNull { byKey[it.channel.key] } + addons
        return EndedChannels(playlists + addons, suggested.distinctBy { it.key })
    }

    fun sameProfile(opening: Int, current: Int): Boolean = opening == current

    fun pageQuery(selection: SportsWatchPageSelection?, profile: Int, follows: SportsFollows): SportsPageQuery =
        selection?.takeIf { it.profileId == profile }?.query
            ?: SportsPageQuery(0, if (follows.isEmpty) CHIP_ALL else CHIP_MINE, null, null)

    const val FILTER_MINE = "mine"
    const val FILTER_ALL = "all"
    const val FILTER_LIVE = "live"
    private const val FILTER_SPORT = "sport:"

    /** My Sports (when something is followed), All Events, Live Now, then each sport with a game on now or soon. */
    fun filters(games: List<SportsWatchGame>, follows: SportsFollows, settings: SportsSettings, context: Context? = null): List<SportsWatchFilter> {
        val order = SportsCatalog.sportsOrder(settings)
        val sports = games.mapNotNull { SportsCatalog.league(it.event.leagueId)?.sport }.distinct()
            .sortedBy { order.indexOf(it).let { i -> if (i < 0) 99 else i } }
        return buildList {
            if (!follows.isEmpty) add(SportsWatchFilter(FILTER_MINE, "★", context?.getString(R.string.iptv_sports_my_sports) ?: "My Sports"))
            add(SportsWatchFilter(FILTER_ALL, "▦", context?.getString(R.string.iptv_sports_all_events) ?: "All Events"))
            add(SportsWatchFilter(FILTER_LIVE, "●", context?.getString(R.string.iptv_sports_row_live_now) ?: "Live Now"))
            sports.forEach { add(SportsWatchFilter(FILTER_SPORT + it.name, it.icon, context?.getString(it.labelRes) ?: it.name)) }
        }
    }

    /** Which chip the current page selection is (null: one the chips don't offer, like a league). */
    fun filterKey(query: SportsPageQuery): String? = when {
        query.chip == CHIP_MINE && query.rowsSport == null -> FILTER_MINE
        query.chip == CHIP_LIVE -> FILTER_LIVE
        query.chip == CHIP_ALL -> query.allSportPick?.let { FILTER_SPORT + it } ?: FILTER_ALL
        else -> null
    }

    /** The page selection a chip stands for (today, so the list is what's on now). */
    fun filterQuery(key: String): SportsPageQuery = when {
        key == FILTER_MINE -> SportsPageQuery(0, CHIP_MINE, null, null)
        key == FILTER_LIVE -> SportsPageQuery(0, CHIP_LIVE, null, null)
        key.startsWith(FILTER_SPORT) -> SportsPageQuery(0, CHIP_ALL, key.removePrefix(FILTER_SPORT), null)
        else -> SportsPageQuery(0, CHIP_ALL, null, null)
    }

    fun allowedChannels(
        playlistChannels: List<LiveChannel>,
        matches: Map<String, List<ChannelMatch>>,
        rules: SportsWatchRules,
    ): Map<String, LiveChannel> = LinkedHashMap<String, LiveChannel>().apply {
        // The current source record wins over an older match with the same stable key.
        playlistChannels.forEach { if (rules.permits(it)) put(it.key, it) }
        matches.values.forEach { list ->
            list.forEach { match ->
                val channel = match.channel
                if (rules.permitsAddon(channel)) putIfAbsent(channel.key, channel)
            }
        }
    }

    fun games(
        events: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        allowed: Map<String, LiveChannel>,
        settings: SportsSettings,
        now: Long,
    ): List<SportsWatchGame> {
        if (!settings.showInSidebar) return emptyList()
        return events.asSequence()
            .filter { liveEvent(it, now) && !SportsCatalog.takenOff(it.leagueId, settings) }
            .distinctBy { it.id }
            .sortedWith(compareBy<SportsEvent> { if (it.state == GameState.LIVE) 0 else 1 }
                .thenBy { it.startMs }.thenBy { it.id })
            .map { event ->
                SportsWatchGame(event, currentMatches(matches[event.id].orEmpty(), allowed))
            }.toList()
    }

    fun currentMatches(matches: List<ChannelMatch>, allowed: Map<String, LiveChannel>): List<ChannelMatch> =
        matches.mapNotNull { match ->
            val channel = allowed[match.channel.key] ?: return@mapNotNull null
            if (channel === match.channel) match else match.copy(channel = channel)
        }.distinctBy { it.channel.key }

    /** Reuse page preparation rather than sorting every league together by its feed start time. */
    fun rows(
        page: SportsPageData,
        events: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        allowed: Map<String, LiveChannel>,
        settings: SportsSettings,
        now: Long,
        context: Context? = null,
    ): List<SportsWatchRow> {
        // My Sports includes schedule/history records in known. Display the current public event
        // object instead, preserving score delay and the same identity accepted by resolve().
        val current = games(events, matches, allowed, settings, now).associateBy { it.event.id }
        fun row(key: String, title: String, ordered: List<SportsEvent>): SportsWatchRow? {
            val games = ordered.mapNotNull { current[it.id] }.distinctBy { it.event.id }
            return games.takeIf { it.isNotEmpty() }?.let { SportsWatchRow(key, title, it) }
        }
        page.rows?.let { my ->
            return my.rows.mapNotNull { row(it.key, it.title, it.events) }
        }
        // This is the All Events page's visible section order. Untimed tournaments belong after
        // Live Now and Coming Up; sorting their week-start date ahead of today's games is wrong.
        return listOfNotNull(
            row("live", context?.getString(R.string.iptv_sports_row_live_now) ?: "Live Now", page.sections.live),
            row("upcoming", if (page.query.day > 0) context?.getString(R.string.iptv_sports_row_schedule) ?: "Schedule" else context?.getString(R.string.iptv_sports_row_coming_up) ?: "Coming Up", page.sections.upcoming),
            row("week", context?.getString(R.string.iptv_sports_row_this_week) ?: "This Week", page.sections.weekLong),
        )
    }

    /**
     * An explicit broadcast is a choice, not a preference: losing it must never tune a different
     * source. Without a key, retain Sports' existing best-allowed order. Resolve source records
     * only after checking this event's current membership, preserving fresh URLs/headers/DRM.
     */
    fun resolveMatch(
        matches: List<ChannelMatch>,
        channelKey: String? = null,
        freshSource: (LiveChannel) -> LiveChannel?,
    ): ChannelMatch? {
        for (match in matches) {
            if (channelKey != null && match.channel.key != channelKey) continue
            val current = freshSource(match.channel) ?: continue
            if (current.key != match.channel.key) continue
            return if (current === match.channel) match else match.copy(channel = current)
        }
        return null
    }
}

/** A late/duplicate dispose cannot withdraw a different screen's viewing registration. */
internal class SportsViewingLease(enter: () -> Unit, private val leave: () -> Unit) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    init { enter() }
    override fun close() { if (closed.compareAndSet(false, true)) leave() }
}
