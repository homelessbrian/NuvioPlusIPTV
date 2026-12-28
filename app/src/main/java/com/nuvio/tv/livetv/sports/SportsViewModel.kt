package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.inAppLanguage
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SportsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val repo: SportsRepository,
    private val playback: LiveTvPlaybackController,
    private val livePrefs: LiveTvPreferences,
    private val liveRepo: LiveTvRepository,
    private val recordings: com.nuvio.tv.livetv.record.LiveTvRecordingScheduler,
    private val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    private val watchSelection: SportsWatchSelection,
    private val profiles: com.nuvio.tv.core.profile.ProfileManager,
    probeHost: SportsProbeHost,
) : ViewModel() {
    private val channelProbeHost = probeHost.bind(viewModelScope)
    internal val channelChecks get() = channelProbeHost.results
    internal val probeBlockedByPlayback get() = channelProbeHost.blockedByPlayback
    internal val recheckingChannels get() = channelProbeHost.rechecking
    internal fun openChannelChecks(eventId: String, channels: List<LiveChannel>, automatic: Boolean) = channelProbeHost.open(eventId, channels, automatic)
    internal fun closeChannelChecks(eventId: String) = channelProbeHost.close(eventId)
    internal fun recheckChannels(eventId: String) = channelProbeHost.recheck(eventId)
    internal fun prioritizeChannelChecks(keys: List<String>) = channelProbeHost.prioritize(keys)
    internal suspend fun stopChannelChecksForPlayback() = channelProbeHost.stopAndJoin()
    internal val previewReturn = SportsPreviewReturn()
    internal val hasPlaybackSelection: Boolean get() = playback.playingChannel != null
    private var playbackRequest = 0L
    private var playbackJob: kotlinx.coroutines.Job? = null

    /** Save only a live preview's selection before Multiview releases its shared player. */
    internal fun prepareMultiview(): String? {
        cancelPendingPlayback()
        channelProbeHost.stop()
        val channelKey = playback.state.value.takeIf { it.catchupTitle == null }?.channelKey
        previewReturn.prepare(profiles.activeProfileId.value, channelKey, SportsLaunch.pickedGame(channelKey))
        return channelKey
    }

    /** The last watched channel (Live TV's), read when the page closes. */
    private val lastWatchedKey: StateFlow<String?> = livePrefs.userState.map { it.lastChannelKey }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The page is closing (Settings, another page): remember the live channel in its window. */
    internal fun rememberWindowOnLeave() {
        val channelKey = playback.state.value.takeIf { it.catchupTitle == null }?.channelKey
        previewReturn.prepareOnLeave(
            profiles.activeProfileId.value, channelKey, SportsLaunch.pickedGame(channelKey), lastWatchedKey.value
        )
    }

    /**
     * A channel remembered when the page closed starts again only as Live TV's preview does
     * ("Resume last channel in preview"), in the same app run, while its game isn't over and
     * when nothing else was watched in the meantime.
     */
    internal suspend fun mayResumeAfterLeaving(request: SportsPreviewReturn.Request): Boolean {
        if (!request.leftPage) return true
        if (request.appOpen != com.nuvio.tv.livetv.ui.LiveTvAppOpens.count) return false
        if (!livePrefs.currentSettings().resumeLastInPreview) return false
        if (request.eventId != null && eventById(request.eventId)?.state == GameState.POST) return false
        return livePrefs.userState.first().lastChannelKey == request.lastWatched
    }

    val settings = repo.settings
    internal val liveSettings = livePrefs.settings
    internal val playlists = livePrefs.playlists
    /** Changes to your channel order (Backups & Game Channels), from a game page's Sort button. */
    internal fun updateLiveSettings(change: (com.nuvio.tv.livetv.model.LiveTvSettings) -> com.nuvio.tv.livetv.model.LiveTvSettings) {
        viewModelScope.launch { livePrefs.updateSettings(change) }
    }

    /** A playlist's channel groups, for picking preferred groups. */
    internal suspend fun groupNames(playlistId: String): List<String> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            BackupOrder.groupNames(repo.channelsForPicker(), playlistId)
        }
    val follows = repo.follows
    val events = repo.events
    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now
    /** [known] without an empty start: the page is made from the games, never from "none worked out yet". */
    private val knownGames: Flow<List<SportsEvent>> = kotlinx.coroutines.flow.combine(
        repo.known, repo.listingContext, _now.map { it / 60_000L }.distinctUntilChanged()
    ) { known, context, _ -> known to context }
        // A new minute matters only when a context card went live or ended.
        .map { (known, context) ->
            Triple(known, context, SportsClock.contextStamp(context, System.currentTimeMillis()))
        }
        .distinctUntilChanged { a, b -> a.first === b.first && a.second === b.second && a.third == b.third }
        .map { (known, context, _) -> SportsEventListings.withContext(known, context, System.currentTimeMillis()) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), replay = 1)
    /** The page's days, followed seasons and explicitly chosen source context (My Teams, game pages). */
    val known: StateFlow<List<SportsEvent>> = knownGames
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), emptyList())
    val listingSourceLeagues = repo.listingSourceLeagues
    val extraVersion = repo.extraVersion
    fun eventById(eventId: String): SportsEvent? = repo.eventById(eventId)
    val matches = repo.matches
    val loading = repo.loading
    val matching = repo.matching
    val problem = repo.problem
    val updatedAt = repo.updatedAt

    val use24h: StateFlow<Boolean> = livePrefs.settings.map { it.use24HourClock }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The guide's chosen backdrop (Settings → Live TV), shared so Sports matches it. */
    val backdrop: StateFlow<String> = livePrefs.settings.map { it.guideBackdrop }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, "auto")

    /** Live TV has channels at all (otherwise the page explains channels need a playlist). */
    val hasChannels: StateFlow<Boolean> = liveRepo.channels.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    // ---- the page's lists (games of the day, sections, My Teams' rows), built in the background

    private val pageQuery = MutableStateFlow<SportsPageQuery?>(null)

    /** The screen's day and filter (see [SportsPageQuery]). */
    internal fun setPageQuery(q: SportsPageQuery) {
        pageQuery.value = q
        watchSelection.select(q)
    }

    internal val profile = profiles.activeProfileId
    private val rowSnapshot = SportsRowSnapshot(context.cacheDir) { context.inAppLanguage().getString(com.nuvio.tv.R.string.iptv_sports_live_upcoming) }

    internal val pageData: StateFlow<SportsPageSet?> = kotlinx.coroutines.flow.combine(
        kotlinx.coroutines.flow.combine(pageQuery.filterNotNull(), events, knownGames, matches) { q, ev, kn, m ->
            PageInputs(q, ev, kn, m)
        },
        kotlinx.coroutines.flow.combine(follows, settings, hasChannels) { f, s, h -> Triple(f, s, h) },
        profile,
        _now.map { it / 60_000L }.distinctUntilChanged()
    ) { a, b, id, _ ->
        SportsPageInputs(a.q, a.events, a.known, a.matches, b.first, b.second, b.third, id, System.currentTimeMillis())
    }
        // The clock moving on isn't a change until it moves a game between lists (see SportsClock).
        .distinctUntilChanged { a, b -> a.sameLists(b) }
        .prepareHubPages(rowSnapshot) { input, query, rows ->
        SportsPageLists.build(repo, query, input.events, input.known, input.matches, input.follows,
            input.settings, input.hasChannels, input.now, rows)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), null)

    private class PageInputs(val q: SportsPageQuery, val events: List<SportsEvent>, val known: List<SportsEvent>, val matches: Map<String, List<ChannelMatch>>)

    /** Live TV's "record early" and "record late" minutes (Settings → Live TV → Recordings). */
    val recordPadding: StateFlow<Pair<Int, Int>> = livePrefs.settings.map { it.recordPreMinutes to it.recordPostMinutes }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 2 to 5)

    init {
        viewModelScope.launch { recordings.schedules.collect { SportsRecordings.update(it) } }
        repo.start()
        viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                _now.value = now
                // Keep the existing refresh cadence aligned with the header clock's minute changes.
                delay(15_000L - now % 15_000L)
            }
        }
    }

    /** Tunes Live TV to the channel (the screen then opens it full screen). */
    fun watch(m: ChannelMatch) {
        previewReturn.cancel()
        playAfterChecks(m, rememberWatched = false)
    }

    internal suspend fun startAutoplay(event: SportsEvent, match: ChannelMatch): Boolean {
        previewReturn.cancel()
        cancelPendingPlayback()
        val request = playbackRequest
        val allowed = channelProbeHost.playbackGuard(match.channel)
        channelProbeHost.stopAndJoin()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (request != playbackRequest || !allowed() || eventById(event.id)?.state == GameState.POST) return false
        SportsLaunch.openedFromSports(event.id)
        SportsLaunch.pickGame(event.id, match.channel.key)
        playback.play(match.channel)
        selectWindow(match.channel.key)
        return true
    }

    internal suspend fun autoplaySource(
        event: SportsEvent, matches: List<ChannelMatch>, mode: SportsAutoplayMode, limit: Int,
    ): ChannelMatch? {
        val sort = repo.channelOrder.value
        val ranked = SportsAutoplay.candidates(matches, sort)
        val saved = repo.lastGameChannel(event.id) ?: repo.savedGameChannel(event.id)
        // The player's station copies need not appear in the game's ranked matches.
        // Resolve the saved key against today's playlist, then apply the normal playback guard.
        val previous = saved?.let { key ->
            ranked.firstOrNull { it.channel.key == key }
                ?: if (event.state == GameState.LIVE && repo.isGameBackup(event.id, key)) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        repo.channelsForPicker().firstOrNull { it.key == key }?.let(::asMatch)
                    }
                } else null
        }?.takeIf { channelProbeHost.playbackGuard(it.channel)() }
        val candidates = if (previous == null) ranked else listOf(previous) + (ranked - previous)
        if (candidates.isEmpty()) return null
        if (mode != SportsAutoplayMode.CHECK) return candidates.firstOrNull { channelProbeHost.playbackGuard(it.channel)() }
        // Keep the playback guard tied to the current profile, even if the check page has closed.
        val checks = channelProbeHost.checkForAutoplay(event.id, candidates.take(SportsAutoplay.checkCount(limit)).map { it.channel })
        if (previous != null && SportsAutoplay.pick(listOf(previous), checks, sort) {
                channelProbeHost.playbackGuard(it.channel)()
            } != null) return previous
        return SportsAutoplay.pick(candidates, checks, sort) { channelProbeHost.playbackGuard(it.channel)() }
    }

    private fun cancelPendingPlayback() {
        playbackRequest++
        playbackJob?.cancel()
        videoJob?.cancel()
    }

    private fun playAfterChecks(
        m: ChannelMatch, rememberWatched: Boolean, onStarted: () -> Unit = {},
        stillAllowed: () -> Boolean = channelProbeHost.playbackGuard(m.channel),
    ) {
        cancelPendingPlayback()
        val request = playbackRequest
        playbackJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            channelProbeHost.stopAndJoin()
            if (request != playbackRequest || !stillAllowed()) return@launch
            playback.play(m.channel)
            selectWindow(m.channel.key)
            onStarted()
            if (rememberWatched) runCatching { livePrefs.recordWatched(m.channel.key) }
        }
    }

    private var videoJob: kotlinx.coroutines.Job? = null

    /**
     * A replay or highlights video picked on a finished game: played full screen ([onReady] opens
     * Live TV). NHL's and YouTube's videos are worked out first (a moment).
     */
    fun playReplay(m: ChannelMatch, eventId: String?, onReady: () -> Unit) {
        cancelPendingPlayback()
        channelProbeHost.stop()
        previewReturn.cancel()
        videoJob?.cancel()
        val stillAllowed = channelProbeHost.playbackGuard(m.channel, replay = true, replayGameId = eventId)
        if (!SportsVideos.needsResolving(m.channel)) {
            playAfterChecks(m, rememberWatched = false, onStarted = onReady, stillAllowed = stillAllowed)
            return
        }
        val request = playbackRequest
        videoJob = viewModelScope.launch {
            channelProbeHost.stopAndJoin()
            if (request != playbackRequest || !stillAllowed()) return@launch
            com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_sports_opening_video))
            val ch = runCatching { repo.playableVideo(m.channel) }.getOrNull()
            if (ch == null) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(context.inAppLanguage().getString(R.string.iptv_sports_video_cant_play))
                return@launch
            }
            if (request != playbackRequest || !stillAllowed()) return@launch
            playback.play(ch)
            selectWindow(ch.key)
            onReady()
        }
    }

    // ---- the video window (the same player as Live TV's preview and full screen)

    // Do not carry an explicit selection over to another tune from Home or the Guide.
    private val windowSelection = MutableStateFlow<SportsWindow?>(null)

    private fun selectWindow(key: String) {
        windowSelection.value = SportsWindow(key, SportsLaunch.pickedGame(key))
    }

    /** The shared Live TV player, for the video window (what it shows between channels). */
    internal val windowPlayback: LiveTvPlaybackController get() = playback
    /** The channel playing now (null: nothing), for the PLAYING tags and the window. */
    val playingKey: StateFlow<String?> = playback.state
        .map { if (it.catchupTitle == null) it.channelKey else null }
        .distinctUntilChanged()
        .onEach { key -> if (key != windowSelection.value?.key) windowSelection.value = null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The window's channel is really playing ([onAirKey]): only then do the PLAYING tags show. */
    val onAir: StateFlow<Boolean> = playback.state
        .map { onAirKey(it) != null }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Resolve once across all games, even if the highlighted row only contains one of them. */
    internal val sportsWindow: StateFlow<SportsWindow?> = combine(
        playingKey, windowSelection, events, matches, now
    ) { key, selection, games, channels, time ->
        resolveSportsWindow(key, selection, games, channels, time)
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), null)

    /**
     * Anything in the window at all (a channel, a replay, a highlight, playing or paused): the
     * Sports page shows the window; with nothing, the highlighted game and its table instead.
     */
    val windowInUse: StateFlow<Boolean> = playback.state
        .map { it.channelKey != null }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * The channel in the window and, for a catch-up, the show being replayed: lets Now playing describe a channel
     * that isn't one of Sports' games (a regular show started from the guide).
     */
    internal val windowChannelState: StateFlow<Pair<String?, String?>> = playback.state
        .map { it.channelKey to it.catchupTitle }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null to null)

    /** The guide's now/next listings, for the show on now on a channel that isn't a game. */
    internal val windowGuideGeneration get() = liveRepo.guideGeneration
    internal fun requestWindowChannel(key: String) = liveRepo.loadChannelsNow(listOf(key))

    internal val guidePrograms: StateFlow<Map<String, List<com.nuvio.tv.livetv.model.EpgProgram>>> get() = liveRepo.programs

    /** The channel playing in the window (null: none, or another one by now). */
    internal fun windowChannel(key: String?): com.nuvio.tv.livetv.model.LiveChannel? =
        key?.let { k -> playback.playingChannel?.takeIf { it.key == k } }

    /** The show on now on [channelKey] at [now], with the user's guide time offset applied (null: no listing). */
    internal fun showOnNow(
        programs: Map<String, List<com.nuvio.tv.livetv.model.EpgProgram>>,
        channelKey: String,
        now: Long,
        offsetMinutes: Int,
    ): com.nuvio.tv.livetv.model.EpgProgram? {
        val shift = offsetMinutes * 60_000L
        val at = now - shift
        val show = programs[liveRepo.guideKeyFor(channelKey)].orEmpty().firstOrNull { at >= it.startMs && at < it.stopMs }
            ?: return null
        if (LiveTvRepository.isPlaceholderTitle(show.title)) return null
        return if (shift == 0L) show else show.copy(startMs = show.startMs + shift, stopMs = show.stopMs + shift)
    }

    /** Something is playing (or starting) in the window, not paused: the TV stays awake. */
    val playingNow: StateFlow<Boolean> = playback.state
        .map { it.channelKey != null && (it.isPlaying || it.isBuffering) && !it.userPaused }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val player: androidx.media3.common.Player? get() = playback.player
    /** Use the shared controller so preview pause keeps its live rewind and state tracking. */
    internal fun togglePreviewPause() = playback.togglePause()
    fun attachPlayer(): androidx.media3.common.Player = playback.attach()
    fun detachPlayer() { playback.detach() }
    fun onSurfaceAttached() = playback.onSurfaceAttached()
    /** The page has no spot for the video window (see LiveTvPlaybackController.setPictureHidden). */
    fun setPictureHidden(hidden: Boolean) = playback.setPictureHidden(hidden)

    /** Stops what the Sports video window plays (the new look's Now playing › Stop). */
    fun stopWindow() {
        cancelPendingPlayback()
        channelProbeHost.stop()
        playback.stop()
    }

    /**
     * The window is on screen: offer its live channel to Modern Home, as the Guide's preview does
     * ("Keep Live TV playing on Home").
     */
    internal fun offerWindowToHome(keep: Boolean) {
        playback.guidePreview = sportsHomeOffer(
            keep && profiles.activeProfileReady.value, profiles.activeProfileId.value,
            playback.state.value.takeIf { it.catchupTitle == null }?.channelKey
        )
    }

    /** Plays the channel in the Sports page's window (no full screen), remembered as last watched. */
    fun playHere(m: ChannelMatch) {
        previewReturn.cancel()
        val resumeChecks = channelProbeHost.previewCheckResumption()
        if (playback.playingChannel?.key == m.channel.key && playingKey.value != null) {
            cancelPendingPlayback()
            channelProbeHost.stop()
            selectWindow(m.channel.key)
            resumeChecks()
            return
        }
        playAfterChecks(m, rememberWatched = true, onStarted = resumeChecks)
    }

    /**
     * From the start (catch-up): handed to Live TV, which starts it when it opens. False when
     * the channel can't replay it.
     */
    fun watchFromStart(ev: SportsEvent, m: ChannelMatch): Boolean {
        if (!m.catchup) return false
        cancelPendingPlayback()
        channelProbeHost.stop()
        previewReturn.cancel()
        val league = SportsCatalog.league(ev.leagueId)
        val program = m.program?.takeIf { it.startMs <= ev.startMs + 30 * 60_000L }
            ?: EpgProgram(
                startMs = ev.startMs,
                stopMs = ev.endMs ?: (ev.startMs + (league?.minutes ?: 180) * 60_000L),
                title = ev.title
            )
        SportsLaunch.catchup(SportsLaunch.Catchup(m.channel.key, program))
        return true
    }

    /** League Networks: a channel straight from its tile (not tied to a game). */
    private fun asMatch(ch: LiveChannel) = ChannelMatch(ch, 150, MatchReason.LeagueNetwork, null, null, false)

    /** Plays the channel in the Sports page's window. */
    fun playChannelHere(ch: LiveChannel) = playHere(asMatch(ch))

    /** Tunes Live TV to the channel (the screen then opens it full screen). */
    fun watchChannel(ch: LiveChannel) = watch(asMatch(ch))

    /** Nothing followed yet and Pick Your Teams never seen: it opens by itself. */
    suspend fun isFirstVisit(): Boolean {
        val f = SportsFollows.fromJson(livePrefs.sportsMineJson.first())
        return !f.setUp && f.isEmpty
    }

    /** The card designs haven't been shown to this profile yet. */
    suspend fun asksCardStyle(): Boolean = !SportsFollows.fromJson(livePrefs.sportsMineJson.first()).cardStyleAsked

    /**
     * Records [ev] on [m]'s channel: from 5 minutes before the start (or Live TV's own "record
     * early", if that's more) for [minutes] from the start, plus Live TV's "record late".
     * Returns the message to show.
     */
    fun record(ev: SportsEvent, m: ChannelMatch, minutes: Int): String {
        cancelPendingPlayback()
        channelProbeHost.stop()
        val pre = recordPadding.value.first * 60_000L
        val extraEarly = (SportsRecordings.EARLY_MS - pre).coerceAtLeast(0L)
        val league = SportsCatalog.league(ev.leagueId)
        val program = EpgProgram(
            startMs = ev.startMs - extraEarly,
            stopMs = ev.startMs + minutes * 60_000L,
            title = ev.title,
            description = listOfNotNull(league?.name, displaySubtitle(context, ev)).joinToString(" · ").ifBlank { null }
        )
        return recordings.add(m.channel, program)
    }

    /** Your recordings (the game page lists a finished game's own recording). */
    internal val recorded get() = recorder.openRecordings

    /** The recording made of [ev] (same title, started around its kick-off), that can be played. */
    internal fun recordingFor(ev: SportsEvent, list: List<com.nuvio.tv.livetv.record.LiveTvRecording>): com.nuvio.tv.livetv.record.LiveTvRecording? {
        val key = SportsRecordings.titleKey(ev.title)
        return list.filter { rec ->
            rec.status != com.nuvio.tv.livetv.record.RecordingStatus.FAILED &&
                SportsRecordings.titleKey(rec.title) == key &&
                (if (rec.programStartMs > 0) rec.programStartMs else rec.startedAtMs) in (ev.startMs - 30 * 60_000L)..(ev.startMs + 90 * 60_000L) &&
                recorder.playlistFile(rec).isFile
        }.maxByOrNull { it.durationSec }
    }

    fun cancelRecording(ev: SportsEvent) {
        SportsRecordings.forEvent(ev)?.let { recordings.cancel(it.id) }
    }

    suspend fun teams(league: League): List<TeamInfo> = repo.teams(league)
    suspend fun plays(ev: SportsEvent): List<ScoringPlay> = repo.scoringPlays(ev)
    fun knownPlays(ev: SportsEvent): List<ScoringPlay> = repo.knownPlays(ev)
    suspend fun extras(ev: SportsEvent): GameExtras? = repo.gameExtras(ev)
}
