package com.nuvio.tv.livetv.home

import androidx.compose.ui.graphics.toArgb
import com.nuvio.tv.livetv.inAppLanguage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import com.nuvio.tv.livetv.ui.LiveTvSession
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.prepareGuideLists
import com.nuvio.tv.livetv.ui.channelInGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The channels and what's on them for every Live TV row added to Home (one model for all of
 * them). The heavy part, picking each row's channels from the playlists, only runs when the
 * channels, your groups, your settings or the rows change; what's on now is filled in on top.
 */
@HiltViewModel
class HomeLiveRowsViewModel @Inject constructor(
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    private val playback: LiveTvPlaybackController,
    private val session: LiveTvSession,
    channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    private val homeRows: HomeLiveRows,
    private val sportsRepo: com.nuvio.tv.livetv.sports.SportsRepository,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver
) : ViewModel() {

    // ------------------------------------------------------------------ the hero for a highlighted card

    private var heroJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { LiveHeroArt.tidy(appContext) }
    }

    /**
     * A channel card was highlighted: Home's hero shows the channel, what's on (until when, how
     * long is left, what's next) over the show's own backdrop from your addons when there is
     * one, else the channel's logo on its colour (drawn on the device, so there's always a picture).
     */
    fun focusChannel(rowKey: String, entry: LiveTvViewModel.HomeRowEntry, showNumber: Boolean = true) {
        val ch = entry.channel
        val p = entry.now
        val cardKey = rowKey + "|" + ch.key
        LiveHomeHero.focusedCard = cardKey
        heroJob?.cancel()
        heroJob = viewModelScope.launch {
            val clock24 = use24h.value
            val now = System.currentTimeMillis()
            fun hero(backdrop: String, description: String?) =
                channelHero(appContext, rowKey, entry, clock24, now, backdrop, description, showNumber)
            // Straight away: the channel's own picture (drawn once, then kept).
            val drawn = LiveHeroArt.channel(appContext, ch.logo, ch.name, null)
            drawn?.let { LiveHomeHero.show(hero(it, null)) }
            // A game: both teams, in the design picked in Sports settings.
            if (p != null) {
                val game = kotlinx.coroutines.withContext(Dispatchers.Default) {
                    if (!sportsRepo.settings.value.showInSidebar) null
                    else com.nuvio.tv.livetv.record.RecordingGames.find(sportsRepo, ch.key, p)
                }
                if (game != null) gameArt(game)?.let { LiveHomeHero.show(hero(it, p.description)); return@launch }
            }
            // Then the show's own backdrop, when your addons know the show.
            val title = p?.title?.takeIf { it.isNotBlank() } ?: return@launch
            delay(250) // only for a card you stay on
            val hit = runCatching { posterResolver.titleFor(title) }.getOrNull() ?: return@launch
            val backdrop = hit.meta.background?.takeIf { it.isNotBlank() } ?: return@launch
            LiveHomeHero.show(hero(backdrop, p?.description ?: hit.meta.description))
        }
    }

    /**
     * A Sports card was highlighted: the hero shows the league, both teams (never the score),
     * whether it's live or when it starts, and the channels it's on, over both teams' colours
     * and logos. For events without two teams (golf, tennis draws, races, fight cards), the
     * event's name over the league's colour and the channel's logo.
     */
    internal fun focusGame(rowKey: String, game: com.nuvio.tv.livetv.sports.SportsWatchGame, hideScores: Boolean) {
        val ev = game.event
        val cardKey = rowKey + "|" + ev.id
        LiveHomeHero.focusedCard = cardKey
        heroJob?.cancel()
        heroJob = viewModelScope.launch {
            val clock24 = use24h.value
            val now = System.currentTimeMillis()
            val league = com.nuvio.tv.livetv.sports.SportsCatalog.league(ev.leagueId)
            val sport = league?.sport
            val sides = if (sport != null) ev.ordered(sport) else ev.sides
            val title = if (sides.size == 2) {
                val (a, b) = sides
                ev.title.ifBlank { a.team.name.ifBlank { a.team.fullName } + " v " + b.team.name.ifBlank { b.team.fullName } }
            } else ev.title
            val live = ev.state == com.nuvio.tv.livetv.sports.GameState.LIVE
            val pre = ev.state == com.nuvio.tv.livetv.sports.GameState.PRE
            val tag = when {
                live -> null
                pre && ev.hasTime -> dayAndTime(ev.startMs, now, clock24)
                else -> com.nuvio.tv.livetv.sports.cornerStatus(appContext, ev, clock24, hideScores)
            }
            val status = when {
                live -> listOf(com.nuvio.tv.livetv.sports.cornerStatus(appContext, ev, clock24, hideScores))
                pre && ev.hasTime -> {
                    val m = ((ev.startMs - now) / 60_000L).toInt()
                    listOfNotNull(when {
                        m <= 0 -> appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_hero_starting)
                        m < 60 -> appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_hero_starts_in_min, m)
                        m < 6 * 60 -> appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_hero_starts_in_hours, m / 60, m % 60)
                        else -> null
                    })
                }
                else -> emptyList()
            }
            val overline = listOfNotNull(
                league?.name?.takeIf { it.isNotBlank() } ?: league?.short,
                com.nuvio.tv.livetv.sports.displayNote(appContext, ev)?.takeIf { it.isNotBlank() }
            ).distinct().joinToString(" · ").takeIf { it.isNotBlank() }
            val watchOn = game.channels.map { it.channel.name }.distinct().take(3)
                .ifEmpty { ev.broadcasts.distinct().take(3) }
            val description = listOfNotNull(com.nuvio.tv.livetv.sports.displaySubtitle(appContext, ev), ev.about).firstOrNull { it.isNotBlank() }
            val art = if (sides.size == 2) gameArt(ev) else {
                val ch = game.channels.firstOrNull()?.channel
                val tint = league?.color?.toInt()
                LiveHeroArt.channel(appContext, ch?.logo, ch?.name ?: league?.name ?: ev.title, tint)
            }
            art?.let {
                LiveHomeHero.show(LiveHero(
                    rowKey = rowKey, cardKey = cardKey, title = title,
                    overline = overline,
                    teams = if (sides.size == 2) sides.map { s -> s.team } else emptyList(),
                    live = live, tag = tag, status = status,
                    progress = if (live) com.nuvio.tv.livetv.sports.progressOf(ev, now) else null,
                    description = description, watchOn = watchOn, backdrop = it
                ))
            }
        }
    }

    /** The big picture for a game with two teams (null for other events): the teams in the order and colours of its card. */
    private suspend fun gameArt(ev: com.nuvio.tv.livetv.sports.SportsEvent): String? {
        val sport = com.nuvio.tv.livetv.sports.SportsCatalog.league(ev.leagueId)?.sport
        val sides = if (sport != null) ev.ordered(sport) else ev.sides
        if (sides.size != 2) return null
        suspend fun color(t: com.nuvio.tv.livetv.sports.TeamInfo): Int = com.nuvio.tv.livetv.mui.teamPaint(t).toArgb()
        val (a, b) = sides.map { it.team }
        return LiveHeroArt.game(
            appContext, com.nuvio.tv.livetv.mui.CardStyles.current, LiveTvLauncherRows.keptCardColor(appContext),
            a.logo, a.abbr.ifBlank { a.name }, color(a), b.logo, b.abbr.ifBlank { b.name }, color(b)
        )
    }

    /** "Today 7:30 PM", "Tomorrow 1:00 PM", "Sat 3:00 PM". */
    private fun dayAndTime(startMs: Long, now: Long, use24h: Boolean): String {
        val clock = com.nuvio.tv.livetv.ui.formatClock(startMs, use24h)
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = now
        val today = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val tomorrow = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = startMs
        val day = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        return when (day) {
            today -> appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_rows_upcoming_today, clock)
            tomorrow -> appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_rows_upcoming_tomorrow, clock)
            else -> {
                val locale = appContext.resources.configuration.locales[0]
                val weekday = java.text.SimpleDateFormat("EEE", locale).format(java.util.Date(startMs))
                appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_rows_upcoming_day, weekday, clock)
            }
        }
    }

    /** Each row's name, by row id. */
    val names: StateFlow<Map<String, String>> = homeRows.names

    private val settings: StateFlow<LiveTvSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())
    private val userState: StateFlow<LiveUserState> = prefs.userState
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())

    val rows: StateFlow<List<HomeLiveRow>> = homeRows.shownRows
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val playbackState: StateFlow<LivePlaybackState> = playback.state
    val use24h: StateFlow<Boolean> = settings.map { it.use24HourClock }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now

    private class Inputs(
        val channels: List<LiveChannel>,
        val user: LiveUserState,
        val settings: LiveTvSettings,
        val rows: List<HomeLiveRow>,
        val unlocked: Set<String>
    )

    /** Each channels row's channels (before what's on is known), by row id. */
    private val selections: StateFlow<Map<String, List<LiveChannel>>> = combine(
        channelStore.displayChannels, userState, settings,
        rows.map { list -> list.filter { it.kind == HomeLiveRow.KIND_CHANNELS } }.distinctUntilChanged(),
        ParentalControls.unlocked
    ) { c, u, s, r, unlocked -> Inputs(c, rowUser(u), s, r, unlocked) }
        .distinctUntilChanged { a, b ->
            a.channels === b.channels && a.unlocked == b.unlocked && a.user == b.user &&
                a.rows == b.rows && sameSelectionSettings(a.settings, b.settings)
        }
        .map { input ->
            if (input.rows.isEmpty() || input.channels.isEmpty()) return@map emptyMap()
            val guideLists = prepareGuideLists(input.channels, input.user, input.settings)
            input.rows.associate { row ->
                val list = guideLists.select(row.source, "", hasSources = true, exactGroup = true, showKeys = emptySet()).channels
                // Room for channels left out for having no listing.
                row.id to (if (row.limit == HomeLiveRow.ALL) list else list.take(row.limit * 3))
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Each channels row's cards, by row id. */
    val channelEntries: StateFlow<Map<String, List<LiveTvViewModel.HomeRowEntry>>> = combine(
        selections, rows, repository.programs, now, settings.map { it.epgOffsetMinutes }.distinctUntilChanged()
    ) { picked, rowList, progs, nowMs, offsetMinutes ->
        if (picked.isEmpty()) return@combine emptyMap()
        rowList.filter { it.kind == HomeLiveRow.KIND_CHANNELS }.associate { row ->
            val entries = homeRowEntries(
                picked[row.id].orEmpty(), progs, nowMs, offsetMinutes, row.hidePlaceholders, row.sort, repository::guideKeyFor
            )
            row.id to row.capped(entries)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val sportsClock = kotlinx.coroutines.flow.flow {
        while (true) { emit(System.currentTimeMillis()); delay(60_000) }
    }

    /**
     * Each Sports row's games when none with a channel is on now or about to start: its games
     * on now (channel or not) and the ones coming up in the next week, soonest first. Empty =
     * nothing at all to show (the row is left off Home).
     */
    internal val sportsFallback: StateFlow<Map<String, List<com.nuvio.tv.livetv.sports.SportsEvent>>> = combine(
        rows.map { list -> list.filter { it.kind == HomeLiveRow.KIND_SPORTS } }.distinctUntilChanged(),
        sportsRepo.events, sportsRepo.settings, sportsClock
    ) { list, events, sportsSettings, nowMs ->
        if (list.isEmpty()) return@combine emptyMap()
        list.associate { row -> row.id to homeRowFallbackEvents(events, sportsSettings, row, nowMs) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    internal fun requestCards(keys: List<String>) = repository.loadChannelsNow(keys)

    private fun selectedKeys(selection: Map<String, List<LiveChannel>>, rows: List<HomeLiveRow>) =
        rows.flatMap { row -> homeGuideKeys(selection[row.id].orEmpty(), row.hidePlaceholders, row.sort) }.distinct()

    private val restoringGuide = MutableStateFlow(false)

    init {
        viewModelScope.launch(Dispatchers.Default) {
            repository.needsHomeGuide.distinctUntilChanged().collectLatest { generation ->
                if (generation == null) {
                    restoringGuide.value = com.nuvio.tv.livetv.data.PlaybackMemory.compact.value
                    return@collectLatest
                }
                restoringGuide.value = true
                _now.value = System.currentTimeMillis()
                try {
                    repository.loadHomeGuide(selectedKeys(selections.value, rows.value))
                } finally {
                    restoringGuide.value = false
                }
            }
        }
        // Rows with nothing to show are left off Home (no empty gap where they'd be).
        viewModelScope.launch {
            combine(rows, channelEntries, sportsFallback, restoringGuide,
                com.nuvio.tv.livetv.data.PlaybackMemory.compact) { list, channels, sports, restoring, compact ->
                if (restoring || compact) return@combine null
                list.filter { r ->
                    when (r.kind) {
                        HomeLiveRow.KIND_CHANNELS -> channels[r.id].isNullOrEmpty()
                        HomeLiveRow.KIND_SPORTS -> sports[r.id].isNullOrEmpty()
                        else -> false
                    }
                }.mapTo(HashSet()) { it.id } as Set<String>
            }.distinctUntilChanged().collect {
                // Releasing listings behind the player is not a Home layout edit.
                if (it != null) homeRows.setEmptyLiveRows(it)
            }
        }
        viewModelScope.launch {
            // A Sports row lists games from every league: their saved scores are wanted now.
            rows.first { list -> list.any { it.kind == HomeLiveRow.KIND_SPORTS } }
            sportsRepo.wantAllSavedScores()
        }
        viewModelScope.launch(Dispatchers.Default) {
            // Nothing to do until a row is added.
            rows.first { list -> list.any { it.kind == HomeLiveRow.KIND_CHANNELS } }
            repository.ensureLoaded()
            while (true) {
                com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                _now.value = System.currentTimeMillis()
                repository.loadHomeGuide(selectedKeys(selections.value, rows.value))
                repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                delay(30_000)
            }
        }
        // The rows' channels: their listings straight away, if they aren't loaded yet.
        viewModelScope.launch(Dispatchers.Default) {
            combine(selections, rows) { selection, list -> selectedKeys(selection, list) }
                .distinctUntilChanged()
                .collectLatest { keys -> if (keys.isNotEmpty()) { delay(1_500); repository.loadHomeGuide(keys) } }
        }
    }

    /** Play [channel] from a row: Live TV then opens on [groupId] behind it. */
    fun play(channel: LiveChannel, groupId: String?) {
        if (groupId != null) session.currentGroupId.value = groupId
        // Another channel from a provider that's recording: the recording holds a connection.
        recordingElsewhere(recorder.recordings.value, channel, repository.channels.value)?.let { rec ->
            if (playback.playingChannel?.key != channel.key) {
                com.nuvio.tv.livetv.record.LiveTvNotice.showOnce(
                    "rec-connection:${rec.id}",
                    appContext.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_rec_connection_in_use, rec.title)
                )
            }
        }
        playback.play(channel)
        val adult = ParentalControls.isAdult(channel.group) || ParentalControls.isAdult(channel.name)
        viewModelScope.launch {
            prefs.recordWatched(channel.key, addToRecent = !adult)
            if (groupId != null && channelInGroup(channel, groupId, prefs.userState.first())) prefs.setLastGroup(groupId)
        }
    }

    /** Home's On Demand rows, as Nuvio catalog rows (by row id). */
    fun setVodRows(rows: Map<String, com.nuvio.tv.domain.model.CatalogRow>) = homeRows.setVodRows(rows)

    fun setTileRows(rows: Map<String, com.nuvio.tv.domain.model.Collection>) = homeRows.setTileRows(rows)

    fun setSavedRows(rows: Map<String, com.nuvio.tv.domain.model.CatalogRow>) = homeRows.setSavedRows(rows)

    fun markFullscreenOpened() {
        session.returningFromFullscreen = true
    }

    private fun sameSelectionSettings(a: LiveTvSettings, b: LiveTvSettings): Boolean =
        a.channelSort == b.channelSort && a.sequentialNumbers == b.sequentialNumbers &&
            a.showFavoritesGroup == b.showFavoritesGroup && a.showRecentGroup == b.showRecentGroup &&
            a.showAllChannelsGroup == b.showAllChannelsGroup && a.groupSort == b.groupSort &&
            a.groupPlaylistHeadings == b.groupPlaylistHeadings && a.parentalPin == b.parentalPin &&
            a.lockAdultContent == b.lockAdultContent
}

internal fun channelHero(
    appContext: android.content.Context,
    rowKey: String,
    entry: LiveTvViewModel.HomeRowEntry,
    clock24: Boolean,
    now: Long,
    backdrop: String = "",
    description: String? = null,
    showNumber: Boolean = true,
): LiveHero {
    val ch = entry.channel
    val p = entry.now
    val cardKey = rowKey + "|" + ch.key
    val status = if (p != null) listOfNotNull(
        com.nuvio.tv.livetv.ui.formatClock(p.startMs, clock24) + " – " + com.nuvio.tv.livetv.ui.formatClock(p.stopMs, clock24),
        ((p.stopMs - now) / 60_000L).toInt().takeIf { it > 0 }?.let { appContext.inAppLanguage().getString(com.nuvio.tv.R.string.home_hero_min_left, it) }
    ) else emptyList()
    val progress = p?.let { ((now - it.startMs).toFloat() / (it.stopMs - it.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f) }
    val next = entry.next?.takeIf { it.title.isNotBlank() }
    return LiveHero(
        rowKey = rowKey, cardKey = cardKey,
        title = p?.title?.takeIf { it.isNotBlank() } ?: ch.name,
        channelLogo = ch.logo?.takeIf { it.isNotBlank() },
        channelNumber = ch.number.takeIf { showNumber && it > 0 }?.toString(),
        channelName = ch.name,
        live = p != null,
        status = status,
        progress = progress,
        description = (description ?: p?.description)?.takeIf { it.isNotBlank() },
        nextTime = next?.let { com.nuvio.tv.livetv.ui.formatClock(it.startMs, clock24) },
        nextTitle = next?.title,
        backdrop = backdrop
    )
}
