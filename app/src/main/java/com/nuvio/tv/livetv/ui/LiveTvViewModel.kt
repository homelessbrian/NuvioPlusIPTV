package com.nuvio.tv.livetv.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.record.withRecordingGuideDetails
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.ZapMode
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Matches Nuvio's side-menu setting: classic drawer, modern floating panel, or modern with blur. */
enum class LiveMenuStyle { CLASSIC, MODERN, MODERN_BLUR }

/**
 * Counts each time the app is opened (MainActivity created fresh). Android TV usually keeps the
 * app running in the background after Back or Home, so "once per app launch" has to mean once
 * per open, not once per process.
 */
object LiveTvAppOpens {
    @Volatile var count = 0
}

/** In-memory session shared by the guide, the full-screen player and Live TV settings. */
@Singleton
class LiveTvSession @Inject constructor(repository: LiveTvRepository, prefs: LiveTvPreferences) {
    internal val guideFilters by lazy { GuideFilterSession(repository, prefs) }
    val currentGroupId = MutableStateFlow<String?>(null)
    internal var browseReturn: GuideBrowseReturn? = null
    internal var backupReturn: BackupGuideReturn? = null
    /**
     * The order Recently Watched shows while you stay in it. A channel played from that list is
     * saved as the most recent straight away, but the list itself doesn't jump under you: it moves
     * to the top once you've been to another group (or left Live TV) and come back.
     */
    val heldRecent = MutableStateFlow<List<String>?>(null)
    /** The [LiveTvAppOpens.count] that "Start in Full Screen" last ran for. */
    var autoPlayedForOpen = -1
    /** Set when full screen opens, so Back to the guide returns to the channel, not the groups. */
    var returningFromFullscreen = false
    /** Overlay mode off: Left in full screen returns to the guide with the groups open. */
    var openGroupsOnReturn = false
    val collapsedPlaylists = MutableStateFlow<Set<String>>(emptySet())
    /** The saved folded playlists have been loaded into [collapsedPlaylists]. */
    var collapsedLoaded = false
    /** Sleep timer: when playback stops (null = off). Kept while the app is open. */
    val sleepAtMs = MutableStateFlow<Long?>(null)
    /** The "closed while starting" note has been shown (once per app launch). */
    var crashNoticeShown = false
}

data class LiveTvUiState(
    val groups: List<ChannelGroup> = emptyList(),
    val selectedGroupId: String = ChannelGroup.ALL,
    val channels: List<LiveChannel> = emptyList(),
    val allVisibleChannels: List<LiveChannel> = emptyList(),
    val stations: GuideStations? = null,
    val selectedRows: GuideStationRows? = null,
    val allRows: GuideStationRows? = null,
    val ungroupedChannels: List<LiveChannel> = channels,
    val hasSources: Boolean = true,
    val searchQuery: String = "",
    /** The guide search is still looking through the stored guide for matching shows (no "no matches" yet). */
    val searchingShows: Boolean = false,
    /** Non-special groups in the order shown, used when the user moves a group. */
    val orderableGroupIds: List<String> = emptyList(),
    val customGroups: List<ChannelGroup> = emptyList(),
    /** Where "back" and fallbacks go: All channels, or the first group when that's hidden. */
    val defaultGroupId: String = ChannelGroup.ALL
) {
    fun rowKey(key: String?, rows: GuideStationRows? = selectedRows): String? =
        if (key == null || stations == null) key else rows?.representative?.get(stations.station(key)) ?: key

    internal fun alternatives(key: String): List<LiveChannel> =
        stations?.let { selectedRows?.alternatives?.get(it.station(ChannelPlacement.baseKeyOf(key))) }.orEmpty()

    /** The group to switch to for [channel], or null when its row is showing already (its own, or the one it is folded into). */
    internal fun groupToReach(channel: LiveChannel): String? {
        val row = rowKey(channel.key)
        return if (channels.any { it.key == row }) null else groupFor(channel)
    }

    /** The group to switch to so [channel] is in the list. */
    fun groupFor(channel: LiveChannel): String =
        if (groups.any { it.id == ChannelGroup.ALL }) ChannelGroup.ALL else channel.groupId
}

/** "Until I stop it" recordings still end after this long, so a forgotten one can't fill the drive. */
private const val UNTIL_STOPPED_MAX_MS = 12 * 60 * 60_000L

/** How long the list must stay the same before the soft-launch copy is written. */
private const val SOFT_LAUNCH_SAVE_DELAY_MS = 4_000L

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    val playback: LiveTvPlaybackController,
    private val session: LiveTvSession,
    private val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    private val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver,
    private val matcher247: com.nuvio.tv.livetv.data.LiveTv247Matcher,
    layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    driveSync: com.nuvio.tv.livetv.sync.LiveTvDriveSync,
    val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    val scheduler: com.nuvio.tv.livetv.record.LiveTvRecordingScheduler,
    private val guideProbeProvider: javax.inject.Provider<com.nuvio.tv.livetv.sports.SportsProbeHost>,
    sportsRepository: com.nuvio.tv.livetv.sports.SportsRepository,
    private val hooks: com.nuvio.tv.livetv.player.LiveTvPlayerHooks,
    private val titleFixes: com.nuvio.tv.livetv.data.TitleMatchFixes
) : ViewModel(), com.nuvio.tv.livetv.player.LiveTvPlayerHooks.Owner {

    init {
        // Google Drive sync (if connected): pick up a newer setup from another TV.
        driveSync.start()
    }

    /** A user-facing text in the app's language (notices and recording messages). */
    private fun string(resId: Int, vararg args: Any): String =
        recorder.appContext.withAppLocale().getString(resId, *args)


    /** Nuvio's side-menu appearance (Layout settings), so Live TV panels can match it. */
    val menuStyle: StateFlow<LiveMenuStyle> = combine(
        layoutPrefs.modernSidebarEnabled,
        layoutPrefs.modernSidebarGlass
    ) { modern, glass ->
        val blur = glass != com.nuvio.tv.domain.model.SidebarGlass.NONE
        when {
            !modern -> LiveMenuStyle.CLASSIC
            blur && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> LiveMenuStyle.MODERN_BLUR
            else -> LiveMenuStyle.MODERN
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LiveMenuStyle.CLASSIC)

    /** True once the side-menu look has really been read (until then [menuStyle] is only a placeholder). */
    val menuStyleLoaded: StateFlow<Boolean> = combine(
        layoutPrefs.modernSidebarEnabled,
        layoutPrefs.modernSidebarGlass
    ) { _, _ -> true }.stateIn(viewModelScope, SharingStarted.Eagerly, false)


    /**
     * True once the saved settings have really been read. A separate flag, not a check on [settings]
     * itself: when every Live TV setting is still at its default, the saved settings equal the
     * placeholder, so [settings] never changes and the guide would wait forever (a black page).
     * Set on the same read that fills [settings], so the two always arrive together.
     */
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded

    val settings: StateFlow<LiveTvSettings> = prefs.settings
        .onEach { _settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())

    val userState: StateFlow<LiveUserState> = prefs.userState
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())

    /** Picture shape per channel (see [com.nuvio.tv.livetv.player.PictureShape]). */
    val pictureShapes: StateFlow<Map<String, String>> = prefs.pictureShapes
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun pictureShapeOf(channelKey: String?): com.nuvio.tv.livetv.player.PictureShape =
        com.nuvio.tv.livetv.player.PictureShape.of(channelKey?.let {
            pictureShapes.value[it] ?: pictureShapes.value[ChannelPlacement.baseKeyOf(it)]
        })

    fun setPictureShape(channelKey: String, shape: com.nuvio.tv.livetv.player.PictureShape) {
        viewModelScope.launch { prefs.setPictureShape(channelKey, shape) }
    }

    val status: StateFlow<LiveTvStatus> = repository.status
    val playbackState: StateFlow<LivePlaybackState> = playback.state

    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now

    private val searchQuery = MutableStateFlow("")
    /** Channels with a show matching the guide search (on now or in the next day), found in the stored guide. */
    private val searchShowKeys = MutableStateFlow<Set<String>>(emptySet())
    private var searchShowsJob: kotlinx.coroutines.Job? = null
    private val searchShowsPending = MutableStateFlow(false)

    /**
     * Guide Time Offset: each channel's listings as last moved, by the original list. Declared
     * before [programs], whose first run can start while the rest is still being set up.
     */
    private val shiftedLists = java.util.IdentityHashMap<List<EpgProgram>, List<EpgProgram>>()
    private var shiftedBy = 0L

    /** Programs with the user's EPG time offset applied. */
    val programs: StateFlow<Map<String, List<EpgProgram>>> = combine(
        repository.programs,
        settings.map { it.epgOffsetMinutes }.distinctUntilChanged(),
        // Copy spots and which of them have a guide of their own (see ChannelPlacement).
        userState.map { u ->
            val spots = (u.channelCopies.values.flatten() + u.customGroups.flatMap { it.channelKeys })
                .filterTo(HashSet()) { com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it) }
            val ownGuide = u.epgOverrides.keys.filterTo(HashSet()) { com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it) }
            spots to ownGuide
        }.distinctUntilChanged()
    ) { map, offset, spots ->
        val shifted = if (offset == 0) { shiftedLists.clear(); map } else {
            val shift = offset * 60_000L
            if (shift != shiftedBy) { shiftedLists.clear(); shiftedBy = shift }
            // Only channels whose listings changed are moved again: each update of the guide
            // (as the hours pass, scrolling ahead) used to copy every show of every channel, and
            // made every guide row redraw. Keyed by the list itself (same list = same listings).
            val next = java.util.IdentityHashMap<List<EpgProgram>, List<EpgProgram>>(map.size)
            val out = map.mapValues { (_, list) ->
                val moved = next[list] ?: shiftedLists[list] ?: list.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
                next[list] = moved
                moved
            }
            shiftedLists.clear()
            shiftedLists.putAll(next)
            out
        }
        // A copy spot without a guide of its own shows the original's listings, under its
        // own tag, so every row can look its shows up by the tag it carries.
        if (spots.first.isEmpty()) shifted else {
            var out: HashMap<String, List<EpgProgram>>? = null
            for (spot in spots.first) {
                if (spot in spots.second || spot in shifted) continue
                val list = shifted[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(spot)] ?: continue
                if (out == null) out = HashMap(shifted)
                out[spot] = list
            }
            out ?: shifted
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val eventChannels = repository.guideChannels.map(::GuideEventChannels)
        .flowOn(BackgroundWork.channelIndexing).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), replay = 1)

    private val channelNameSchedules = combine(
        eventChannels.map { it.slots }.distinctUntilChanged(),
        sportsRepository.known,
        sportsRepository.matches,
        prefs.playlists.map { list -> list.associate { it.id to it.lastUpdatedMs } }.distinctUntilChanged(),
        now,
    ) { slots, events, matches, updated, time ->
        EventGuidePrograms.infer(slots, events, matches, updated, time)
    }.distinctUntilChanged()

    private val guideListings = combine(
        programs,
        channelNameSchedules,
        userState.map { it.epgOverrides.keys }.distinctUntilChanged(),
    ) { listings, inferred, assigned ->
        listings to EventGuidePrograms.merge(listings, inferred, assigned)
    }

    private val hasSources: StateFlow<Boolean> = prefs.playlists.map { sources -> sources.any { !it.sportsOnly } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /**
     * Channels with the user's renames and renumbering applied. Worked out once for the whole
     * app (guide, full screen and search share it) instead of once per screen.
     */
    val displayChannels: StateFlow<List<LiveChannel>> = channelStore.displayChannels

    internal val activeProfileId get() = prefs.activeProfileId

    /** Resolve just the returning channel, with the same visibility rules as the pane picker. */
    internal suspend fun awaitMultiviewPlaylistChannel(profileId: Int, channelKey: String): LiveChannel? =
        combine(activeProfileId, prefs.activeProfileReady, displayChannels, prefs.userState, prefs.settings) {
                profile, ready, channels, user, settings ->
            profile to if (ready && profile == profileId) {
                channelStore.displayedChannel(channelKey, channels)?.takeIf {
                    liveTvChannelVisibility(listOf(it), user, settings).visible.isNotEmpty()
                }
            } else null
        }.first { (profile, channel) -> profile != profileId || channel != null }.second

    internal fun mayResumeMultiviewPlaylistChannel(profileId: Int, channel: LiveChannel): Boolean =
        prefs.activeProfileReady.value && activeProfileId.value == profileId &&
            channelStore.displayedChannel(channel.key) == channel &&
            liveTvChannelVisibility(listOf(channel), userState.value, settings.value).visible.isNotEmpty()

    internal fun toggleModernGuideFavoriteBadge() {
        viewModelScope.launch { prefs.toggleModernGuideFavoriteBadge() }
    }

    internal fun toggleModernGuideCatchupBadge() {
        viewModelScope.launch { prefs.toggleModernGuideCatchupBadge() }
    }

    internal val guideFilterSession = session.guideFilters
    internal val guideFilters = guideFilterSession.selection
    internal val guideFilterCoverage = guideFilterSession.coverage

    private val englishGuideSelected = guideFilters.map { it.language == "en" }.distinctUntilChanged()

    // The shared channel list also drives the Channels tab and the full-screen overlay.
    // Keep only a set of hidden event keys, independent of which tab is composed.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun eventVisibility(names: Map<String, EventName>): kotlinx.coroutines.flow.Flow<Set<String>?> {
        if (!com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) return flowOf(null)
        return combine(
            repository.guideGeneration, prefs.activeProfileId,
            settings.map { it.epgOffsetMinutes }.distinctUntilChanged(),
            com.nuvio.tv.livetv.data.PlaybackMemory.destination,
            now.map { it / 60_000L }.distinctUntilChanged()
        ) { _, _, _, destination, _ -> destination }.flatMapLatest { destination ->
            if (destination != com.nuvio.tv.livetv.data.PlaybackMemory.Destination.GUIDE) flowOf<Set<String>?>(null)
            else kotlinx.coroutines.flow.flow<Set<String>?> {
                val candidates = names.asSequence().filter { it.value != EventName.READABLE }.map { it.key }
                emit(repository.hiddenEventChannels(candidates) { key, rows ->
                    val name = names.getValue(key)
                    val requiresTitle = name == EventName.NON_ENGLISH || rows.any { it.preferredEnglishEventTitle() == null }
                    requiresTitle && rows.none { row ->
                        row.preferredEnglishEventTitle()?.let { !com.nuvio.tv.livetv.data.isExplicitGuidePlaceholder(it) } == true
                    }
                })
            }
        }.distinctUntilChanged()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    internal val guidePresentation = englishGuideSelected.flatMapLatest { english ->
        if (english) {
            eventChannels.map { it.eventNames() }.distinctUntilChanged().flatMapLatest { names ->
                combine(guideListings, eventVisibility(names).onStart { emit(null) }) { (listings, inferred), hidden ->
                    englishEventGuide(names, listings, inferred, hidden)
                }
            }
        } else {
            guideListings.map { (_, inferred) -> GuidePresentation(programOverrides = inferred) }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), GuidePresentation())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val hiddenEventKeys = englishGuideSelected.flatMapLatest { english ->
        if (english) guidePresentation.map { it.hiddenEventKeys }.distinctUntilChanged() else flowOf(emptySet())
    }

    // Custom group listing filters contributed by ghbarker (2026) for Nuvio + IPTV.
    // https://github.com/homelessbrian/NuvioPlusIPTV/pull/382
    private class FilteredGuideChannels(
        val shown: List<LiveChannel>,
        val all: List<LiveChannel> = shown,
        val placements: Map<String, Boolean> = emptyMap(),
    )

    private val guideFilteredChannels = combine(
        displayChannels, repository.guideChannels,
        combine(guideFilters, userState.map { it.epgOverrides.keys }.distinctUntilChanged()) { filters, overrides ->
            filters to overrides
        },
        guideFilterCoverage.map { it.result }.distinctUntilChanged(), hiddenEventKeys
    ) { shown, original, (filter, overrides), coverage, hiddenEvents ->
        if (!filter.active) FilteredGuideChannels(shown) else {
            val listings = coverage?.forChannels(original)
            val assignedSpots = if (listings != null && filter.listings != GuideListings.ALL) {
                overrides.filter(ChannelPlacement::isPlacement).groupBy(ChannelPlacement::baseKeyOf)
            } else emptyMap()
            val placements = HashMap<String, Boolean>()
            val allowed = original.asSequence().filter { channel ->
                val languageMatches = (filter.language != "en" || channel.key !in hiddenEvents) &&
                    filter.matchesLanguage(channel.name, channel.group, channel.guideLanguage)
                assignedSpots[channel.key]?.forEach { spot ->
                    placements[spot] = languageMatches && listings.allowsChannel(spot, filter.listings)
                }
                languageMatches && listings.allowsChannel(channel.key, filter.listings)
            }.mapTo(HashSet()) { it.key }
            FilteredGuideChannels(shown.filter { it.key in allowed }, shown, placements)
        }
    }.flowOn(Dispatchers.Default)

    private val stationIndex = combine(repository.guideChannels, prefs.playlists.map { list -> list.filterNot { it.sportsOnly }.map { it.id } }.distinctUntilChanged(),
        prefs.settings.distinctUntilChanged { a, b -> a.groupDuplicateChannels == b.groupDuplicateChannels &&
            a.backupGroupBy == b.backupGroupBy && a.backupSourceOrder == b.backupSourceOrder &&
            a.backupQualityOrder == b.backupQualityOrder && a.backupGroupOrder == b.backupGroupOrder }
    ) { channels, sources, options ->
        channels.size to if (options.groupDuplicateChannels) {
            GuideStations.build(channels, options, sources, GuideStationCache.fileIn(recorder.appContext.cacheDir))
        } else null
    }.flowOn(BackgroundWork.channelIndexing)
        // uiState already collects this for the ViewModel's lifetime. Start matching alongside
        // the other Guide inputs, without queuing older catalogues while the UI attaches.
        .buffer(0).shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    private val guideLists = combine(
        guideFilteredChannels,
        // Only what the lists use: saving the last channel, its picture quality or audio track
        // (on every channel change) used to rebuild every list over every channel, right when a
        // slower box needed its processor to start the new channel.
        combine(prefs.userState.distinctUntilChanged { a, b -> sameForLists(a, b) }, session.heldRecent) { user, held ->
            if (held != null) user.copy(recent = held) else user
        },
        combine(prefs.settings, com.nuvio.tv.livetv.model.PlaylistGroupOrder.changes) { settings, _ -> settings },
        com.nuvio.tv.livetv.parental.ParentalControls.unlocked,
        stationIndex,
    ) { channels, user, s, _, index ->
        val (indexedSize, stations) = index
        // The display and station flows observe the same catalog independently. Do not sort
        // all channels against the previous empty index while the real grouping is in flight.
        if (s.groupDuplicateChannels && channels.all.isNotEmpty() &&
            (stations == null || indexedSize != channels.all.size)) return@combine null
        withContext(BackgroundWork.channelIndexing) {
            prepareGuideLists(
                channels.shown, user, s, stations.takeIf { s.groupDuplicateChannels }, context = recorder.appContext,
                placementSources = channels.all, placementCoverage = channels.placements,
            ) to channels.all.isNotEmpty()
        }
    }.filterNotNull()

    private val builtUiState = combine(
        guideLists,
        session.currentGroupId,
        combine(searchQuery, searchShowKeys, searchShowsPending) { q, keys, pending -> Triple(q, keys, pending) },
        hasSources,
    ) { (lists, fromCatalog), groupIdRaw, search, hasSrc ->
        val built = lists.select(groupIdRaw, search.first, hasSrc, exactGroup = false, showKeys = search.second)
        BuiltGuide(if (search.third) built.copy(searchingShows = true) else built, fromCatalog, groupIdRaw)
    }.flowOn(Dispatchers.Default)

    /**
     * Soft launch (see [com.nuvio.tv.livetv.data.LiveTvSoftLaunch]): the list as it was last shown, read from the device on a
     * cold start, or when Live TV is opened again while the app was still running in the background, shown until the
     * real list is built from the playlist (which then replaces it, never to come back).
     */
    private class BuiltGuide(val ui: LiveTvUiState, val fromCatalog: Boolean, val requestedGroup: String?)
    private class OpeningRows(val profile: Int, val ui: LiveTvUiState)
    private val softLaunch = MutableStateFlow<OpeningRows?>(null)
    @Volatile private var softRetired = false
    /** The channels were already in memory when this screen was made (for the report). */
    private val openedWarm = repository.status.value.loadedOnce

    val uiState: StateFlow<LiveTvUiState> = combine(
        builtUiState.map<BuiltGuide, BuiltGuide?> { it }.onStart { emit(null) },
        combine(softLaunch, activeProfileId, prefs.activeProfileReady) { rows, profile, ready ->
            rows?.ui?.takeIf { ready && rows.profile == profile }
        },
        repository.status.map { it.loadedOnce }.distinctUntilChanged(),
    ) { built, soft, loadedOnce ->
        // A loaded channel file is not a usable Guide yet. Keep the opening rows
        // until the matching, filtering and sorting of that same list finishes.
        // Restoring the playing group can run after the saved rows were displayed.
        // Switch group and rows together, never via the empty pre-catalogue state.
        if (!softRetired && built != null && retireGuideSnapshot(built.fromCatalog, built.ui.hasSources,
                loadedOnce, repository.guideChannels.value.isNotEmpty(), built.requestedGroup == session.currentGroupId.value)) {
            softRetired = true
            softLaunch.value = null
        }
        if (soft != null && !softRetired) soft else built?.ui ?: LiveTvUiState()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvUiState())

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun startSoftLaunch() {
        val openedAt = android.os.SystemClock.elapsedRealtime()
        // For the report: how long the channels took to show, and which list they came from.
        viewModelScope.launch {
            uiState.first { it.channels.isNotEmpty() }
            val shownMs = android.os.SystemClock.elapsedRealtime() - openedAt
            val fromSaved = softLaunch.value != null
            val warm = if (openedWarm) "app already running" else "app just started"
            val first = "Live TV opened ($warm): channels shown after $shownMs ms from the " + if (fromSaved) "saved list" else "full list"
            com.nuvio.tv.livetv.model.LiveTvLoadReport.opened(first)
            if (fromSaved) {
                uiState.first { softRetired }
                com.nuvio.tv.livetv.model.LiveTvLoadReport.opened("$first, full list after ${android.os.SystemClock.elapsedRealtime() - openedAt} ms")
            }
        }
        // Also with the channels already in memory: a new screen still has to name, group and sort
        // all of them again, which takes a slower box many seconds with a big playlist.
        viewModelScope.launch {
            prefs.activeProfileReady.first { it }
            if (softRetired) return@launch
            val profile = activeProfileId.value
            val file = repository.softLaunchFile() ?: return@launch
            val snap = withContext(Dispatchers.IO) {
                val key = com.nuvio.tv.livetv.data.LiveTvSoftLaunch.playlistsKey(prefs.playlists.first().filter { it.liveEnabled && !it.sportsOnly }.map { it.id })
                val saved = com.nuvio.tv.livetv.data.LiveTvSoftLaunch.read(file, key, repository::indexedSavedGroup)
                    ?: return@withContext null
                val user = prefs.userState.first()
                val options = prefs.currentSettings()
                saved.takeIf { openingRowsAllowed(it.selectedGroupId, it.channels, user, options) }
            } ?: return@launch
            if (softRetired || !prefs.activeProfileReady.value || activeProfileId.value != profile ||
                session.currentGroupId.value?.let { it != snap.selectedGroupId } == true) return@launch
            // Only the start of a very long group is saved. With a channel already playing, that could be a list
            // without it, and Live TV would open at the top instead of on the channel.
            if (openedWarm && snap.channels.size >= com.nuvio.tv.livetv.data.LiveTvSoftLaunch.MAX_CHANNELS) return@launch
            softLaunch.value = OpeningRows(profile, LiveTvUiState(
                groups = snap.groups, selectedGroupId = snap.selectedGroupId, channels = snap.channels,
                hasSources = true, orderableGroupIds = snap.orderableGroupIds, defaultGroupId = snap.defaultGroupId,
            ))
            if (snap.usedIndex) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide opening group read from the saved channel index")
        }
        // Write: once the real list has settled (a few seconds without change), only when what is shown changed, and only
        // for the group Live TV opens on, so the next start shows what it will open on. Never while a search is shown or a
        // locked group is unlocked (the snapshot is the list as anyone would see it before the PIN).
        viewModelScope.launch {
            var lastSig = 0
            uiState.debounce(SOFT_LAUNCH_SAVE_DELAY_MS).collect { ui ->
                if (!softRetired || !ui.hasSources || ui.groups.isEmpty() || ui.channels.isEmpty()) return@collect
                if (ui.searchQuery.isNotBlank() || ui.selectedGroupId == ChannelGroup.SEARCH) return@collect
                if (com.nuvio.tv.livetv.parental.ParentalControls.unlocked.value.isNotEmpty()) return@collect
                if (ui.groups.any { it.id == ui.selectedGroupId && it.locked }) return@collect
                if (settings.value.openGroup != OpenGroup.LAST && ui.selectedGroupId != openingGroupId(ui)) return@collect
                val shown = ui.channels.take(com.nuvio.tv.livetv.data.LiveTvSoftLaunch.MAX_CHANNELS)
                val sig = withContext(Dispatchers.Default) {
                    var h = ui.selectedGroupId.hashCode()
                    ui.groups.forEach { g -> h = 31 * h + g.hashCode() }
                    shown.forEach { c -> h = 31 * h + c.hashCode() }
                    31 * h + ui.orderableGroupIds.hashCode()
                }
                if (sig == lastSig) return@collect
                lastSig = sig
                withContext(Dispatchers.IO) {
                    val file = repository.softLaunchFile() ?: return@withContext
                    val key = com.nuvio.tv.livetv.data.LiveTvSoftLaunch.playlistsKey(prefs.playlists.first().filter { it.liveEnabled && !it.sportsOnly }.map { it.id })
                    // Every row is kept whole, not as a pointer into the saved lineup: a playlist update writes
                    // a new lineup, and the next start then had to throw this list away and wait for the full one.
                    com.nuvio.tv.livetv.data.LiveTvSoftLaunch.write(
                        file, key,
                        com.nuvio.tv.livetv.data.LiveTvSoftLaunch.Snapshot(ui.groups, ui.selectedGroupId, ui.defaultGroupId, ui.orderableGroupIds, shown),
                    )
                }
            }
        }
    }

    // After uiState above: an init block runs in the order it is written, and this one needs uiState.
    init { startSoftLaunch() }

    /** A channel that won't play: another channel by the same name, if there is one. */
    override fun onLiveFailure(channelKey: String, canTry: (LiveChannel) -> Boolean): Boolean = switchToBackup(channelKey, canTry)

    /** A replay that stopped: start it again from where it got to. */
    override fun onCatchupStalled(): Boolean {
        val s = _catchup.value
        val pos = catchupPositionMs()
        return if (s == null || pos == null) false else {
            val absolute = s.program.startMs + pos
            // Caught up with what the provider has (a replay is asked for up to just before the
            // moment it was started): nothing newer to ask for, so carry on live.
            if (s.recordingId == null && System.currentTimeMillis() - absolute < 60_000L) {
                backToLive(s.channel)
                return true
            }
            val at = programs.value[s.channel.key].orEmpty().firstOrNull { absolute >= it.startMs && absolute < it.stopMs } ?: s.program
            playCatchup(s.channel, at, absolute - at.startMs)
        }
    }

    init {
        // Gone to another group: Recently Watched shows its real order next time.
        viewModelScope.launch {
            session.currentGroupId.collect { if (it != ChannelGroup.RECENT) session.heldRecent.value = null }
        }
        // The player's settings, audio memory and catch-up notes are kept by [hooks] for the
        // whole app; this screen only answers backup switches and stalled replays while open.
        hooks.register(this)
        // Opening Live TV can outrun the application preload. Give the saved rows the
        // same head start on small boxes in either order. Empty installs refresh immediately.
        repository.ensureLoaded(updateCheckDelayMs = if (com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) 20_000 else 0)
        // Coming back to Live TV after hours in the background: anything due is updated now.
        repository.refreshIfStale()
        viewModelScope.launch {
            while (true) {
                // Nothing to keep up to date while a movie or episode plays in Nuvio's player.
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                _now.value = System.currentTimeMillis()
                if (guideIsPartial.value && com.nuvio.tv.livetv.data.PlaybackMemory.destination.value !=
                    com.nuvio.tv.livetv.data.PlaybackMemory.Destination.GUIDE) {
                    delay(30_000)
                    continue
                }
                // Keep the hours around now loaded from the guide database as time passes.
                if (com.nuvio.tv.livetv.data.BackgroundWork.liveHold.value || com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying.value) {
                    // A long full-screen session still needs the playing channel's now/next,
                    // without restarting all-channel browsing work alongside the video.
                    playback.playingChannel?.key?.let { repository.loadChannelsNow(listOf(it)) }
                    // Quick Channels, Up/Down browsing and the Multiview picker show what's on now
                    // on other channels too, and only now/next is kept for them: once the app has
                    // settled (not while the first channel starts), refill the pairs that ran out.
                    // Only channels whose show has ended are read, a few at a time.
                    if (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() > 60_000L) {
                        if (!guideIsPartial.value) repository.loadChannelsNow(uiState.value.channels.take(32).map { it.key })
                        repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                    }
                } else {
                    if (!guideIsPartial.value) repository.loadChannelsNow(uiState.value.channels.take(32).map { it.key })
                    repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                }
                delay(30_000)
            }
        }
        viewModelScope.launch {
            // Folded playlists in the group list stay folded between visits.
            if (!session.collapsedLoaded) {
                session.collapsedLoaded = true
                val saved = prefs.collapsedPlaylists()
                if (saved.isNotEmpty()) session.collapsedPlaylists.value = session.collapsedPlaylists.value + saved
            }
        }
        viewModelScope.launch {
            // Restore the remembered group once the user state is known.
            val remembered = prefs.userState.first()
            if (session.currentGroupId.value == null) {
                val s = prefs.currentSettings()
                session.currentGroupId.value = when (s.openGroup) {
                    OpenGroup.LAST -> remembered.lastGroupId
                    OpenGroup.FAVORITES -> ChannelGroup.FAVORITES
                    OpenGroup.DEFAULT -> null
                }
            }
        }
    }

    private fun sameForLists(a: LiveUserState, b: LiveUserState): Boolean = sameForLiveTvLists(a, b)

    // ------------------------------------------------------------ actions

    fun selectGroup(id: String) {
        session.currentGroupId.value = id
    }

    // ------------------------------------------------------------ sleep timer, quality

    /** Sleep timer: lives in the playback controller, so it works on every screen. */
    val sleepAtMs: StateFlow<Long?> = playback.sleepAtMs

    fun setSleepTimer(minutes: Int?) = playback.setSleepTimer(minutes)

    /** Remembers the picture quality a channel played at, for the guide's badges. */
    fun recordQuality(channelKey: String, height: Int) {
        val q = when {
            height >= 1800 -> "4K"
            height >= 1000 -> "FHD"
            height >= 700 -> "HD"
            height > 0 -> "SD"
            else -> return
        }
        if (userState.value.channelQuality[ChannelPlacement.baseKeyOf(channelKey)] == q) return
        viewModelScope.launch { prefs.setChannelQuality(channelKey, q) }
    }

    // ------------------------------------------------------------ reminders

    /** Sets or cancels "Remind me" for an upcoming show. */
    fun toggleReminder(channel: LiveChannel, program: EpgProgram) = viewModelScope.launch {
        // Reminders are kept on the original channel, whichever spot they were set from.
        val base = ChannelPlacement.baseKeyOf(channel.key)
        val exists = userState.value.reminders.any { it.channelKey == base && it.startMs == program.startMs }
        if (exists) prefs.removeReminder(base, program.startMs)
        else prefs.addReminder(com.nuvio.tv.livetv.model.Reminder(base, channel.name, program.title, program.startMs))
    }

    // ------------------------------------------------------------ parental controls

    fun parentalEnabled(): Boolean = com.nuvio.tv.livetv.parental.ParentalControls.enabled(settings.value)

    /** Opens a locked group with the PIN; false if the PIN is wrong. */
    fun unlockGroup(group: ChannelGroup, pin: String): Boolean =
        com.nuvio.tv.livetv.parental.ParentalControls.unlock(group.id, pin, settings.value)

    fun isGroupLockSet(groupId: String) = groupId in userState.value.lockedGroups

    fun setGroupLocked(groupId: String, locked: Boolean) = viewModelScope.launch {
        prefs.setGroupLocked(groupId, locked)
        // The channel on screen stops when its group becomes locked.
        val playing = playback.playingChannel
        if (locked && playing != null && lockStopsPlaying(playing, groupId, settings.value)) playback.stop()
    }

    fun isGroupFavorite(groupId: String) = groupId in userState.value.favoriteGroups

    /** Stars a group so it's listed first (or takes the star off). */
    fun setGroupFavorite(groupId: String, favorite: Boolean) = viewModelScope.launch { prefs.setGroupFavorite(groupId, favorite) }

    fun checkPin(pin: String) = com.nuvio.tv.livetv.parental.ParentalControls.checkPin(pin, settings.value)

    /** The group the guide was showing before a search, for Back from the results. */
    private var searchReturnGroup: String? = null

    fun setSearchQuery(q: String) {
        val previous = session.currentGroupId.value
        if (previous != null && previous != ChannelGroup.SEARCH) searchReturnGroup = previous
        searchShowsJob?.cancel()
        searchShowKeys.value = emptySet()
        // Also the channels showing a show by that name (now or in the next day), like the full search.
        val words = q.trim()
        searchShowsPending.value = words.length >= 2
        searchQuery.value = q
        session.currentGroupId.value = ChannelGroup.SEARCH
        if (words.length >= 2) searchShowsJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                val keys = uiState.value.allVisibleChannels.map { it.key }
                val found = searchUpcomingGuide(words, keys, System.currentTimeMillis(), GUIDE_SEARCH_SHOWS_AHEAD_MS)
                if (searchQuery.value.trim() == words) searchShowKeys.value = found.keys
            } finally {
                // Results first, then "done", so "no matches" never shows before the shows are in.
                if (searchQuery.value.trim() == words) searchShowsPending.value = false
            }
        }
    }

    /** Back from search results: the group you were in before searching (or the first group). */
    fun leaveSearch() {
        searchShowsJob?.cancel()
        searchShowKeys.value = emptySet()
        searchShowsPending.value = false
        searchQuery.value = ""
        val back = searchReturnGroup?.takeIf { id -> uiState.value.groups.any { it.id == id } }
        session.currentGroupId.value = back ?: uiState.value.defaultGroupId
        searchReturnGroup = null
    }

    /**
     * Switches from a channel that won't play to another copy of it (a different group or
     * playlist: "US: ESPN HD" / "ESPN Backup"), its own country and other playlists first. Each one is tried
     * once; when none are left it stops and the channel shows its error as before.
     */
    private fun switchToBackup(failedKey: String, canTry: (LiveChannel) -> Boolean): Boolean {
        if (!settings.value.autoBackupChannel) return false
        val failed = playback.playingChannel?.takeIf { it.key == failedKey }
            ?: channelByKey(failedKey) ?: return false
        val pick = copiesOf(failed, automatic = true).firstOrNull { it.key != failedKey && canTry(it) } ?: return false
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Channel ${failed.name} won't play: switched to ${pick.name} (${pick.group})")
        com.nuvio.tv.livetv.record.LiveTvNotice.show(string(R.string.iptv_guide_backup_switched, failed.name, pick.name, pick.group))
        previewBackup(pick, failed, ask = false)
        return true
    }

    /**
     * The bar's backup button: [ch] first, then every other copy of it (see [ChannelFamilies]):
     * its own country first. Hidden channels and groups are included; locked groups and
     * playlists this profile doesn't show are not.
     * Empty when there are no others.
     */
    fun backupsFor(ch: LiveChannel): List<LiveChannel> {
        val others = copiesOf(ch, automatic = false)
        return if (others.isEmpty()) emptyList() else listOf(ch) + others
    }

    private fun copiesOf(ch: LiveChannel, automatic: Boolean): List<LiveChannel> {
        val key = ChannelPlacement.baseKeyOf(ch.key)
        val stations = uiState.value.stations
        val families = stations?.families ?: hooks.channelFamilies() ?: return emptyList()
        val ranking = com.nuvio.tv.livetv.model.BackupOrder.ranking(settings.value)
        val order: (List<LiveChannel>) -> List<LiveChannel> = { list ->
            when {
                // With grouping on, the order the guide already ranked them in.
                stations != null -> {
                    val position = stations.backups(key).orEmpty().withIndex().associate { it.value.key to it.index }
                    list.sortedBy { position[it.key] }
                }
                ranking != null -> ranking.sortedChannels(list)
                else -> list.sortedBy { if (it.sourceId != ch.sourceId) 0 else 1 }
            }
        }
        val copies = if (automatic) families.automatic(key, order) else families.backups(key, order)
        return copies.filter(::guideBackupLanguage)
            .mapNotNull { channelByKey(it.key) ?: if (stations == null) hooks.shown(it) else null }
            .filter(::canOfferAsBackup)
    }

    /** Each copy's country code ("" unknown), for the headings of the Backups lists. */
    fun copyCountries(copies: List<LiveChannel>): Map<String, String> {
        val families = uiState.value.stations?.families ?: hooks.channelFamilies() ?: return emptyMap()
        return copies.associate { it.key to families.country(ChannelPlacement.baseKeyOf(it.key)) }
    }

    private fun guideBackupLanguage(ch: LiveChannel): Boolean {
        return guideFilters.value.matchesLanguage(ch.name, ch.group, ch.guideLanguage)
    }

    /** Backup lists: false for channels in a locked group or a playlist this profile doesn't show (as in [backupsFor]). */
    fun canOfferAsBackup(ch: LiveChannel): Boolean =
        !userState.value.hidesPlaylistOf(ch) && !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, settings.value, userState.value.lockedGroups)

    internal val automaticStationChecks = sportsRepository.settings.map { it.autoCheckChannels }.distinctUntilChanged()

    private var guideProbe: com.nuvio.tv.livetv.sports.SportsProbeHost? = null
    private var guideProbeOwner: Any? = null

    internal suspend fun watchStationFeeds(key: String, feeds: List<LiveChannel>, onResults: (Map<String, com.nuvio.tv.livetv.sports.probe.SportsProbeResult>) -> Unit) {
        if (feeds.size < 2) return
        val probe = guideProbe ?: guideProbeProvider.get().bindGuide(viewModelScope) { id ->
            channelStore.displayedChannel(id)
        }.also { guideProbe = it }
        val owner = Any()
        guideProbeOwner = owner
        probe.open(key, feeds, automatic = true)
        try {
            probe.results.collect { onResults(it) }
        } finally {
            if (guideProbeOwner === owner) {
                guideProbeOwner = null
                probe.close(key)
            }
        }
    }

    /** Wait for the probe to give up the provider connection before opening the exact feed. */
    internal suspend fun prepareStationFeed(stationKey: String, key: String): LiveChannel? {
        val feed = uiState.value.alternatives(stationKey).firstOrNull { it.key == key } ?: return null
        val probe = guideProbe
        val allowed = probe?.playbackGuard(feed)
        probe?.stopAndJoin()
        if (!settings.value.groupDuplicateChannels || allowed?.invoke() == false || !canOfferAsBackup(feed)) return null
        return feed.takeIf { it in uiState.value.alternatives(stationKey) }
    }

    fun previewGuideChannel(channel: LiveChannel, startFullscreen: Boolean = false) {
        val feeds = uiState.value.alternatives(channel.key)
        val picked = guideProbe?.checkedGuideFeed(channel, feeds) ?: channel
        if (picked.key == channel.key) preview(channel, startFullscreen = startFullscreen)
        else previewBackup(picked, channel, startFullscreen)
    }

    private val _leavePaused = MutableStateFlow<(() -> Unit)?>(null)
    /** Another channel was picked while live TV is paused or behind live: what to do once you agree to lose your place. */
    val leavePaused: StateFlow<(() -> Unit)?> = _leavePaused

    /** The Live TV page is up, so the question above can be shown. */
    var canAskToLeave = false
    private var leaving = false

    /**
     * Asks before [go] changes channel, when that would lose your place in paused live TV. False
     * when there's nothing to ask (at live, or [key] is the channel already on): carry on.
     */
    fun askToLeavePaused(key: String, go: () -> Unit): Boolean {
        if (!canAskToLeave || leaving || playback.playingChannel?.key == key || !playback.losesPausedSpot()) return false
        _leavePaused.value = go
        return true
    }

    /** The answer: change channel ([leave]), or keep watching where you are. */
    fun answerLeavePaused(leave: Boolean) {
        val go = _leavePaused.value ?: return
        _leavePaused.value = null
        if (!leave) return
        leaving = true
        try { go() } finally { leaving = false }
    }

    /**
     * [watchedIn] is the group used for a selection outside the guide, such as Quick Channels.
     * [ask]: false when the app itself changes channel, which never waits for an answer.
     */
    fun preview(channel: LiveChannel, watchedIn: String? = null, startFullscreen: Boolean = false, ask: Boolean = true) {
        if (ask && askToLeavePaused(channel.key) { preview(channel, watchedIn, startFullscreen) }) return
        startPreview(channel, watchedIn, startFullscreen, null)
    }

    /** Keep the guide position separate from the actual feed used for playback and history. */
    internal fun previewBackup(channel: LiveChannel, station: LiveChannel? = playback.playingChannel, startFullscreen: Boolean = false, ask: Boolean = true) {
        if (ask && askToLeavePaused(channel.key) { previewBackup(channel, station, startFullscreen) }) return
        val origin = station?.let {
            uiState.value.backupReturnFor(activeProfileId.value, it.key, channel.key, session.backupReturn)
        }
        startPreview(channel, null, startFullscreen, origin)
    }

    internal fun backupReturn(key: String?, ui: LiveTvUiState = uiState.value): BackupGuideReturn? =
        session.backupReturn?.validFor(activeProfileId.value, key, ui)

    private fun startPreview(channel: LiveChannel, watchedIn: String?, startFullscreen: Boolean, origin: BackupGuideReturn?) {
        _leavePaused.value = null
        // A backup takes the place of the channel it stands in for: that one isn't "the channel before".
        val replaced = uiState.value.replacedByBackup(playback.playingChannel?.key, origin, session.backupReturn)
        session.backupReturn = origin
        cancelWaitingReplay()
        guideProbe?.stop()
        _catchup.value = null
        // Another channel from a provider that's recording: the recording holds a connection.
        recorder.recordings.value.firstOrNull {
            it.isRecording && ChannelPlacement.baseKeyOf(it.channelKey) != ChannelPlacement.baseKeyOf(channel.key) &&
                repository.channels.value.firstOrNull { c -> c.key == ChannelPlacement.baseKeyOf(it.channelKey) }?.sourceId == channel.sourceId
        }?.let { rec ->
            if (playback.playingChannel?.key != channel.key) {
                com.nuvio.tv.livetv.record.LiveTvNotice.showOnce(
                    "rec-connection:${rec.id}",
                    string(R.string.iptv_guide_recording_connection, rec.title)
                )
            }
        }
        playback.play(channel, startFullscreen = startFullscreen)
        // Remember the group you watched in, so Live TV reopens there (Favorites and your own
        // groups included). Only a group you were really looking at is saved: starting straight
        // in full screen, or playing from Sports / the Calendar / a launcher row, no longer
        // replaces it with the channel's own group or the default one.
        val shown = (watchedIn ?: session.currentGroupId.value)?.takeIf { it != ChannelGroup.SEARCH }
        viewModelScope.launch {
            val addToRecent = !isAdultChannel(channel)
            // Played from Recently Watched: keep the list as it is on screen (the change is still saved).
            if (addToRecent && shown == ChannelGroup.RECENT && session.heldRecent.value == null) {
                session.heldRecent.value = prefs.userState.first().recent
            }
            prefs.recordWatched(channel.key, addToRecent = addToRecent, backupOf = replaced)
            val user = prefs.userState.first()
            if (origin != null) {
                if (origin.profile == activeProfileId.value) prefs.setLastGroup(origin.group)
            } else if (shown != null) {
                if (channelInGroup(channel, shown, user)) {
                    prefs.setLastGroup(shown)
                    // Recently Watched brings you back to this group later (not to Recently
                    // Watched itself, which would replace the group it really lives in).
                    if (addToRecent && shown != ChannelGroup.RECENT) prefs.setRecentGroup(channel.key, shown)
                }
            } else if (user.lastGroupId == null) {
                prefs.setLastGroup(uiState.value.selectedGroupId)
            }
        }
    }

    /** Adult channels never show in Recently watched (by their name or their group's name). */
    fun isAdultChannel(ch: LiveChannel): Boolean =
        com.nuvio.tv.livetv.parental.ParentalControls.isAdult(ch.group) ||
            com.nuvio.tv.livetv.parental.ParentalControls.isAdult(ch.name)

    /**
     * The info panel's Recent row: channels watched before [currentKey], most recent first.
     * Never adult channels or ones in a group that's locked right now.
     */
    fun recentForPanel(currentKey: String?, limit: Int = 20): List<LiveChannel> {
        val user = userState.value
        val s = settings.value
        return user.recent.asSequence()
            .filter { it != currentKey }
            .mapNotNull { channelByKey(it) }
            .filter { ch ->
                shownInPanel(ch, user) && !isAdultChannel(ch) &&
                    !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, s, user.lockedGroups)
            }
            .take(limit)
            .toList()
    }

    fun clearRecent() {
        session.heldRecent.value = null
        viewModelScope.launch { prefs.clearRecent() }
    }

    /** One channel out of Recently Watched (it goes from the list on screen straight away). */
    fun removeFromRecent(key: String) {
        session.heldRecent.update { held -> held?.filter { it != key } }
        viewModelScope.launch { prefs.removeRecent(key) }
    }

    /** Remember the group being browsed independently of the last channel watched. */
    internal fun leaveLiveTv(profile: Int) {
        session.heldRecent.value = null
        session.browseReturn = session.currentGroupId.value?.takeIf { profile == activeProfileId.value }?.let {
            GuideBrowseReturn(profile, it, playbackState.value.channelKey)
        }
    }

    /**
     * The channels in one of the Channel Row's lists (under the full play bar): recently watched
     * (never the channel playing), your favorites (in your favorites order), or one of your
     * playlist or own groups (in the guide's order). Locked groups' channels are never listed.
     */
    fun rowListChannels(listId: String, currentKey: String?): List<LiveChannel> {
        val user = userState.value
        val s = settings.value
        return when (listId) {
            com.nuvio.tv.livetv.model.PanelRowLists.RECENT -> recentForPanel(currentKey)
            com.nuvio.tv.livetv.model.PanelRowLists.FAVORITES -> user.favorites.asSequence()
                .mapNotNull { channelByKey(it) }
                .filter { ch ->
                    shownInPanel(ch, user) &&
                        !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(ch.groupId, ch.group, s, user.lockedGroups) &&
                        ChannelPlacement.groupOf(ch.key)?.let { it !in user.lockedGroups } != false
                }
                .take(ROW_LIST_MAX)
                .toList()
            else -> buildUi(displayChannels.value, user, s, listId, "", true, exactGroup = true, context = recorder.appContext)
                .channels.distinctBy { it.key }.take(ROW_LIST_MAX)
        }
    }

    /** Every channel in the current group, hidden ones included, for Manage visibility. */
    fun channelsWithHidden(): List<LiveChannel> {
        val user = userState.value.copy(hiddenChannels = emptySet())
        return buildUi(
            displayChannels.value, user, settings.value,
            session.currentGroupId.value ?: uiState.value.selectedGroupId, "", true,
            context = recorder.appContext
        ).channels
    }

    /** Every group you can hide (not Favorites, Recently watched or All), hidden ones included. */
    fun groupsWithHidden(): List<ChannelGroup> {
        val user = userState.value.copy(hiddenGroups = emptySet())
        return buildUi(displayChannels.value, user, settings.value, uiState.value.selectedGroupId, "", true, context = recorder.appContext)
            .groups.filter { !it.special && !it.id.startsWith(ChannelGroup.CUSTOM_PREFIX) }
    }

    suspend fun saveGroupVisibility(inList: List<ChannelGroup>, hidden: Set<String>) {
        val ids = inList.map { it.id }.toSet()
        prefs.updateHiddenGroups(show = ids - hidden, hide = hidden intersect ids)
    }

    /** [saveGroupVisibility] for a menu that closes as it saves: the save outlives the menu. */
    fun applyGroupVisibility(inList: List<ChannelGroup>, hidden: Set<String>) =
        viewModelScope.launch { saveGroupVisibility(inList, hidden) }

    /** Saves Manage visibility: [hidden] is the full set of hidden keys among [inList]. */
    fun saveVisibility(inList: List<LiveChannel>, hidden: Set<String>) = viewModelScope.launch {
        val keys = inList.map { it.key }.toSet()
        prefs.updateHiddenChannels(show = keys - hidden, hide = hidden intersect keys)
    }

    fun updateSettings(transform: (LiveTvSettings) -> LiveTvSettings) {
        viewModelScope.launch { prefs.updateSettings(transform) }
    }

    /** Playlists as they are now, for naming groups in the gear panel's Quick Channels page. */
    private val playlistList: StateFlow<List<com.nuvio.tv.livetv.model.PlaylistSource>> = prefs.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every group that can go in Quick Channels (the same list Settings shows). */
    fun rowGroupOptions(): List<RowGroupOption> =
        buildRowGroupOptions(userState.value, playlistList.value, repository.channels.value,
            string(R.string.iptv_settings_support_playlist_fallback))

    fun requestGroupsOnReturn() {
        session.openGroupsOnReturn = true
    }

    fun consumeGroupsOnReturn(): Boolean =
        session.openGroupsOnReturn.also { session.openGroupsOnReturn = false }

    /** Whether the guide is being shown again after full screen (without using it up). */
    fun isReturningFromFullscreen(): Boolean = session.returningFromFullscreen

    /**
     * The group to show [channel] in when Live TV opens or you come back to it: the group you
     * watched it in (a custom group, Favorites…) if it's still there, otherwise the group on
     * screen, otherwise its own playlist group.
     */
    suspend fun groupToShow(channel: LiveChannel, fromMenu: Boolean = false): String? {
        val profile = activeProfileId.value
        val requested = session.currentGroupId.value
        val ui = awaitGroups() ?: uiState.value
        if (fromMenu) {
            // Do not let a late preview lookup replace a newer choice made while the guide loaded.
            if (profile != activeProfileId.value || requested != session.currentGroupId.value) return null
            if (session.browseReturn?.keepsGroup(profile, requested, channel.key, settings.value.openGroup, ui.groups) == true) return null
        }
        backupReturn(channel.key, ui)?.let { return it.group }
        // A channel started from a Sports match card: its own category (the playlist group it belongs to), with it
        // selected. It used to land on All channels: the last group (often All channels, which holds every channel) or
        // groupFor(), which answers All channels whenever that group is shown.
        if (com.nuvio.tv.livetv.sports.SportsLaunch.pickedGame(channel.key) != null) {
            ui.groups.firstOrNull { it.id == channel.groupId && !it.special && !it.locked }?.let { return it.id }
        }
        val user = prefs.userState.first()
        val last = user.lastGroupId
        if (last != null && ui.groups.any { it.id == last } && channelInGroup(channel, last, user)) return last
        if (ui.channels.any { it.key == ui.rowKey(channel.key) }) return null // already showing
        return ui.groupFor(channel)
    }

    fun markFullscreenOpened() {
        session.returningFromFullscreen = true
    }

    /** True once, right after coming back from full screen. */
    fun consumeReturningFromFullscreen(): Boolean =
        session.returningFromFullscreen.also { session.returningFromFullscreen = false }

    /**
     * The group Live TV opens on when "Open on" isn't Last group: Favorites when that's chosen,
     * shown and has channels, otherwise the default group (never an empty list).
     */
    fun openingGroupId(ui: LiveTvUiState): String =
        if (settings.value.openGroup == OpenGroup.FAVORITES &&
            ui.groups.any { it.id == ChannelGroup.FAVORITES && it.count > 0 }
        ) ChannelGroup.FAVORITES else ui.defaultGroupId

    /** Whether "Open Live TV On" is Last group, once the saved settings have been read. */
    suspend fun opensOnLastGroup(): Boolean {
        val saved = prefs.currentSettings().openGroup
        // [openingGroupId] reads the settings held here, which can be a moment behind the saved ones.
        withTimeoutOrNull(2_000) { settings.first { it.openGroup == saved } }
        return saved == OpenGroup.LAST
    }

    /**
     * The group to open Live TV on with "Open Live TV On" set to Favorites or Default group, once the groups are in.
     * Null when they never came, or another group was picked while they loaded (that choice stays).
     */
    suspend fun openingGroup(): String? {
        val profile = activeProfileId.value
        val requested = session.currentGroupId.value
        // The built-in groups are listed before any channel has loaded, all at 0: Favorites isn't empty then, just not in yet.
        val ui = withTimeoutOrNull(10_000) { uiState.first { state -> state.groups.any { it.count > 0 } } } ?: return null
        if (profile != activeProfileId.value) return null
        val current = session.currentGroupId.value
        // Right after the app starts, Favorites is filled in here by the restore above: not a choice someone made.
        val restored = requested == null && current == ChannelGroup.FAVORITES
        if (current != requested && !restored) return null
        return openingGroupId(ui)
    }

    /** The group list, once it has loaded (for opening Live TV on the groups). */
    suspend fun awaitGroups(): LiveTvUiState? =
        withTimeoutOrNull(10_000) { uiState.first { it.groups.size > 1 } }

    /** The catch-up program playing, and where in it the current stream starts. */
    data class CatchupSession(
        val channel: LiveChannel,
        val program: EpgProgram,
        val baseOffsetMs: Long,
        /** A recording from Recordings playing as its own show (the "program" is the recording). */
        val recordingId: String? = null,
        /** That recording's poster as Recordings showed it (null: looked up here). */
        val recordingPoster: String? = null
    )

    /**
     * Plays a recording (picked in Recordings or the Calendar) full screen in this player, with
     * the catch-up seek bar; from where you left off unless [fromStart]. False if it can't
     * (gone, or nothing saved).
     */
    /** A recording that's under way but hasn't saved its first piece yet (nothing to play so far). */
    fun recordingStillStarting(recordingId: String): Boolean {
        val rec = recorder.recordings.value.firstOrNull { it.id == recordingId } ?: return false
        return rec.status == com.nuvio.tv.livetv.record.RecordingStatus.RECORDING && !recorder.playlistFile(rec).isFile
    }

    fun playRecording(recordingId: String, fromStart: Boolean, poster: String? = null): Boolean {
        val rec = recorder.openRecordings.value.firstOrNull { it.id == recordingId } ?: return false
        val file = recorder.playlistFile(rec)
        if (!file.isFile) return false
        cancelWaitingReplay()
        val ctx = recorder.appContext
        val cid = com.nuvio.tv.livetv.record.RecordingResume.contentIdFor(rec.id)
        val resume = if (fromStart) 0L else com.nuvio.tv.livetv.record.RecordingResume.load(ctx, cid)?.first ?: 0L
        // Its own channel when it's still in a playlist (logo, name); else one made from what the
        // recording kept, which is only shown, never tuned to.
        val channel = channelByKey(rec.channelKey) ?: LiveChannel(
            key = rec.channelKey, sourceId = "", sourceName = "", name = rec.channelName, tvgId = null, tvgName = null,
            logo = rec.channelLogo, groupId = "", group = "", number = 0, url = ""
        )
        // The seek bar spans the recording itself; its times read as when it was recorded.
        val base = if (rec.fromCatchup && rec.programStartMs > 0) rec.programStartMs else rec.startedAtMs
        val lengthMs = (rec.durationSec * 1000).toLong().takeIf { it > 0 }
            ?: (rec.programStopMs - rec.programStartMs).coerceAtLeast(60_000L)
        val program = EpgProgram(
            startMs = base, stopMs = base + lengthMs, title = rec.title,
            description = rec.description, episode = rec.episode
        )
        _catchup.value = CatchupSession(channel, program, 0L, recordingId = rec.id, recordingPoster = poster)
        _recordingEnded.value = null
        recordingSavedAt = 0L
        playback.playSavedRecording(channel, file, rec.title, rec.id, resume)
        return true
    }

    /** Leaving a recording played here: keep where you got to (Recordings shows it, Resume uses it), then stop. */
    fun stopRecordingPlayback() {
        val s = _catchup.value
        if (s?.recordingId != null && _recordingEnded.value == null) saveRecordingSpot(s)
        _recordingEnded.value = null
        _catchup.value = null
        playback.stop()
    }

    private var recordingSavedAt = 0L

    /** The next episode in a recording's folder, offered when the recording ends. */
    data class RecordingUpNext(val recordingId: String, val title: String, val episode: String)
    /** A recording played to its end: what comes next in its folder (null: none, so it closes). */
    data class RecordingEnd(val recordingId: String, val next: RecordingUpNext?)

    private val _recordingEnded = MutableStateFlow<RecordingEnd?>(null)
    val recordingEnded: StateFlow<RecordingEnd?> = _recordingEnded

    /** The episode after [recordingId] in its show's folder (Recordings' order), or null. */
    private fun nextInFolder(recordingId: String): RecordingUpNext? {
        val done = recorder.openRecordings.value.filter { !it.isRecording }
        val show = com.nuvio.tv.livetv.record.groupRecorded(done)
            .filterIsInstance<com.nuvio.tv.livetv.record.RecordedShow>()
            .firstOrNull { sh -> sh.episodes.any { it.id == recordingId } } ?: return null
        val i = show.episodes.indexOfFirst { it.id == recordingId }
        val next = show.episodes.getOrNull(i + 1) ?: return null
        if (!recorder.playlistFile(next).isFile) return null
        return RecordingUpNext(next.id, next.title, com.nuvio.tv.livetv.record.episodeLabel(recorder.appContext, next))
    }

    /** Plays the episode offered at the end. False if it can't be played. */
    fun playNextRecording(): Boolean {
        val next = _recordingEnded.value?.next ?: return false
        return playRecording(next.recordingId, fromStart = false)
    }

    private fun saveRecordingSpot(s: CatchupSession) {
        val id = s.recordingId ?: return
        if (playback.savedRecordingId != id) return
        val p = playback.player ?: return
        val dur = p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: (s.program.stopMs - s.program.startMs)
        com.nuvio.tv.livetv.record.RecordingResume.save(
            recorder.appContext, com.nuvio.tv.livetv.record.RecordingResume.contentIdFor(id), p.currentPosition.coerceAtLeast(0), dur
        )
    }

    private val _catchup = MutableStateFlow<CatchupSession?>(null)
    val catchup: StateFlow<CatchupSession?> = _catchup
    init {
        viewModelScope.launch {
            _catchup.map { it?.takeIf { session -> session.recordingId == null }?.channel?.key }
                .distinctUntilChanged().collect { if (it == null) repository.releaseCatchupViewport() }
        }
    }

    /** A past show waiting for the server's time zone before it can start (see [playCatchup]). */
    private var waitingReplay: kotlinx.coroutines.Job? = null
    val replayWaiting: Boolean get() = waitingReplay?.isActive == true

    /** Something else was picked, or the player was left, before the past show could start. */
    fun cancelWaitingReplay() {
        waitingReplay?.cancel()
        waitingReplay = null
    }

    /** Plays [program] from the archive, starting [offsetMs] into it. */
    fun playCatchup(channel: LiveChannel, program: EpgProgram, offsetMs: Long = 0L, ask: Boolean = true): Boolean {
        if (program.channelNameSchedule != null) return false
        val catchup = channel.catchup ?: return false
        val now = System.currentTimeMillis()
        if (!CatchupUrlBuilder.isAvailable(catchup, program.startMs, now)) return false
        if (ask && askToLeavePaused(channel.key) { playCatchup(channel, program, offsetMs) }) return true
        cancelWaitingReplay()
        channel.stalkerRef?.let { live ->
            // Portal archive identifiers refer to whole programmes, not Xtream timestamps.
            val programmeId = program.providerProgramId?.takeIf { it.isNotBlank() } ?: return false
            if (program.providerSourceIdentity != live.sourceIdentity) return false
            val archive = live.copy(kind = com.nuvio.stalker.StalkerContentKind.ARCHIVE,
                command = "", programId = programmeId)
            playback.play(channel, catchupTitle = program.title, catchupStartMs = program.startMs,
                catchupLeadMs = offsetMs.coerceAtLeast(0L), stalkerStream = archive)
            _catchup.value = CatchupSession(channel, program, 0L)
            repository.ensureCatchupRange(channel.key, program.startMs + offsetMs - settings.value.epgOffsetMinutes * 60_000L)
            return true
        }
        // The time zone picked for this playlist, else the server's. Not known yet (M3U from an
        // Xtream server, or a login whose server didn't say): learn it first (a few seconds at
        // most), then play, so the replay starts at the right time. Once found it's saved with
        // the playlist; until then it's asked again on later replays.
        val knownZone = playlistZones.value[channel.sourceId]
        if (!knownZone.isNullOrBlank()) {
            // A zone worked out from the server's clock or guide is checked again now and then
            // in the background (clock changes); never one picked in settings.
            if (playlistPickedZones.value[channel.sourceId].isNullOrBlank()) repository.recheckServerZone(channel)
            return startCatchup(channel, catchup, program, offsetMs, knownZone)
        }
        if (Regex("""/(?:live/)?[^/]+/[^/]+/\d+(\.[a-z0-9]+)?(\?.*)?$""", RegexOption.IGNORE_CASE).containsMatchIn(channel.url)) {
            val playingBefore = playback.playingChannel?.key
            waitingReplay = viewModelScope.launch {
                val tz = kotlinx.coroutines.withTimeoutOrNull(ZONE_WAIT_MS) { repository.learnServerZone(channel) }
                // Another channel was started meanwhile (from Sports, say), or playback was stopped: that wins.
                if (playback.playingChannel?.key != playingBefore) return@launch
                startCatchup(channel, catchup, program, offsetMs, tz ?: playlistZones.value[channel.sourceId]?.takeIf { it.isNotBlank() })
            }
            return true
        }
        return startCatchup(channel, catchup, program, offsetMs, playlistZones.value[channel.sourceId])
    }

    private fun startCatchup(
        channel: LiveChannel,
        catchup: com.nuvio.tv.livetv.model.CatchupInfo,
        program: EpgProgram,
        offsetMs: Long,
        zone: String?
    ): Boolean {
        val now = System.currentTimeMillis()
        // The guide's time shift is taken back off (the archive goes by the guide's own times),
        // then the playlist's catch-up time shift added, for providers whose archive is on
        // another clock. (The old one-for-everything values are 0 once moved onto each source.)
        val shift = repository.guideShiftMs(channel, userState.value.epgOverrides) +
            settings.value.epgOffsetMinutes * 60_000L - settings.value.catchupShiftMinutes * 60_000L -
            (playlistCatchupShifts.value[channel.sourceId] ?: 0) * 60_000L
        val start = program.startMs + offsetMs.coerceAtLeast(0)
        // Ask for more than the show itself: up to 3 hours past its end (but not past what has
        // aired). Shows that run over keep playing, and the next show follows on seamlessly.
        val windowStop = maxOf(program.stopMs, minOf(now - 30_000, program.stopMs + CONTINUE_MS))
        val url = CatchupUrlBuilder.build(
            channel.url, catchup, start - shift, windowStop - shift, now,
            preferHls = catchupPrefersHls(channel.sourceId, now),
            serverTimezone = zone
        ) ?: return false
        if (zone.isNullOrBlank()) warnZoneUnknown(channel.sourceId, url)
        // Xtream links only name whole minutes, so the replay begins up to a minute before the
        // point asked for. The player skips that bit once the replay is in, and the seek bar goes
        // by where the replay really begins (before, a 30 s skip could land 20 s further back
        // while the bar said it had gone forward).
        val correctionMs = (catchup.correctionHours * 3_600_000).toLong()
        val lead = if (CatchupUrlBuilder.wholeMinutes(url)) Math.floorMod(start - shift + correctionMs, 60_000L) else 0L
        val from = start - lead
        // The kind of link that worked last time on this provider goes first, so a skip doesn't
        // wait on links the provider never answers (each one that sends nothing costs 15 s).
        val links = CatchupUrlBuilder.preferForm(
            url,
            CatchupUrlBuilder.alternatives(
                url, zone,
                showMinutes = (program.stopMs - from) / 60_000,
                airedMinutes = if (now < program.stopMs) (now - from) / 60_000 else null
            ),
            // A remembered plain TS link never goes ahead of HLS when HLS is wanted: that kept
            // providers on (often much slower) TS for good after one failed HLS replay.
            catchupForms[channel.sourceId]?.takeUnless {
                it.startsWith("ts") && url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
            }
        )
        playback.play(
            channel, overrideUrl = links.first(), catchupTitle = program.title,
            fallbacks = links.drop(1),
            catchupStartMs = start,
            catchupLeadMs = lead,
            catchupPrimaryUrl = url,
            // Only checked against the stream's own clock when no time shift is set (a shift
            // makes the stream's clock differ from the guide on purpose).
            catchupExpectWallMs = if (shift == 0L && correctionMs == 0L) from else null
        )
        _catchup.value = CatchupSession(channel, program, offsetMs.coerceAtLeast(0) - lead)
        repository.ensureCatchupRange(channel.key, start - settings.value.epgOffsetMinutes * 60_000L)
        return true
    }

    /**
     * The server's time zone couldn't be found, so catch-up times are written in the TV's own
     * zone and can land on a show hours away: says once per playlist (per app run) where to set it.
     */
    private fun warnZoneUnknown(sourceId: String?, url: String) {
        if (sourceId == null || CatchupUrlBuilder.askedStamp(url) == null) return
        if (!zoneWarned.add(sourceId)) return
        viewModelScope.launch {
            val name = prefs.currentPlaylists().firstOrNull { it.id == sourceId }?.name ?: return@launch
            com.nuvio.tv.livetv.record.LiveTvNotice.show(string(R.string.iptv_guide_zone_unknown, name))
        }
    }

    /** Playlist id -> the kind of catch-up link that last worked there (this session only, shared by every screen). */
    private val catchupForms: java.util.concurrent.ConcurrentHashMap<String, String> get() = hooks.catchupForms

    /**
     * Whether catch-up on this playlist asks for HLS first: its picked catch-up format, else (Automatic)
     * the "Prefer HLS" setting unless HLS failed there in the last day.
     */
    private fun catchupPrefersHls(sourceId: String?, now: Long): Boolean = when (playlistCatchupFormat.value[sourceId]) {
        "hls" -> true
        "ts" -> false
        else -> settings.value.catchupPreferHls && now - (playlistNoHls.value[sourceId] ?: 0L) > HLS_RETRY_MS
    }

    /** Playlist id -> the catch-up format picked in its settings ("" = Automatic). */
    private val playlistCatchupFormat: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupFormat } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> when HLS catch-up last failed there (see [PlaylistSource.catchupNoHlsSince]). */
    private val playlistNoHls: StateFlow<Map<String, Long>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupNoHlsSince } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> its catch-up time shift, in minutes. */
    private val playlistCatchupShifts: StateFlow<Map<String, Int>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupShiftMinutes } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the time zone catch-up links are written in (picked in settings, else the server's). */
    private val playlistZones: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupZone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the catch-up time zone picked in its settings ("" = Automatic). */
    private val playlistPickedZones: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupTimezone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * Catch-up carries on into the next show: when playback passes the end of the show it
     * started on, the title, info and seek bar move to the next show; if the replay window
     * ends, a new one starts from that point.
     */
    fun followCatchup() {
        val s = _catchup.value ?: return
        if (s.recordingId != null) {
            // A recording: no provider. Its spot is kept every few seconds; at its end it's marked
            // watched and the next episode in its folder is offered (or it closes).
            val p = playback.player
            if (_recordingEnded.value == null && playback.savedRecordingId == s.recordingId &&
                p?.playbackState == androidx.media3.common.Player.STATE_ENDED
            ) {
                com.nuvio.tv.livetv.record.RecordingResume.markWatched(recorder.appContext, s.recordingId)
                _recordingEnded.value = RecordingEnd(s.recordingId, nextInFolder(s.recordingId))
                return
            }
            // Still being recorded: the seek bar's length grows with it (it was fixed at the
            // length when opened, so you couldn't seek past that point).
            recorder.recordings.value.firstOrNull { it.id == s.recordingId }?.let { rec ->
                val known = p?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
                val saved = maxOf((rec.durationSec * 1000).toLong(), known)
                if (saved > s.program.stopMs - s.program.startMs + 2_000) {
                    _catchup.value = s.copy(program = s.program.copy(stopMs = s.program.startMs + saved))
                }
            }
            val now = System.currentTimeMillis()
            if (now - recordingSavedAt > 5_000) { recordingSavedAt = now; saveRecordingSpot(s) }
            return
        }
        val pos = catchupPositionMs() ?: return
        val absolute = s.program.startMs + pos
        repository.ensureCatchupRange(s.channel.key, absolute - settings.value.epgOffsetMinutes * 60_000L)
        val list = programs.value[s.channel.key].orEmpty()
        val p = playback.player
        if (p?.playbackState == androidx.media3.common.Player.STATE_ENDED) {
            // The window we asked for ran out: start a new one right where we are.
            val at = list.firstOrNull { absolute >= it.startMs && absolute < it.stopMs } ?: return
            if (absolute < System.currentTimeMillis() - 60_000) playCatchup(s.channel, at, absolute - at.startMs)
            return
        }
        if (absolute < s.program.stopMs) return
        val next = list.firstOrNull { absolute >= it.startMs && absolute < it.stopMs }
            ?: list.firstOrNull { it.startMs >= s.program.stopMs }
            ?: return
        if (next.startMs == s.program.startMs) return
        _catchup.value = CatchupSession(s.channel, next, s.program.startMs + s.baseOffsetMs - next.startMs)
        playback.setCatchupTitle(next.title)
    }

    private fun catchupStartPossible(channel: LiveChannel): Boolean {
        val p = currentProgram(channel.key) ?: return false
        if (channel.stalkerRef != null && (p.providerProgramId.isNullOrBlank() || p.providerSourceIdentity != channel.stalkerRef.sourceIdentity)) return false
        return CatchupUrlBuilder.isAvailable(channel, p, System.currentTimeMillis())
    }

    /** True if the show on now can be watched from its beginning: catch-up, or a recording running on the channel. */
    fun canWatchFromStart(channel: LiveChannel): Boolean =
        catchupStartPossible(channel) || recorder.activeFor(channel.key) != null

    /** What "from the beginning" means here: the whole show (catch-up), or from where the recording began. */
    @StringRes
    fun restartLabel(channel: LiveChannel): Int =
        if (catchupStartPossible(channel)) R.string.iptv_guide_watch_from_beginning else R.string.iptv_guide_watch_from_recording_start

    /** Restarts the show that's on now, from its beginning (catch-up), or from the start of the running recording. */
    fun watchFromStart(channel: LiveChannel): Boolean {
        if (catchupStartPossible(channel)) {
            return currentProgram(channel.key)?.let { playCatchup(channel, it, 0L) } ?: false
        }
        val rec = recorder.activeFor(channel.key) ?: return false
        if (askToLeavePaused(channel.key) { watchFromStart(channel) }) return true
        cancelWaitingReplay()
        if (playback.playingChannel?.key != channel.key) preview(channel)
        playback.playFromRecording(recorder.playlistFile(rec), fromStart = true)
        return true
    }

    /** Where playback is, as time into the catch-up program. */
    fun catchupPositionMs(): Long? {
        val s = _catchup.value ?: return null
        // A replay that came as the live stream's rewind window: go by the stream's clock.
        playback.archiveOffsetMs(s.program.startMs)?.let { return it.coerceAtLeast(0) }
        val pos = playback.player?.currentPosition ?: 0L
        return (s.baseOffsetMs + pos.coerceAtLeast(0)).coerceAtLeast(0)
    }

    /**
     * How far into the catch-up program you can seek without waiting (the seek bar's lighter
     * part): the end of what's saved on this box with Faster Catch-Up Skipping, or else what the
     * player has loaded ahead when skips stay inside the replay. Null: the whole show (recordings,
     * which are all on the box) or not known (a replay that asks the provider again on a skip).
     */
    fun catchupReadyUntilMs(): Long? {
        val s = _catchup.value ?: return null
        if (s.recordingId != null) return null
        playback.replaySavedMs()?.let { return s.baseOffsetMs + it }
        if (!playback.catchupSeekInStream()) return null
        val p = playback.player ?: return null
        val ahead = p.bufferedPosition - p.currentPosition
        if (ahead <= 0) return null
        return (catchupPositionMs() ?: return null) + ahead
    }

    /**
     * Seeks the catch-up program to [offsetMs]. Seeks inside the stream when the provider allows
     * it; otherwise asks the provider for the archive again, starting at that point.
     */
    fun seekCatchupTo(offsetMs: Long) {
        val s = _catchup.value ?: return
        val now = System.currentTimeMillis()
        val latest = (minOf(s.program.stopMs, now - 15_000) - s.program.startMs).coerceAtLeast(0)
        if (s.recordingId != null) {
            // A recording: just move within it (never asks the provider).
            val p = playback.player ?: return
            // The longer of what the player has read and what's saved so far (one still being
            // recorded grows before the player next reads its list).
            val dur = maxOf(
                p.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L,
                s.program.stopMs - s.program.startMs
            )
            p.seekTo(offsetMs.coerceIn(0, (dur - 1_000).coerceAtLeast(0)))
            return
        }
        val target = offsetMs.coerceIn(0, latest)
        playback.cancelCatchupLead()
        if (playback.seekArchiveTo(s.program.startMs, target)) return
        val p = playback.player
        val inStream = target - s.baseOffsetMs
        if (p != null && playback.catchupSeekInStream() && p.isCurrentMediaItemSeekable && p.duration != androidx.media3.common.C.TIME_UNSET &&
            inStream >= 0 && inStream <= p.duration
        ) {
            p.seekTo(inStream)
        } else {
            playCatchup(s.channel, s.program, target)
        }
    }

    fun backToLive(channel: LiveChannel) {
        cancelWaitingReplay()
        _catchup.value = null
        playback.play(channel)
    }

    fun toggleFavorite(channel: LiveChannel) = viewModelScope.launch { prefs.toggleFavorite(channel.key) }
    fun moveFavorite(channel: LiveChannel, delta: Int) = viewModelScope.launch {
        keepShownOrder(ChannelGroup.FAVORITES)
        when (prefs.moveFavorite(channel.key, delta)) {
            -1 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(string(R.string.iptv_guide_not_in_favorites))
            0 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(string(if (delta < 0) R.string.iptv_guide_already_top_favorites else R.string.iptv_guide_already_bottom_favorites))
        }
    }

    /** A group's channels as the guide shows them (for Pick favorites from the group menu). */
    fun channelsInGroup(groupId: String): List<LiveChannel> =
        buildUi(displayChannels.value, userState.value, settings.value, groupId, "", true, exactGroup = true, context = recorder.appContext).channels

    /** Saves Pick favorites: of [inList], exactly [chosen] are favorites. */
    fun saveFavorites(inList: List<LiveChannel>, chosen: Set<String>) = viewModelScope.launch {
        prefs.setFavoritesIn(inList.map { it.key }, chosen)
    }
    fun hideChannel(channel: LiveChannel) = viewModelScope.launch { prefs.setChannelHidden(channel.key, true) }
    fun hideGroup(groupId: String) = viewModelScope.launch {
        // Favorites, Recently watched and All channels are switched off in the settings rather
        // than hidden like a playlist group (hiding them that way did nothing).
        when (groupId) {
            ChannelGroup.FAVORITES -> prefs.updateSettings { it.copy(showFavoritesGroup = false) }
            ChannelGroup.RECENT -> prefs.updateSettings { it.copy(showRecentGroup = false) }
            ChannelGroup.ALL -> prefs.updateSettings { it.copy(showAllChannelsGroup = false) }
            else -> prefs.setGroupHidden(groupId, true)
        }
        if (session.currentGroupId.value == groupId) selectGroup(uiState.value.defaultGroupId)
    }
    fun refresh() = repository.refreshAll(force = true)

    // ------------------------------------------------------------ per-channel EPG

    val epgSources: StateFlow<List<com.nuvio.tv.livetv.model.EpgSourceChannels>> = repository.epgSources
    /** Assign EPG's channel lists are being read (only when they weren't saved). */
    val epgListsLoading: StateFlow<Boolean> = repository.epgListsLoading
    /** Assign EPG opened: makes sure it has the guides' channel lists. */
    fun ensureEpgLists() = repository.ensureSourceLists()
    /** Assign EPG and the logo picker both closed: the guides' channel lists aren't kept in memory. */
    fun releaseEpgLists() = repository.releaseSourceLists()

    // ------------------------------------------------------------ home screen row

    /** One card in the home screen row: the channel, what's on now and what's next. */
    data class HomeRowEntry(val channel: LiveChannel, val now: EpgProgram?, val next: EpgProgram?)

    /**
     * The channels the home screen row shows (Favorites, Recently watched or one of your own
     * groups), loaded first at start-up so the row fills in straight away.
     */
    private val homeRowKeys: kotlinx.coroutines.flow.Flow<List<String>> =
        // Only what the lists use, as for the guide's own lists: saving the last channel, its picture
        // quality or audio track (several saves on every channel change) rebuilt the row's list over
        // every channel each time.
        combine(displayChannels, userState.distinctUntilChanged { a, b -> sameForLists(a, b) }, settings) { channels, user, s ->
            if (!s.homeRowEnabled || channels.isEmpty()) emptyList()
            else {
                val groupId = when (s.homeRowSource) {
                    "favorites", "" -> ChannelGroup.FAVORITES
                    "recent" -> ChannelGroup.RECENT
                    else -> s.homeRowSource
                }
                // Every channel in the group (no limit setting any more), up to a sane maximum.
                val limit = 200
                buildUi(channels, user, s, groupId, "", true, exactGroup = true, context = recorder.appContext).channels.take(limit).map { it.key }
            }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()

    init {
        viewModelScope.launch {
            combine(
                // Only the first 40 are used: don't list every channel of a huge playlist.
                uiState.map { it.channels.take(40).map { c -> c.key } }.distinctUntilChanged(),
                userState.map { it.favorites }.distinctUntilChanged(),
                homeRowKeys
            ) { a, b, c -> c + b + a }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .collectLatest { keys ->
                    delay(1_500)
                    if (keys.isNotEmpty()) repository.rememberPriority(keys)
                }
        }
        // The group you open: its listings straight away, if they aren't loaded yet.
        viewModelScope.launch {
            uiState.map { it.channels.take(40).map { c -> c.key } }.distinctUntilChanged()
                .flowOn(Dispatchers.Default).collect { keys ->
                if (!guideIsPartial.value) repository.loadChannelsNow(keys)
            }
        }
    }

    init {
        // Posters for what's on now in the group on screen, fetched quietly one at a time in the
        // background, so they're already there as you move through the guide.
        viewModelScope.launch {
            uiState.map { it.channels.take(40) }.distinctUntilChanged().collectLatest { channels ->
                delay(2_000)
                if (!settings.value.showPosters) return@collectLatest
                for (ch in channels) {
                    // Never while the video is full screen: that's when it needs the box most.
                    LiveTvFullscreen.active.first { !it }
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                    val nowMs = System.currentTimeMillis()
                    val p = programs.value[ch.key]?.firstOrNull { nowMs >= it.startMs && nowMs < it.stopMs }
                    if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, p)) {
                        runCatching { channelPoster(ch, p, urgent = false) }
                        continue
                    }
                    if (p == null || com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title)) continue
                    runCatching { posterFor(p.title, p, ch, urgent = false) }
                }
            }
        }
    }

    /**
     * A channel's past shows that catch-up can still replay, read from the stored guide for its catch-up days (the
     * guide keeps only now/next and browsed hours in memory), with the guide's time shift; newest first.
     */
    internal fun pastShows(channel: LiveChannel) = kotlinx.coroutines.flow.flow<List<EpgProgram>> {
        val c = channel.catchup ?: return@flow emit(emptyList<EpgProgram>())
        val now = System.currentTimeMillis()
        val config = settings.value
        val shift = config.epgOffsetMinutes * 60_000L
        val hours = minOf(config.epgPastHours.coerceAtLeast(1), c.days.coerceIn(1, 14) * 24)
        val from = now - hours * 3_600_000L
        val profile = activeProfileId.value
        suspend fun read() = repository.listingsBetween(channel.key, from - shift, now - shift)
            .map { if (shift == 0L) it else it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
        fun playable(rows: List<EpgProgram>) = rows
            .filter { it.startMs >= from && it.stopMs <= now && CatchupUrlBuilder.isAvailable(channel, it, now) }
            .distinctBy { it.startMs }
            .sortedByDescending { it.startMs }

        val stored = read()
        if (activeProfileId.value != profile) return@flow
        val saved = playable(stored)
        // Check coverage before trimming the shows that cross either edge of the requested hours.
        if (archiveCovers(stored, channel, from, now)) return@flow emit(saved)
        if (saved.isNotEmpty()) emit(saved)
        repository.fillPastShows(channel)
        if (activeProfileId.value == profile) {
            val updated = playable(read())
            if (activeProfileId.value == profile) emit(updated)
        }
    }.flowOn(Dispatchers.IO)

    /** Guide scrolled ahead or back: load those hours from the guide database if needed. */
    internal val guideIsPartial get() = repository.guideIsPartial
    internal suspend fun menuPrograms(key: String, offset: Int) = repository.menuPrograms(key, offset)

    internal suspend fun unassignedChannels(channels: List<LiveChannel>) = repository.unassignedChannels(channels)

    internal suspend fun loadChannelWindow(keys: List<String>) {
        val playing = playback.playingChannel?.key
        repository.loadChannelWindow(if (playing == null || playing in keys) keys else keys + playing)
    }

    internal fun requestSearchChannels(keys: List<String>) = repository.loadChannelsNow(keys)

    fun ensureGuideRange(fromMs: Long, toMs: Long, channelKeys: List<String>) {
        val shift = settings.value.epgOffsetMinutes * 60_000L
        repository.ensureRange(fromMs - shift, toMs - shift, channelKeys)
    }

    internal fun requestGuidePage(fromMs: Long, toMs: Long, channelKeys: List<String>): kotlinx.coroutines.Job? {
        val shift = settings.value.epgOffsetMinutes * 60_000L
        return repository.ensureBrowseRange(fromMs - shift, toMs - shift, channelKeys, rolling = true)
    }

    /**
     * Every airing of a show in the guide: from as far back as catch-up or the past kept goes, to
     * the guide's last day. (channel, show) pairs, soonest first, with the guide's time shift.
     */
    suspend fun searchGuideAirings(query: String, channels: List<LiveChannel>, nowMs: Long): List<Pair<LiveChannel, EpgProgram>> {
        val s = settings.value
        val shift = s.epgOffsetMinutes * 60_000L
        val byKey = channels.associateBy { it.key }
        val from = nowMs - s.epgPastHours.coerceAtLeast(1) * 3_600_000L - shift
        val to = nowMs + s.epgFutureDays.coerceAtLeast(1) * 24 * 3_600_000L - shift
        val guideNow = nowMs - shift
        return repository.searchAirings(query, channels.map { it.key }, from, to, limit = 150) { key, p ->
            p.stopMs > guideNow || byKey[key]?.let { CatchupUrlBuilder.isAvailable(it, p, guideNow) } == true
        }.mapNotNull { (key, p) ->
            val ch = byKey[key] ?: return@mapNotNull null
            ch to if (shift == 0L) p else p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift)
        }
    }

    suspend fun searchUpcomingGuide(query: String, channelKeys: List<String>, nowMs: Long, windowMs: Long): Map<String, EpgProgram> {
        val shift = settings.value.epgOffsetMinutes * 60_000L
        val found = repository.searchListings(query, channelKeys, nowMs - shift, nowMs + windowMs - shift)
        return if (shift == 0L) found else found.mapValues { (_, p) -> p.copy(startMs = p.startMs + shift, stopMs = p.stopMs + shift) }
    }
    suspend fun ensureGroupFullRange(channelKeys: List<String>) = repository.ensureFullRange(channelKeys)

    internal suspend fun warmGuideWhileWatching(key: String) {
        val ui = uiState.value
        repository.warmGuideWhileWatching(key, ui.channels, ui.allVisibleChannels)
    }
    /** Changes when the guide's days ahead need asking for again (see the repository). */
    val guideGeneration: StateFlow<Int> = repository.guideGeneration

    /** A channel's full schedule (overlay mode's days, catch-up). */
    fun ensureChannelSchedule(channelKey: String) {
        repository.ensureChannelSchedule(channelKey)
        displayChannels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channelKey) }?.let { repository.loadXtreamArchive(listOf(it)) }
    }

    fun ensureSchedulePreview(channelKey: String) = repository.ensureSchedulePreview(channelKey)
    fun releaseScheduleViewport() = repository.releaseScheduleViewport()

    /** Past listings from the Xtream catch-up archive for these channels (browsing back). */
    fun loadCatchupArchive(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels)

    internal suspend fun fillGuideHistory(channel: LiveChannel, from: Long, before: Long) {
        val shift = settings.value.epgOffsetMinutes * 60_000L
        repository.fillGuideHistory(channel, from - shift, before - shift)
    }

    /** Listings from the Xtream API for channels the guide file has nothing for. */
    fun loadMissingListings(channels: List<LiveChannel>) = repository.loadXtreamArchive(channels, missingOnly = true)

    internal suspend fun fillStalkerGuide(channels: List<LiveChannel>, at: Long) =
        repository.fillStalkerGuide(channels, at)

    /** Assign EPG: make sure the full guide-channel lists are loaded (the saved guide skips them). */
    fun ensureEpgDetails() = repository.ensureEpgDetails()
    /** The guide channel you picked, unless its guide is gone: the channel uses its automatic match then. */
    internal fun pickedEpg(channelKey: String, user: LiveUserState): com.nuvio.tv.livetv.model.EpgAssignment? =
        (user.epgOverrides[channelKey] ?: user.epgOverrides[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(channelKey)])
            ?.takeUnless { it.isAutomatic || (!it.isNone && repository.guideIsGone(it.sourceId)) }

    val epgAutoMatches: StateFlow<Map<String, com.nuvio.tv.livetv.model.EpgAssignment>> = repository.autoMatches

    /** Assign EPG changes waiting to be applied (all at once, when the panel closes). */
    @Volatile private var epgChangesPending = false

    /** What changed in Assign EPG since the last commit: channel key -> new guide (null = automatic). */
    private val pendingEpg = HashMap<String, com.nuvio.tv.livetv.model.EpgAssignment?>()

    private fun notePendingEpg(key: String, a: com.nuvio.tv.livetv.model.EpgAssignment?) {
        synchronized(pendingEpg) { pendingEpg[key] = a }
        epgChangesPending = true
        scheduleEpgCommit()
    }

    /**
     * Saves a pick and has it applied, also when Live TV is closed while it's being saved: the pick
     * was stored then, but the guide went on showing the old listings.
     */
    private fun saveEpgPick(key: String, pick: suspend () -> com.nuvio.tv.livetv.model.EpgAssignment?) = viewModelScope.launch {
        withContext(kotlinx.coroutines.NonCancellable) {
            val a = pick()
            prefs.setEpgOverride(key, a)
            notePendingEpg(key, a)
            // Closed meanwhile: nothing is left to apply it a moment later.
            if (!viewModelScope.isActive) commitEpgChanges()
        }
    }

    fun setChannelEpg(channel: LiveChannel, sourceId: String, xmltvId: String) =
        saveEpgPick(channel.key) { com.nuvio.tv.livetv.model.EpgAssignment(sourceId, xmltvId) }

    private var epgCommitJob: kotlinx.coroutines.Job? = null

    /**
     * Applies Assign EPG changes a moment after the last one, so the guide shows them while the
     * panel is still open (they used to wait for the panel to close, which looked like nothing
     * happened). Several quick changes in a row still mean one rebuild.
     */
    private fun scheduleEpgCommit() {
        epgCommitJob?.cancel()
        epgCommitJob = viewModelScope.launch {
            delay(1_500)
            commitEpgChanges()
        }
    }

    /**
     * Applies the Assign EPG changes in one go. Rebuilding the guide after every single change
     * made assigning many channels slow; now it happens once, when you close the panel.
     */
    fun commitEpgChanges() {
        if (!epgChangesPending) return
        epgChangesPending = false
        val changes = synchronized(pendingEpg) { HashMap(pendingEpg).also { pendingEpg.clear() } }
        // Only the changed channels are updated (see applyEpgChanges); full re-match otherwise.
        if (changes.isEmpty()) repository.rematchEpg() else repository.applyEpgChanges(changes)
    }

    override fun onCleared() {
        hooks.unregister(this)
        commitEpgChanges()
        super.onCleared()
    }

    /** Re-downloads every guide and rebuilds the assignable channel lists. */
    fun fullEpgScan() = repository.refreshEpgOnly()

    fun resetChannelEpg(channel: LiveChannel) = saveEpgPick(channel.key) {
        com.nuvio.tv.livetv.model.EpgAssignment.automaticFor(channel.key, prefs.userState.first().epgOverrides)
    }

    /**
     * "Unassign" in Assign EPG: the channel shows no guide at all (it used to only undo a
     * hand-picked guide, so automatically matched channels didn't change). Pressed again on an
     * unassigned channel, it goes back to automatic matching.
     */
    fun unassignChannelEpg(channel: LiveChannel) = saveEpgPick(channel.key) {
        com.nuvio.tv.livetv.model.EpgAssignment.toggleUnassigned(channel.key, prefs.userState.first().epgOverrides)
    }

    // ------------------------------------------------------------ Fix match (guide)

    /**
     * Titles picked by hand with Fix match. One pick per show or movie name: the same pick as
     * Recordings uses, so fixing it in the guide fixes its recordings too, and the other way round.
     */
    val matchFixes: kotlinx.coroutines.flow.StateFlow<Map<String, com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit>> get() = titleFixes.fixes

    /** The pick for this program's name, if one is set. */
    fun fixFor(title: String): com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit? =
        titleFixes.fixes.value[com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title)]

    /** The poster of the title picked with Fix match for this name, if one is set. */
    private suspend fun fixedPoster(title: String): String? = fixFor(title)?.let { posterResolver.posterOf(it) }

    /** A 24/7 match's poster: your poster provider's or your add-ons' for a show or film; collections and people keep TMDB's. */
    private suspend fun posterOf(match: com.nuvio.tv.livetv.data.LiveTv247Matcher.Match): String =
        if (match.tmdbId <= 0) match.poster
        else posterResolver.posterInOrder(match.poster, "tmdb:${match.tmdbId}", null, match.kind) ?: match.poster

    /** Shows and movies for the Fix match search. */
    suspend fun searchMatches(text: String, series: Boolean?, year: Int?) = titleFixes.search(text, series, year)

    /** Every listing named [title] (and its recordings) uses [picked]; null goes back to automatic. */
    fun setMatch(title: String, picked: com.nuvio.tv.livetv.data.TitleMatchFixes.Candidate?) {
        viewModelScope.launch {
            val hit = picked?.let { titleFixes.toHit(it) }
            titleFixes.set(com.nuvio.tv.livetv.data.TitleMatchFixes.recordingKey(title), hit, picked?.tmdbId)
        }
    }

    /** Whether Fix match is offered for this program (not for games and other sports). */
    fun canFixMatch(program: EpgProgram?, channel: LiveChannel?): Boolean =
        program != null && !LiveTvRepository.isPlaceholderTitle(program.title) &&
            !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)

    /** The poster Nuvio's catalogs would show for this program, or null if there's no good match. */
    suspend fun posterFor(
        programTitle: String,
        program: EpgProgram? = null,
        channel: LiveChannel? = null,
        /** The show on screen (fast lane); false for fetching ahead of time (slow lane). */
        urgent: Boolean = true
    ): String? = if (!settings.value.showPosters) null // "Show posters" off: logo only, no lookups
    // Sports: the channel's logo (game titles found random films and shows).
    else if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) null
    // Picked by hand with Fix match: always wins.
    else if (fixedPoster(programTitle) != null) fixedPoster(programTitle)
    else if (channel != null && com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(channel, program)) {
        // A 24/7 channel whose "listing" is just the channel ("24/7 South Park" all day, or no
        // guide at all): the show's poster, by the channel's name.
        channelPoster(channel, program, urgent)
    } else {
        // Details (year, cast, description) sharpen the match; fetch them if not loaded yet.
        val full = if (program != null && channel != null) details(channel.key, program) else program
        val show = if (full != null && channel != null) channelShow(channel, full) else null
        // A 24/7 channel named after a show, with only episode names in its guide: the show's poster.
        if (show != null) posterOf(show)
        // "S4.E26 · The Maid": an episode's name, never looked up as a title. The channel's show if it's
        // a 24/7 channel; otherwise none, and the guide's own image is used.
        else if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isEpisodeTitle(programTitle)) channel?.let { channelPoster(it, urgent = urgent) }
        else posterResolver.posterFor(
            programTitle,
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(full, channel),
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(
                year = full?.year,
                people = full?.people.orEmpty(),
                description = full?.description
            ),
            urgent = urgent
        ) ?: channel?.let { channelPoster(it, urgent = urgent) } // 24/7 channel, episode not found: the show's poster
    }

    /**
     * The TV show a 24/7 channel is named after ("24/7: My Wife and Kids"), when [program]'s title
     * is only the episode's name. Null when the listing names the show itself ("Star Trek:
     * Voyager" on a Star Trek channel), for films, and for channels named after an actor, a film
     * series or a genre: those listings are looked up by their own title.
     */
    private suspend fun channelShow(channel: LiveChannel, program: EpgProgram): com.nuvio.tv.livetv.data.LiveTv247Matcher.Match? {
        if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel) || com.nuvio.tv.livetv.data.LiveTvPosterResolver.looksLikeFilm(program)) return null
        val names = showNames247(channel, null)
        val match = matcher247.match(channel, names)?.takeIf { it.kind == "series" } ?: return null
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isEpisodeTitle(program.title)) return match
        // No episode number in the title: only when the channel has exactly the show's name.
        val show = com.nuvio.tv.livetv.data.LiveTv247Matcher.norm(match.title)
        if (show.isEmpty() || names.none { com.nuvio.tv.livetv.data.LiveTv247Matcher.norm(it) == show }) return null
        val title = com.nuvio.tv.livetv.data.LiveTv247Matcher.norm(program.title)
        return match.takeIf { !" $title ".contains(" $show ") }
    }

    /**
     * The poster for a recording playing here, found the way Recordings finds it: from the
     * recording's own title, description and episode (not as a channel with no guide), and
     * none for sports (the channel's logo, as in Recordings).
     */
    suspend fun recordingPosterFor(session: CatchupSession): String? {
        session.recordingPoster?.let { return it }
        if (!settings.value.showPosters) return null
        val program = session.program
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSportsRecording(session.channel.name, program.title)) return null
        return posterResolver.posterFor(
            program.title,
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, null),
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(description = program.description),
            urgent = true
        )
    }

    // ------------------------------------------------------------ show details on demand

    private val detailCache = GuideDetailsCache(repository::programDetails)

    /**
     * A show with its full details (description, cast, category, year). The guide keeps only
     * the short form of every listing in memory (much faster to load); the details of the show
     * you're looking at are fetched here, once, and remembered.
     */
    suspend fun details(channelKey: String, program: EpgProgram): EpgProgram {
        if (!repository.lightPrograms || program.description != null || program.people.isNotEmpty()) return program
        val version = GuideDetailsVersion(guideGeneration.value, settings.value.epgOffsetMinutes)
        return detailCache.get(channelKey, program, version)
    }

    // ------------------------------------------------------------ 24/7 channels

    /**
     * For 24/7 channels (one show, or one star's films, all day, usually with no guide): what
     * the channel plays, from your addons, by the channel's name. "24/7 Seinfeld" -> Seinfeld's
     * description. Only for channels marked 24/7 (in the name or group), never for others.
     * If the channel's name finds nothing, the name of its one long listing is tried
     * ("24/7 South Park" as the show's title), then the playlist's original channel name.
     */
    suspend fun channelAbout(channel: LiveChannel, programTitle: String? = null, urgent: Boolean = true): com.nuvio.tv.domain.model.MetaPreview? {
        if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)) return null
        val names = showNames247(channel, programTitle)
        // TMDB first: it knows shows, film series, actors and films by name.
        matcher247.match(channel, names)?.let { match ->
            val meta = match.toMeta()
            // A person match's overview is built from a template ("Films directed by ….
            // Known for …"): say it in the user's language when the pieces are known
            // (older saved matches only carry the English wording, and keep it).
            return if (match.kind == "person" && match.knownFor.isNotEmpty()) {
                meta.copy(description = string(
                    if (match.directing) R.string.iptv_247_person_directed else R.string.iptv_247_person_with,
                    match.title, match.knownFor.joinToString(", ")
                ))
            } else meta
        }
        for (name in names) posterResolver.aboutTitle(name, urgent)?.let { return it }
        return null
    }

    /** The names a 24/7 channel's show can be found by, best first ("24/7: Seinfeld" -> "Seinfeld"). */
    private fun showNames247(channel: LiveChannel, programTitle: String?): List<String> =
        listOfNotNull(
            channel.name,
            programTitle?.takeIf { !LiveTvRepository.isPlaceholderTitle(it) && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isEpisodeTitle(it) },
            channel.tvgName
        )
            .map { com.nuvio.tv.livetv.data.LiveTvPosterResolver.showNameOf(it) }
            // "Netflix Drama", "Horror Movies": only a genre, so no show or film to look up.
            .filter { it.length >= 2 && !com.nuvio.tv.livetv.data.LiveTvPosterResolver.isGenericName(it) }
            .distinctBy { LiveTvRepository.normalize(it) }

    /**
     * A 24/7 channel's show poster, or null for other channels. The cleaned-up channel name goes
     * through the same poster lookup as every other show in the guide (saved on the TV once
     * found, the same limits on how much runs at once); the other names are only tried if that
     * finds nothing.
     */
    suspend fun channelPoster(channel: LiveChannel, program: EpgProgram? = null, urgent: Boolean = true): String? {
        if (!settings.value.showPosters) return null
        if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) return null
        if (!com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)) return null
        // TMDB first (a show, a film series' collection cover, an actor's photo or a film);
        // your addons' catalogs if TMDB has nothing by that name.
        matcher247.match(channel, showNames247(channel, program?.title))?.let { return posterOf(it) }
        val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.TypeHint(
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES,
            strong = false,
            weight = com.nuvio.tv.livetv.data.LiveTvPosterResolver.SHOW_247_WEIGHT
        )
        for (name in showNames247(channel, program?.title)) {
            posterResolver.posterFor(name, hint, com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(), urgent)?.let { return it }
        }
        return null
    }

    /**
     * Find & stream in Nuvio: the movie or series this show clearly is in your addons' catalogs
     * ([onTitle]: its page opens, on the episode when the guide gives it), else Nuvio's search
     * for it ([onSearch], as before). Games and other sports events always go to search.
     */
    fun findInNuvio(program: EpgProgram, channel: LiveChannel?, onTitle: (NuvioTitle) -> Unit, onSearch: (String) -> Unit) {
        var searchTitle = com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(program, channel)
        if (LiveTvRepository.isPlaceholderTitle(program.title) ||
            com.nuvio.tv.livetv.data.LiveTvPosterResolver.isSports(channel, program)) { onSearch(searchTitle); return }
        viewModelScope.launch {
            // Picked by hand with Fix match: that title, by its IMDb id with your own addons.
            fixFor(program.title)?.let { fix ->
                val type = fix.meta.rawType.ifBlank { fix.type }
                val series = !type.equals("movie", ignoreCase = true)
                val id = if (fix.addonBaseUrl == com.nuvio.tv.livetv.ondemand.VodMatchJson.TMDB_SOURCE) fix.meta.imdbId else fix.meta.id
                if (id.isNullOrBlank()) { onSearch(fix.meta.name); return@launch }
                val ep = if (series) guideSeasonEpisode(program.episode, program.title) else null
                onTitle(NuvioTitle(id, type, fix.addonBaseUrl.takeIf { it != com.nuvio.tv.livetv.ondemand.VodMatchJson.TMDB_SOURCE }, ep?.first, ep?.second))
                return@launch
            }
            val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, channel)
            com.nuvio.tv.livetv.record.LiveTvNotice.show(string(R.string.iptv_guide_finding_in_nuvio, titleMarks(program.title).title))
            val looking = com.nuvio.tv.livetv.record.LiveTvNotice.current.value
            val hit = try {
                withTimeoutOrNull(6_000) {
                    // The guide's year, cast and description pick between same-named titles, the
                    // same way the poster is picked (it used to search by the name alone).
                    val full = if (channel != null) runCatching { details(channel.key, program) }.getOrDefault(program) else program
                    val clues = com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(
                        year = full.year, people = full.people, description = full.description
                    )
                    // A 24/7 channel whose guide only has episode names: the channel's show, on that
                    // episode. The guide's year, cast and description are the episode's, so left out.
                    val show = if (channel != null) runCatching { channelShow(channel, full) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull() else null
                    if (show != null) searchTitle = show.title
                    runCatching {
                        if (show != null) posterResolver.titleFor(
                            show.title,
                            com.nuvio.tv.livetv.data.LiveTvPosterResolver.TypeHint(com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES, strong = true),
                            com.nuvio.tv.livetv.data.LiveTvPosterResolver.Clues(year = show.year?.toIntOrNull()),
                            urgent = true
                        )
                        else posterResolver.titleFor(program.title, hint, clues, urgent = true)
                    }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
                }
            } finally {
                looking?.let { com.nuvio.tv.livetv.record.LiveTvNotice.clear(it) }
            }
            if (hit == null || hit.meta.id.isBlank()) { onSearch(searchTitle); return@launch }
            val type = hit.meta.rawType.ifBlank { hit.type }
            val series = !type.equals("movie", ignoreCase = true)
            val ep = if (series) guideSeasonEpisode(program.episode, program.title) else null
            onTitle(NuvioTitle(hit.meta.id, type, hit.addonBaseUrl, ep?.first, ep?.second))
        }
    }

    /** Remembers which channels to fill in first next time (the group on screen, favorites). */
    fun rememberPriority(keys: List<String>) = repository.rememberPriority(keys)

    // ------------------------------------------------------------ channel management

    fun renameChannel(channel: LiveChannel, name: String?) = viewModelScope.launch {
        val original = repository.channels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channel.key) }?.name
        prefs.setChannelName(channel.key, name?.takeIf { it.isNotBlank() && it != original })
    }

    /** "Change Logo": the logo picked for [channel] (null: back to its own). */
    fun setChannelLogo(channel: LiveChannel, url: String?) = viewModelScope.launch {
        prefs.setChannelLogo(channel.key, url)
    }

    /** Whether [channel] has a logo picked with "Change Logo" (its own spot's, or the original's it falls back to). */
    fun hasPickedLogo(channel: LiveChannel): Boolean =
        channel.key in userState.value.channelLogos || ChannelPlacement.baseKeyOf(channel.key) in userState.value.channelLogos

    /**
     * Logos for [channel], closest first: the same channel in your other playlists, your guides,
     * then the two logo libraries (their lists are fetched here, the first time, and kept a
     * week). [query]: what was typed in Search, instead of the channel's own name.
     */
    suspend fun logoChoices(
        context: android.content.Context,
        channel: LiveChannel,
        query: String,
        withLibrary: Boolean
    ): List<com.nuvio.tv.livetv.data.LogoChoice> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        // Names without tags ("US: ESPN ᴿᴬᵂ" is ESPN), so they match the libraries' names.
        val clean: (String) -> String = { com.nuvio.tv.livetv.data.ChannelNameCleaner.clean(it) }
        val norm: (String) -> String = { com.nuvio.tv.livetv.data.LiveTvRepository.normalize(clean(it)) }
        val off = settings.value.logoSourcesOff.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val original = repository.channels.value.firstOrNull { it.key == channel.key }?.name
        val targets = listOfNotNull(
            norm(channel.name),
            com.nuvio.tv.livetv.data.LiveTvRepository.normalize(channel.name),
            channel.tvgName?.let { norm(it) },
            channel.tvgId?.let { com.nuvio.tv.livetv.data.LiveTvRepository.idName(it) },
            original?.let { norm(it) }
        ).filter { it.length >= 2 }.distinct()
        val words = clean(query).lowercase().split(Regex("\\s+")).map { w -> w.filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }
        fun score(key: String): Int {
            if (key.isEmpty()) return 0
            if (words.isNotEmpty()) return if (words.all { key.contains(it) }) 50 + (if (key in targets) 50 else 0) - (key.length / 8) else 0
            var best = 0
            for (t in targets) {
                val sc = when {
                    key == t -> 100
                    (key.startsWith(t) || t.startsWith(key)) && minOf(key.length, t.length) >= 3 ->
                        70 - kotlin.math.abs(key.length - t.length).coerceAtMost(30)
                    t.length >= 4 && key.contains(t) -> 35
                    else -> 0
                }
                if (sc > best) best = sc
            }
            return best
        }
        val out = ArrayList<com.nuvio.tv.livetv.data.LogoChoice>()
        val seen = HashSet<String>()
        fun add(url: String?, name: String, from: String, group: Int, sc: Int) {
            val u = url?.trim()
            if (u.isNullOrEmpty() || sc <= 0 || !seen.add(u)) return
            out += com.nuvio.tv.livetv.data.LogoChoice(u, name, from, group, sc)
        }
        // Your other playlists (and other copies of this channel in the same one).
        if ("playlists" !in off) repository.guideChannels.value.asSequence()
            .filter { it.key != channel.key && !it.logo.isNullOrBlank() }
            .map { it to maxOf(score(norm(it.name)), it.tvgName?.let { n -> score(norm(n)) } ?: 0) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(40)
            .forEach { (c, sc) -> add(c.logo, c.name, c.sourceName, com.nuvio.tv.livetv.data.LogoChoice.PLAYLISTS, sc) }
        // Your guides.
        if ("guides" !in off) repository.epgSources.value.forEach { src ->
            src.channels.asSequence()
                .filter { !it.icon.isNullOrBlank() }
                .map { e -> e to maxOf(score(com.nuvio.tv.livetv.data.LiveTvRepository.idName(e.id)), e.names.maxOfOrNull { score(norm(it)) } ?: 0) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(25)
                .forEach { (e, sc) -> add(e.icon, e.displayName, src.name, com.nuvio.tv.livetv.data.LogoChoice.GUIDES, sc) }
        }
        // A 24/7 channel (or a search): the show's or film's own title logos from TMDB, first.
        val is247 = com.nuvio.tv.livetv.data.LiveTvPosterResolver.is247(channel)
        if (withLibrary && "tmdb" !in off && (is247 || words.isNotEmpty())) {
            val name = clean(query).ifBlank { LiveTvSearchBridge.cleanTitle(clean(channel.name)).trim() }
            runCatching { com.nuvio.tv.livetv.data.TmdbLogos.find(name) }.getOrDefault(emptyList())
                .forEach { add(it.url, it.name, it.from, it.group, it.score) }
        }
        // The libraries.
        if (withLibrary && !("tv-logos" in off && "iptv-org" in off)) {
            com.nuvio.tv.livetv.data.LogoLibrary.entries(context, skip = off).asSequence()
                .map { it to score(it.key) }
                .filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<com.nuvio.tv.livetv.data.LogoLibrary.Entry, Int>> { it.second }.thenBy { if (it.first.from == "tv-logos") 0 else 1 })
                .take(80)
                .forEach { (e, sc) -> add(e.url, e.label, e.from, com.nuvio.tv.livetv.data.LogoChoice.LIBRARY, sc) }
        }
        // The logo libraries first (clean, consistent logos), TMDB's title logos leading for 24/7
        // channels; the logos your own playlists and guides already use always at the bottom.
        val order = if (is247) listOf(com.nuvio.tv.livetv.data.LogoChoice.TMDB, 2, 0, 1) else listOf(2, com.nuvio.tv.livetv.data.LogoChoice.TMDB, 0, 1)
        out.sortedWith(compareBy<com.nuvio.tv.livetv.data.LogoChoice>({ order.indexOf(it.group) }, { -it.score }))
    }

    fun setChannelNumber(channel: LiveChannel, number: Int?) = viewModelScope.launch {
        val original = repository.channels.value.firstOrNull { it.key == ChannelPlacement.baseKeyOf(channel.key) }?.number
        prefs.setChannelNumber(channel.key, number?.takeIf { it != original })
    }

    fun renameGroup(groupId: String, name: String?) = viewModelScope.launch {
        // A locked group stays locked under its new name.
        if (renameNeedsOwnLock(groupId, name, settings.value, userState.value)) prefs.setGroupLocked(groupId, true)
        prefs.setGroupName(groupId, name)
    }

    /** Playlist id -> name, for the playlist headings in the group list. */
    val playlistNames: StateFlow<Map<String, String>> = prefs.playlists
        .map { list -> list.filterNot { it.sportsOnly }.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Add-on channel lists (id → whether guide matching by name is on), for their heading's menu. */
    val addonPlaylists: StateFlow<Map<String, Boolean>> = prefs.playlists
        .map { list -> list.filter { it.isAddon }.associate { it.id to it.guideNameMatch } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun setGuideNameMatch(playlistId: String, on: Boolean) = viewModelScope.launch { repository.setGuideNameMatch(playlistId, on) }

    fun updatePlaylistNow(playlistId: String) = repository.updatePlaylistNow(playlistId)

    fun renamePlaylist(playlistId: String, name: String) = viewModelScope.launch { repository.renamePlaylist(playlistId, name) }

    /** Playlists folded away in the group list (saved, so they stay folded next time). */
    val collapsedPlaylists = session.collapsedPlaylists

    fun togglePlaylistCollapsed(id: String) {
        val cur = session.collapsedPlaylists.value
        val next = if (id in cur) cur - id else cur + id
        session.collapsedPlaylists.value = next
        viewModelScope.launch { prefs.setCollapsedPlaylists(next) }
    }

    /** Saves the whole group order at once (Reorder groups). */
    fun saveGroupOrder(ids: List<String>) {
        // Reordering by hand means "my order" from now on.
        if (settings.value.groupSort != "custom") viewModelScope.launch { prefs.updateSettings { it.copy(groupSort = "custom") } }
        if (ids.isEmpty()) return
        viewModelScope.launch { prefs.moveGroup(ids.first(), 0, ids) }
    }

    fun moveGroup(groupId: String, delta: Int) {
        viewModelScope.launch { prefs.moveGroup(groupId, delta, uiState.value.orderableGroupIds) }
    }

    fun createGroupWith(name: String, channel: LiveChannel?) = viewModelScope.launch {
        val id = prefs.createCustomGroup(name)
        channel?.let { prefs.addToCustomGroup(id, it.key) }
    }

    /** Groups that several channels can be copied to: yours and the playlist's, not the special ones. */
    fun bulkCopyTargets(): List<ChannelGroup> = uiState.value.groups.filter { !it.special }

    /**
     * Copies all of [channels] into [groupId] (one of yours, or a playlist group) in one go.
     * Channels already in that group are skipped. Returns how many were added.
     */
    fun copyChannelsToGroup(groupId: String, channels: List<LiveChannel>): Int {
        val user = userState.value
        val isCustom = groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)
        val already: Set<String> = if (isCustom) user.customGroups.firstOrNull { it.id == groupId }?.channelKeys.orEmpty().toSet()
            else user.channelCopies[groupId].orEmpty().toSet()
        val fresh = channels.filter {
            ChannelPlacement.keyFor(it.key, groupId) !in already && (isCustom || it.groupId != groupId)
        }.distinctBy { ChannelPlacement.baseKeyOf(it.key) }
        if (fresh.isEmpty()) return 0
        viewModelScope.launch {
            if (isCustom) prefs.addManyToCustomGroup(groupId, fresh.map { it.key })
            else prefs.copyChannels(groupId, fresh.map { it.key })
        }
        return fresh.size
    }

    /** Makes a new group of your own holding all of [channels]. */
    fun createGroupWithChannels(name: String, channels: List<LiveChannel>) = viewModelScope.launch {
        val id = prefs.createCustomGroup(name)
        prefs.addManyToCustomGroup(id, channels.map { it.key })
    }

    fun addToGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch { prefs.addToCustomGroup(groupId, channel.key) }
    fun removeFromGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch { prefs.removeFromCustomGroup(groupId, channel.key) }
    fun moveInGroup(groupId: String, channel: LiveChannel, delta: Int) = viewModelScope.launch {
        keepShownOrder(groupId)
        when (prefs.moveInCustomGroup(groupId, channel.key, delta)) {
            -1 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(string(R.string.iptv_guide_not_in_group))
            0 -> com.nuvio.tv.livetv.record.LiveTvNotice.show(string(if (delta < 0) R.string.iptv_guide_already_top_group else R.string.iptv_guide_already_bottom_group))
        }
    }

    fun deleteGroup(groupId: String) = viewModelScope.launch {
        prefs.deleteCustomGroup(groupId)
        if (session.currentGroupId.value == groupId) selectGroup(uiState.value.defaultGroupId)
    }

    /** Sports replays can come from a playlist omitted from all regular channel pickers. */
    internal fun sportsChannelByKey(key: String): LiveChannel? =
        channelStore.allDisplayChannels.value.firstOrNull { it.key == key }

    fun channelByKey(key: String?): LiveChannel? =
        key?.let { k ->
            channelStore.displayedChannel(k)
                ?: playback.playingChannel?.takeIf { it.key == k }
                // A copy spot: its original, shown as that spot.
                ?: if (ChannelPlacement.isPlacement(k)) {
                    channelStore.displayedChannel(ChannelPlacement.baseKeyOf(k))
                        ?.let { com.nuvio.tv.livetv.model.placedChannel(it, k, userState.value) }
                } else null
        }

    /**
     * The channel as the current group shows it, for on-screen labels: with "Number channels
     * 1, 2, 3… in each group" on, its number in that group (as in the guide), not the playlist's.
     */
    fun shownChannel(key: String?): LiveChannel? =
        key?.let { k -> uiState.value.channels.firstOrNull { it.key == k } } ?: channelByKey(key)

    // ------------------------------------------------------------ recording

    val schedules = scheduler.schedules
    val seriesRules = scheduler.series

    /** Record a show from the guide (or cancel it if it's already set). */
    fun toggleScheduled(channel: LiveChannel, program: EpgProgram, onResult: (String) -> Unit = com.nuvio.tv.livetv.record.LiveTvNotice::show) {
        if (scheduler.isScheduled(channel.key, program)) {
            scheduler.cancel(channel.key, program.startMs)
            onResult(string(R.string.iptv_sports_recording_cancelled))
            return
        }
        // On now, on a channel without catch-up: record it now (sharing the connection if you're
        // watching it). With catch-up, the whole show is saved from catch-up after it ends.
        val now = System.currentTimeMillis()
        if (channel.catchup == null && now >= program.startMs && now < program.stopMs && recorder.activeFor(channel.key) == null) {
            if (LiveTvRepository.isPlaceholderTitle(program.title)) toggleRecording(channel, onResult)
            else startRecording(channel, program.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L, program, onResult)
            return
        }
        onResult(scheduler.add(channel, program))
    }

    /** Record every airing of this show on this channel (or stop that). Returns a message. */
    fun toggleSeries(channel: LiveChannel, program: EpgProgram, newOnly: Boolean = false): String {
        scheduler.seriesFor(channel.key, titleMarks(program.title).title)?.let {
            scheduler.removeSeries(it.id)
            return string(R.string.iptv_guide_stopped_recording_series, it.title)
        }
        return scheduler.addSeries(channel, program, newOnly)
    }

    fun isSeries(channel: LiveChannel, program: EpgProgram): Boolean =
        scheduler.seriesFor(channel.key, titleMarks(program.title).title) != null

    /** Every recording (for the REC marks in the guide and the player). */
    val recordings = recorder.recordings

    /**
     * Record the show on now on [channel] (or stop the recording running on it). Recording
     * starts from now and runs to 5 minutes past the show's end (an hour with no guide). If
     * you're watching this channel, you carry on watching from the recording, so one connection
     * to the provider does both. Reports preparation and completion without blocking the UI.
     */
    fun toggleRecording(channel: LiveChannel, onResult: (String) -> Unit = com.nuvio.tv.livetv.record.LiveTvNotice::show) {
        recorder.activeFor(channel.key)?.let { running ->
            recorder.stop(running.id)
            onResult(string(R.string.iptv_guide_recording_stopped))
            return
        }
        resolveRecordingProgram(channel) { show ->
            val stop = show?.let { it.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L }
                ?: (System.currentTimeMillis() + 60 * 60_000L)
            startRecording(channel, stop, show, onResult)
        }
    }

    /** When "until the show ends" stops: the show on now's end plus Keep Recording After. Null with no listing. */
    fun showEndStopMs(channel: LiveChannel): Long? {
        val now = System.currentTimeMillis()
        val show = currentProgram(channel.key, now)?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) } ?: return null
        if (show.stopMs <= now) return null
        return show.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L
    }

    /**
     * Starts recording the channel from now, stopping at [stopAtMs]; null records until it's
     * stopped by hand (with a safety stop after [UNTIL_STOPPED_MAX_MS], so a forgotten one can't
     * fill the drive). Storage preparation runs before the player lets go of its connection.
     */
    private val startingRecordings = HashSet<String>()

    fun startRecording(channel: LiveChannel, stopAtMs: Long?, onResult: (String) -> Unit) {
        resolveRecordingProgram(channel) { show -> startRecording(channel, stopAtMs, show, onResult) }
    }

    private fun resolveRecordingProgram(channel: LiveChannel, ready: (EpgProgram?) -> Unit) {
        val cached = currentProgram(channel.key, System.currentTimeMillis())
        if (cached != null || !guideIsPartial.value) {
            ready(cached?.takeUnless { LiveTvRepository.isPlaceholderTitle(it.title) })
            return
        }
        val profile = activeProfileId.value
        viewModelScope.launch {
            while (profile == activeProfileId.value) {
                val offset = settings.value.epgOffsetMinutes
                val generation = guideGeneration.value
                val rows = repository.menuPrograms(channel.key, offset)
                if (profile != activeProfileId.value) return@launch
                if (generation != guideGeneration.value || offset != settings.value.epgOffsetMinutes) continue
                val at = System.currentTimeMillis()
                ready(rows.firstOrNull { it.startMs <= at && at < it.stopMs && !LiveTvRepository.isPlaceholderTitle(it.title) })
                return@launch
            }
        }
    }

    private fun startRecording(channel: LiveChannel, stopAtMs: Long?, show: EpgProgram?, onResult: (String) -> Unit) {
        recorder.activeFor(channel.key)?.let { onResult(string(R.string.iptv_guide_already_recording)); return }
        if (!startingRecordings.add(channel.key)) { onResult(string(R.string.iptv_guide_recording_starting)); return }
        val now = System.currentTimeMillis()
        val guideOffsetMs = settings.value.epgOffsetMinutes * 60_000L
        val untilStopped = stopAtMs == null
        val stopAt = (stopAtMs ?: (now + UNTIL_STOPPED_MAX_MS)).coerceAtLeast(now + 60_000L)
        val title = show?.title?.let { titleMarks(it).title } ?: channel.name
        // Roughly 2 GB an hour in HD: say so if it may not fit (an hour's worth when it has no end).
        val needed = ((if (untilStopped) 60 * 60_000L else stopAt - now) / 3_600_000.0) * 2.0 * 1024 * 1024 * 1024
        onResult(string(R.string.iptv_guide_starting_recording_title, title))
        viewModelScope.launch {
            val request = coroutineContext.job
            var prepared: com.nuvio.tv.livetv.record.LiveTvRecorder.PreparedStorage? = null
            var handedOver = false
            try {
                val full = show?.withRecordingGuideDetails(guideOffsetMs) { repository.recordingProgramDetails(channel.key, it) }
                var freeBytes = Long.MAX_VALUE
                withContext(Dispatchers.IO) {
                    // Keep the preparation reference even if cancellation happens on dispatch back.
                    prepared = recorder.prepareStorage(title)
                    freeBytes = recorder.freeBytes()
                }
                val storage = checkNotNull(prepared)
                // The user may have changed channels while a sleeping USB drive woke up.
                val watching = storage.hasSpace && playback.playingChannel?.key == channel.key &&
                    playback.state.value.catchupTitle == null && recorder.activeFor(channel.key) == null
                val url = playback.liveUrlFor(channel)
                // Once the connection is handed over, finish committing it even if this screen
                // closes. Before that point, cancellation leaves live playback untouched.
                withContext(NonCancellable) {
                    if (watching) { playback.handOverForRecording(); handedOver = true }
                    val rec = withContext(Dispatchers.IO) {
                        recorder.start(
                            channel = channel, url = url, title = title,
                            episode = full?.episode, description = full?.description,
                            programStartMs = show?.startMs ?: 0L, programStopMs = show?.stopMs ?: 0L,
                            stopAtMs = stopAt, startDelayMs = if (watching) 1_500L else 0L,
                            preparedStorage = storage,
                        )
                    }
                    if (request.isActive && handedOver && playback.playingChannel?.key == channel.key && playback.state.value.catchupTitle == null) {
                        if (rec.isRecording) playback.playFromRecording(recorder.playlistFile(rec))
                        else playback.resumeAfterRecordingFailure()
                    }
                    if (request.isActive) onResult(when {
                        !rec.isRecording -> rec.problem ?: string(R.string.iptv_guide_recording_could_not_start)
                        freeBytes < needed -> if (untilStopped) string(R.string.iptv_guide_recording_until_stop_low, title)
                            else string(R.string.iptv_guide_recording_until_time_low, title, formatClock(stopAt, settings.value.use24HourClock))
                        else -> if (untilStopped) string(R.string.iptv_guide_recording_until_stop, title)
                            else string(R.string.iptv_guide_recording_until_time, title, formatClock(stopAt, settings.value.use24HourClock))
                    })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (request.isActive) {
                    if (handedOver && recorder.activeFor(channel.key) == null && playback.playingChannel?.key == channel.key) playback.resumeAfterRecordingFailure()
                    onResult(string(R.string.iptv_guide_recording_start_failed, title, failure.message ?: string(R.string.iptv_guide_storage_unavailable)))
                }
            } finally {
                startingRecordings.remove(channel.key)
                withContext(NonCancellable + Dispatchers.IO) { prepared?.let(recorder::discardPreparedStorage) }
            }
        }
    }

    fun currentProgram(channelKey: String, at: Long = _now.value): EpgProgram? =
        programs.value[channelKey]?.firstOrNull { at >= it.startMs && at < it.stopMs }

    fun nextProgram(channelKey: String, at: Long = _now.value): EpgProgram? =
        programs.value[channelKey]?.firstOrNull { it.startMs >= at }

    /** Channel list used for up/down zapping in the full-screen player. */
    fun zapList(): List<LiveChannel> {
        val ui = uiState.value
        return if (settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()) ui.allRows?.channels ?: ui.allVisibleChannels else ui.channels
    }

    fun zap(currentKey: String?, direction: Int): LiveChannel? {
        val list = zapList()
        if (list.isEmpty()) return null
        val dir = if (settings.value.reverseZap) -direction else direction
        val ui = uiState.value
        val all = settings.value.zapMode == ZapMode.ALL || ui.channels.isEmpty()
        val anchor = if (all) null else backupReturn(currentKey, ui)?.takeIf { it.group == ui.selectedGroupId }
        val key = anchor?.row ?: ui.rowKey(currentKey, if (all) ui.allRows else ui.selectedRows)
        // The channel playing isn't in the group on screen (reached by its number, Last Channel, a
        // backup's Switch, or after only looking at another group in the channel list): the
        // channels next to it in the whole lineup, where Up and Down both used to tune that
        // group's first channel.
        return if (all) zapTarget(list, key, dir)
        else zapTarget(list, key, dir, ui.allRows?.channels ?: ui.allVisibleChannels, ui.rowKey(currentKey, ui.allRows))
    }

    /** The channel with this number, looking in the current group first (numbers can repeat). */
    fun channelByNumber(number: Int): LiveChannel? =
        uiState.value.channels.firstOrNull { it.number == number }
            ?: uiState.value.allVisibleChannels.firstOrNull { it.number == number }

    // ------------------------------------------------------------ reorder / copy

    /**
     * Groups you can reorder: not Search or Recently watched (that one follows what you watch).
     * Playlist groups only with Playlist order (Name and Number sort them, so a moved channel
     * wouldn't stay put); Favorites and your own groups always (they keep your order once moved).
     */
    fun canReorder(groupId: String) = groupId != ChannelGroup.SEARCH && groupId != ChannelGroup.RECENT &&
        (settings.value.channelSort == ChannelSort.PLAYLIST || isOwnList(groupId))

    private fun isOwnList(groupId: String) =
        groupId == ChannelGroup.FAVORITES || groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)

    /**
     * Before the first hand move in Favorites / your own group while Name or Number sort is on:
     * save the order on screen as yours, so the move starts from what you see, and keep it from then on.
     */
    private suspend fun keepShownOrder(groupId: String) {
        if (settings.value.channelSort == ChannelSort.PLAYLIST || groupId in userState.value.ownOrderLists) return
        val shown = channelsInGroup(groupId).map { it.key }
        if (groupId == ChannelGroup.FAVORITES) prefs.setFavoritesOrder(shown) else prefs.setCustomGroupOrder(groupId, shown)
        prefs.markOwnOrder(groupId)
    }

    /** "Sort by name (A–Z)" on Favorites / your own group: saves that order as the list's own. */
    fun sortListByName(groupId: String) = viewModelScope.launch {
        if (!isOwnList(groupId)) return@launch
        val keys = ChannelNameSort.sort(channelsInGroup(groupId)).map { it.key }
        if (groupId == ChannelGroup.FAVORITES) prefs.setFavoritesOrder(keys) else prefs.setCustomGroupOrder(groupId, keys)
        prefs.markOwnOrder(groupId)
    }

    /**
     * A channel moved one place takes the number of the place it moves to, and the channel it passes takes
     * the number it leaves (so the numbers keep following the order). Not with "Number channels 1, 2, 3 in
     * each group", which numbers by position already.
     */
    fun swapChannelNumbers(a: LiveChannel, b: LiveChannel) {
        if (settings.value.sequentialNumbers) return
        viewModelScope.launch {
            val all = repository.channels.value
            val originalA = all.firstOrNull { it.key == a.key }?.number
            val originalB = all.firstOrNull { it.key == b.key }?.number
            prefs.setChannelNumbers(mapOf(
                a.key to b.number.takeIf { it != originalA },
                b.key to a.number.takeIf { it != originalB },
            ))
        }
    }

    fun saveOrder(groupId: String, keys: List<String>) = viewModelScope.launch {
        if (isOwnList(groupId) && settings.value.channelSort != ChannelSort.PLAYLIST) prefs.markOwnOrder(groupId)
        when {
            groupId == ChannelGroup.FAVORITES -> prefs.setFavoritesOrder(keys)
            groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) -> prefs.setCustomGroupOrder(groupId, keys)
            else -> prefs.setChannelOrder(groupId, keys)
        }
    }

    /** Copy to a playlist group, or add to one of your own groups. */
    fun copyToGroup(groupId: String, channel: LiveChannel) = viewModelScope.launch {
        if (groupId.startsWith(ChannelGroup.CUSTOM_PREFIX)) prefs.addToCustomGroup(groupId, channel.key)
        else prefs.copyChannel(groupId, channel.key)
    }

    /** True if [channel] is only in [groupId] because it was copied there. */
    fun isCopyIn(groupId: String, channel: LiveChannel): Boolean =
        channel.groupId != groupId && (channel.key in userState.value.channelCopies[groupId].orEmpty() ||
            ChannelPlacement.keyFor(channel.key, groupId) in userState.value.channelCopies[groupId].orEmpty())

    fun removeCopy(groupId: String, channel: LiveChannel) = viewModelScope.launch {
        prefs.removeChannelCopy(groupId, channel.key)
    }

    /** Groups a channel can be copied to (yours and the playlist's), minus the one it's in. */
    fun copyTargets(channel: LiveChannel): List<ChannelGroup> =
        uiState.value.groups.filter { g ->
            !g.special && g.id != channel.groupId &&
                (g.id.startsWith(ChannelGroup.CUSTOM_PREFIX) ||
                    ChannelPlacement.keyFor(channel.key, g.id) !in userState.value.channelCopies[g.id].orEmpty())
        }

    /** The channel before this one. None while it is in a group that needs the PIN. */
    fun previousChannel(): LiveChannel? =
        uiState.value.resolvePreviousChannel(userState.value.previousChannelKey, ::channelByKey)
            ?.takeUnless { channelNeedsPin(it, settings.value, userState.value) }

    /** The channel to start in the preview when Live TV opens ("Resume last channel in preview"). */
    suspend fun resumeCandidate(): LiveChannel? {
        val s = prefs.currentSettings()
        if (!s.resumeLastInPreview || !s.showPreview) return null
        val profile = prefs.currentProfile
        val key = prefs.userState.first().lastChannelKey ?: return null
        val channels = withTimeoutOrNull(15_000) {
            channelStore.allDisplayChannels.first { list -> list.any { it.key == key } }
        } ?: return null
        val channel = channels.firstOrNull { it.key == key } ?: return null
        if (!lastChannelAllowed(channel, profile) || skipCrashed(key)) return null
        return channel
    }

    /**
     * The app closed while [key] was starting last time: don't start it by itself again (a
     * channel that freezes the app would otherwise close it every time Live TV opens).
     */
    private fun skipCrashed(key: String): Boolean {
        if (playback.crashedWhileStarting != key) return false
        if (session.crashNoticeShown) return true
        session.crashNoticeShown = true
        val name = displayChannels.value.firstOrNull { it.key == key }?.name ?: string(R.string.iptv_guide_last_channel)
        com.nuvio.tv.livetv.record.LiveTvNotice.show(string(R.string.iptv_guide_closed_while_starting, name))
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Start-up: the app closed while $name was starting last time; not starting it by itself")
        return true
    }

    /** The last watched channel, once each time the app is opened, when "Start in Full Screen" is on. */
    internal suspend fun autoPlayCandidate(waitForChannelsMs: Long = 15_000L, consumeOnMiss: Boolean = true): LiveChannel? {
        val open = LiveTvAppOpens.count
        if (session.autoPlayedForOpen == open) return null
        if (consumeOnMiss) session.autoPlayedForOpen = open
        val profile = prefs.currentProfile
        if (!prefs.currentSettings().autoPlayLastChannel) return null
        val key = prefs.userState.first().lastChannelKey ?: return null
        val channels = withTimeoutOrNull(waitForChannelsMs) {
            repository.channels.first { it.isNotEmpty() }
        } ?: return null
        val source = channels.firstOrNull { it.key == key } ?: return null
        if (!consumeOnMiss && !repository.startupChannelIsCurrent(source)) return null
        val channel = displayChannels.value.firstOrNull { it.key == key } ?: source
        if (!lastChannelAllowed(channel, profile, fullscreen = true)) return null
        session.autoPlayedForOpen = open
        if (skipCrashed(key)) return null
        return channel
    }

    private suspend fun lastChannelAllowed(channel: LiveChannel, profile: Int, fullscreen: Boolean = false): Boolean {
        val settings = prefs.currentSettings()
        val user = prefs.userState.first()
        val configured = if (fullscreen) settings.autoPlayLastChannel else settings.resumeLastInPreview && settings.showPreview
        return configured && prefs.currentPlaylists().any { it.id == channel.sourceId && it.liveEnabled && !it.sportsOnly } &&
            prefs.currentProfile == profile && user.lastChannelKey == channel.key &&
            liveTvChannelVisibility(listOf(channel), user, settings).visible.isNotEmpty()
    }
}

/** Hidden channels and playlists this profile doesn't show stay out of the player's lists. */
internal fun shownInPanel(ch: LiveChannel, user: LiveUserState): Boolean =
    ch.key !in user.hiddenChannels && ChannelPlacement.baseKeyOf(ch.key) !in user.hiddenChannels &&
        !user.hidesPlaylistOf(ch)

/** The most channels one Channel Row list shows (a huge group would otherwise mean thousands of tiles). */
private const val ROW_LIST_MAX = 300

/** How far past the end of a show a catch-up replay keeps going (into the next shows). */
private const val CONTINUE_MS = 3L * 60 * 60 * 1000

/** How long a replay waits for the server's time zone before playing without it. */
private const val ZONE_WAIT_MS = 5_000L
/** Playlists already told this run that their server's time zone is unknown (one notice each). */
private val zoneWarned: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/** A TMDB 24/7 match as the show info the guide's panels already know how to show. */
private fun com.nuvio.tv.livetv.data.LiveTv247Matcher.Match.toMeta() = com.nuvio.tv.domain.model.MetaPreview(
    id = "tmdb247:" + kind + ":" + title,
    type = when (kind) {
        "series" -> com.nuvio.tv.domain.model.ContentType.SERIES
        "movie", "collection" -> com.nuvio.tv.domain.model.ContentType.MOVIE
        else -> com.nuvio.tv.domain.model.ContentType.UNKNOWN
    },
    name = title,
    poster = poster,
    posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
    background = backdrop,
    logo = null,
    description = overview,
    releaseInfo = year,
    imdbRating = rating,
    genres = emptyList()
)

/** How long catch-up sticks to TS on a provider whose HLS replays failed, before trying HLS again. */
private const val HLS_RETRY_MS = 24L * 3_600_000L

/**
 * A channel's name without what differs between copies of the same channel: a country or
 * provider prefix ("US: ", "UK | "), bracketed notes and quality or backup words ("HD", "4K",
 * "Backup", "FHD"…). "US: ESPN HD" and "ESPN (Backup)" both give "espn".
 */
// Made once (making a pattern is slow; this runs for every channel in the list).
private val BACKUP_PREFIX = Regex("""^\s*[a-z]{2,4}\s*[:|]\s*""")
private val BACKUP_PREFIX_DASH = Regex("""^\s*[a-z]{2,3}\s+-\s+""")
private val BACKUP_BRACKETS = Regex("""[\[(][^\])]*[\])]""")
// Sound layout written in the name ("5.1", "7.1", "2.0"): left in, it would read as part of the name.
private val BACKUP_AUDIO = Regex("""(?<![\d.])[257]\.[01](?![\d.])""")
private fun backupNoise(resolutions: String) =
    Regex("""\b(hd|fhd|uhd|sd|4k|8k|hevc|h\.?26[45]|$resolutions|\d{2}\s?fps|backup|bkp|bk|alt|alternate|raw|ᴴᴰ)\b""")
private val BACKUP_NOISE = backupNoise("1080[pi]?|720p?|2160p?")
private val BACKUP_QUALITY_4K = Regex("""\b(4k|uhd|2160p?)\b""")
private val BACKUP_QUALITY_FHD = Regex("""\b(fhd|1080[pi]?)\b""")
private val BACKUP_QUALITY_HD = Regex("""\b(hd|720p?)\b""")
private val BACKUP_QUALITY_SD = Regex("""\bsd\b""")

/** The quality written in a channel's name ("4K", "FHD", "HD", "SD"), or null. */
internal fun backupQuality(name: String, matchers: ChannelNameMatchers? = null): String? {
    val n = name.lowercase()
    fun contains(pattern: Regex) = matchers?.forText(pattern, n)?.find() ?: pattern.containsMatchIn(n)
    return when {
        contains(BACKUP_QUALITY_4K) -> "4K"
        contains(BACKUP_QUALITY_FHD) -> "FHD"
        contains(BACKUP_QUALITY_HD) || n.contains("ᴴᴰ") -> "HD"
        contains(BACKUP_QUALITY_SD) -> "SD"
        else -> null
    }
}

// Spaces left out, so providers that write it "itv1" and "itv 1" still count as the same channel.
internal fun backupName(name: String): String = normalizeBackupName(name) { pattern, value, replacement ->
    pattern.replace(value, replacement)
}

/** One set of matchers for a background index build. Matchers belong to this worker. */
internal fun backupNameNormalizer(): (String) -> String {
    val matchers = ChannelNameMatchers()
    return { name ->
        normalizeBackupName(name) { pattern, value, replacement ->
            matchers.forText(pattern, value).replaceAll(replacement)
        }
    }
}

private inline fun normalizeBackupName(name: String, replace: (Regex, String, String) -> String): String {
    var s = name.lowercase()
    if (plainStationLabel(s)) return s.replace(" ", "")
    if (':' in s || '|' in s) s = replace(BACKUP_PREFIX, s, "")
    if ('-' in s) s = replace(BACKUP_PREFIX_DASH, s, "")
    if ('[' in s || '(' in s) s = replace(BACKUP_BRACKETS, s, " ")
    if ('.' in s) s = replace(BACKUP_AUDIO, s, " ")
    s = replace(BACKUP_NOISE, s, " ")
    return s.filter { it.isLetterOrDigit() }
}

private val STATION_NOTE = Regex("""[\[(]([^\])]*)[\])]""")

/** The call sign or region in brackets ("FOX (WNYW)" -> "wnyw"), not quality notes like "(HD)". */
internal fun stationNote(name: String): String? =
    STATION_NOTE.findAll(name.lowercase()).map { it.groupValues[1].trim() }
        .firstOrNull { it.isNotBlank() && backupName(it).isNotBlank() }

/** A filtered catalog with zero matches is a real result. An initial empty emission is not. */
internal fun retireGuideSnapshot(
    fromCatalog: Boolean, hasSources: Boolean, loadedOnce: Boolean, hasCatalog: Boolean,
    currentGroup: Boolean,
) = !hasSources || (loadedOnce && !hasCatalog) || (fromCatalog && currentGroup)

/** Whether locking [groupId] closes it to [playing] right now (its own group, or the one it was copied into). */
internal fun lockStopsPlaying(playing: LiveChannel, groupId: String, s: LiveTvSettings): Boolean =
    (playing.groupId == groupId || ChannelPlacement.groupOf(playing.key) == groupId) &&
        com.nuvio.tv.livetv.parental.ParentalControls.isLocked(
            groupId, playing.group, s, setOf(groupId)
        )

/** The parts of the saved user state that [buildUi] reads; keep in step with it. */
internal fun sameForLiveTvLists(a: LiveUserState, b: LiveUserState): Boolean =
    a.favorites == b.favorites && a.recent == b.recent &&
        a.hiddenChannels == b.hiddenChannels && a.hiddenGroups == b.hiddenGroups &&
        a.hiddenPlaylists == b.hiddenPlaylists &&
        a.lockedGroups == b.lockedGroups && a.customGroups == b.customGroups &&
        a.channelOrder == b.channelOrder && a.groupOrder == b.groupOrder &&
        a.channelCopies == b.channelCopies && a.favoriteGroups == b.favoriteGroups &&
        a.ownOrderLists == b.ownOrderLists &&
        // A copy spot's own rename/number/logo changes only its row (the original's list is unchanged).
        a.channelNames == b.channelNames && a.channelNumbers == b.channelNumbers && a.channelLogos == b.channelLogos

/** The guide's groups and the channels of [groupIdRaw], from your saved choices (also used by Home's row). */
internal fun buildUi(
    channels: List<LiveChannel>,
    user: LiveUserState,
    s: LiveTvSettings,
    groupIdRaw: String?,
    query: String,
    hasSrc: Boolean,
    /**
     * Home row: the asked-for group or nothing. Favorites / Recently watched work even when
     * hidden from the guide's group list, and a group that's gone shows no channels instead
     * of falling back to All channels (thousands of cards on the home screen).
     */
    exactGroup: Boolean = false,
    stations: GuideStations? = null,
    /** For the special groups' names in the app's language; null keeps the English names. */
    context: Context? = null
): LiveTvUiState = prepareGuideLists(channels, user, s, stations, context).select(groupIdRaw, query, hasSrc, exactGroup, emptySet())

/** How far ahead the guide's search looks for shows with the searched name. */
private const val GUIDE_SEARCH_SHOWS_AHEAD_MS = 24L * 60 * 60 * 1000

internal fun interface GuideLists {
    /** [showKeys]: channels kept in search results because a show on them matches the search. */
    fun select(groupId: String?, query: String, hasSources: Boolean, exactGroup: Boolean, showKeys: Set<String>): LiveTvUiState
}

/** Prepare the lineup once while the user's group or search selection moves over it. */
internal fun prepareGuideLists(
    channels: List<LiveChannel>,
    user: LiveUserState,
    s: LiveTvSettings,
    stations: GuideStations? = null,
    /** For the special groups' names in the app's language; null keeps the English names. */
    context: Context? = null,
    placementSources: List<LiveChannel> = channels,
    placementCoverage: Map<String, Boolean> = emptyMap(),
): GuideLists {
    val visibility = liveTvChannelVisibility(channels, user, s)
    val notHidden = visibility.notHidden
    val shown = visibility.shown
    val lockedIds = visibility.lockedIds
    val visible = visibility.visible
    val favoriteAndRecent = (user.favorites + user.recent).toHashSet()
    val byKey = HashMap<String, LiveChannel>()
    if (favoriteAndRecent.isNotEmpty()) {
        for (channel in visible) if (channel.key in favoriteAndRecent) byKey[channel.key] = channel
    }
    // Every channel from a playlist this profile shows, for building copy spots: a spot can
    // show even when the channel's own group (or its home spot) is hidden.
    // Index only the keys these lists can refer to, including channels in hidden groups.
    val pool by lazy(LazyThreadSafetyMode.NONE) {
        val referenced = user.favorites.mapTo(HashSet(), ChannelPlacement::baseKeyOf)
        user.customGroups.forEach { group -> group.channelKeys.mapTo(referenced, ChannelPlacement::baseKeyOf) }
        user.channelCopies.values.forEach { copies -> copies.mapTo(referenced, ChannelPlacement::baseKeyOf) }
        val found = HashMap<String, LiveChannel>()
        if (referenced.isNotEmpty()) {
            for (channel in channels) {
                if (channel.key in referenced && !user.hidesPlaylistOf(channel)) found[channel.key] = channel
            }
        }
        found
    }
    // A copy with its own guide can pass the filter even when its base feed has no listings.
    val placementPool by lazy(LazyThreadSafetyMode.NONE) {
        val eligible = placementCoverage.asSequence().filter { it.value }.map { ChannelPlacement.baseKeyOf(it.key) }.toHashSet()
        if (eligible.isEmpty()) emptyMap()
        else placementSources.asSequence().filter { channel ->
            channel.key in eligible && !user.hidesPlaylistOf(channel) &&
                !com.nuvio.tv.livetv.parental.ParentalControls.isLocked(channel.groupId, channel.group, s, user.lockedGroups)
        }.associateBy { it.key }
    }
    fun placementBase(key: String): LiveChannel? {
        val base = ChannelPlacement.baseKeyOf(key)
        return when (placementCoverage[key]) {
            true -> pool[base] ?: placementPool[base]
            false -> null
            null -> pool[base]
        }
    }
    // A favorite stays in Favorites when its group is hidden (hiding a group only hides the
    // group, like your own groups). Hidden channels and parental-locked groups still keep it out.
    val favorites = user.favorites.mapNotNull { k ->
        if (k in user.hiddenChannels) return@mapNotNull null
        if (ChannelPlacement.isPlacement(k)) {
            val base = placementBase(k) ?: return@mapNotNull null
            val g = ChannelPlacement.groupOf(k)
            if (g in lockedIds || base.groupId in lockedIds || base.key in user.hiddenChannels) null
            else com.nuvio.tv.livetv.model.placedChannel(base, k, user)
        } else byKey[k] ?: pool[k]?.takeIf { it.groupId !in lockedIds }
    }
    val recent = user.recent.mapNotNull { byKey[it] }

    fun sorted(list: List<LiveChannel>): List<LiveChannel> = sortLiveTvChannels(list, s.channelSort)
    // Needed for search/zapping in every result. All channels can share it; favorites/custom
    // lists keep their own stable tie ordering. PLAYLIST still returns visible directly.
    val sortedVisible = sorted(visible)

    /**
     * With Playlist order, your order from "Reorder channels" wins. A channel you haven't placed
     * (one that was hidden when you reordered, or a new one) goes right after the channel above
     * it in the normal order, not at the bottom of the group. Name (A–Z) and Channel number sort
     * every group, reordered ones included (the saved order comes back with Playlist order).
     */
    fun ordered(groupId: String, list: List<LiveChannel>): List<LiveChannel> {
        val order = user.channelOrder[groupId]?.takeIf { s.channelSort == ChannelSort.PLAYLIST }
            ?: return if (list === visible) sortedVisible else sorted(list)
        val byKeyHere = list.associateBy { it.key }
        val placed = order.mapNotNull { byKeyHere[it] }.distinctBy { it.key }
        val placedKeys = placed.mapTo(HashSet()) { it.key }
        if (placedKeys.size == list.size) return placed
        // Each unplaced channel waits behind the nearest placed channel above it.
        val behind = HashMap<String?, MutableList<LiveChannel>>()
        var above: String? = null
        for (c in if (list === visible) sortedVisible else sorted(list)) {
            if (c.key in placedKeys) above = c.key else behind.getOrPut(above) { ArrayList() } += c
        }
        val out = ArrayList<LiveChannel>(list.size)
        behind[null]?.let { out += it }
        for (p in placed) {
            out += p
            behind[p.key]?.let { out += it }
        }
        return out
    }

    /** A playlist group's own channels plus channels copied into it (each copy its own spot). */
    fun groupChannels(groupId: String): List<LiveChannel> {
        val own = visible.filter { it.groupId == groupId }
        val ownKeys = own.mapTo(HashSet()) { it.key }
        val copies = user.channelCopies[groupId].orEmpty().mapNotNull { spot ->
            if (spot in user.hiddenChannels) return@mapNotNull null
            val base = placementBase(spot) ?: return@mapNotNull null
            // A locked (parental) or hidden home group still keeps its channels out, copy spots
            // included, as before: hiding a group hides that group's channels everywhere.
            if (base.key in ownKeys || base.groupId in lockedIds || base.groupId in user.hiddenGroups) null else com.nuvio.tv.livetv.model.placedChannel(base, spot, user)
        }
        return own + copies
    }

    fun countRows(list: List<LiveChannel>): Int {
        if (stations == null || list.size < 2) return list.size
        val keys = MutableScatterSet<String>(list.size)
        for (channel in list) keys.add(stations.station(channel.key))
        return keys.size
    }
    // The special groups' names, in the app's language when a context was given.
    val localized = context?.withAppLocale()
    fun groupTitle(resId: Int, fallback: String): String = localized?.getString(resId) ?: fallback
    val groups = mutableListOf<ChannelGroup>()
    groups += ChannelGroup(ChannelGroup.SEARCH, groupTitle(R.string.nav_search, "Search"), 0, special = true)
    if (s.showFavoritesGroup) groups += ChannelGroup(ChannelGroup.FAVORITES, groupTitle(R.string.home_rows_pick_favorites, "Favorites"), countRows(favorites), special = true)
    if (s.showRecentGroup) groups += ChannelGroup(ChannelGroup.RECENT, groupTitle(R.string.home_rows_pick_recent, "Recently watched"), countRows(recent), special = true)
    if (s.showAllChannelsGroup) groups += ChannelGroup(ChannelGroup.ALL, groupTitle(R.string.iptv_settings_all_channels, "All channels"), countRows(visible), special = true)

    // Your own groups first, then the playlist's groups, then the saved order on top.
    val regular = mutableListOf<ChannelGroup>()
    val custom = user.customGroups
        .filter { it.id !in user.hiddenGroups }
        .map { g -> ChannelGroup(g.id, g.name, if (stations == null) g.channelKeys.count { spot -> placementBase(spot)?.let { it.groupId !in lockedIds } == true && spot !in user.hiddenChannels } else countRows(g.channelKeys.mapNotNull { spot -> placementBase(spot)?.takeIf { it.groupId !in lockedIds }?.let { com.nuvio.tv.livetv.model.placedChannel(it, spot, user) } }.filter { it.key !in user.hiddenChannels }), locked = g.id in lockedIds) }
    regular += custom
    class PlaylistGroup(val title: String, val sourceId: String, var count: Int = 0)

    val playlistGroups = LinkedHashMap<String, PlaylistGroup>()
    val playlistIndex = HashMap<String, Int>()
    val groupStations = if (stations != null) HashMap<String, MutableScatterSet<String>>() else null
    shown.forEach { c ->
        playlistIndex.getOrPut(c.sourceId) { playlistIndex.size }
        if (stations != null && !groupStations!!.getOrPut(c.groupId) { MutableScatterSet() }.add(stations.station(c.key))) return@forEach
        playlistGroups.getOrPut(c.groupId) { PlaylistGroup(c.group, c.sourceId) }.count++
    }
    // Each playlist's groups in the provider's own order where it gave one (Xtream logins),
    // not the order their channels happen to come in. Groups it didn't name follow.
    val providerRanks = com.nuvio.tv.livetv.model.PlaylistGroupOrder.ranks
    val playlistGroupList = if (providerRanks.isEmpty()) playlistGroups.entries.toList()
    else playlistGroups.entries.sortedWith(
        compareBy({ playlistIndex[it.value.sourceId] ?: Int.MAX_VALUE }, { providerRanks[it.key] ?: Int.MAX_VALUE })
    )
    playlistGroupList.forEach { (id, group) ->
        val copied = user.channelCopies[id].orEmpty().count { spot ->
            val base = placementBase(spot)
            base != null && base.groupId != id && base.groupId !in lockedIds && base.groupId !in user.hiddenGroups && spot !in user.hiddenChannels &&
                (stations == null || groupStations!!.getValue(id).add(stations.station(base.key)))
        }
        regular += ChannelGroup(id, group.title, group.count + copied, sourceId = group.sourceId, locked = id in lockedIds)
    }
    val orderIndex = user.groupOrder.withIndex().associate { (i, id) -> id to i }
    // Playlists in their own order (your own groups first), for keeping each playlist's
    // groups together when sorting by name.
    val orderedRegular = when (s.groupSort) {
        // As the playlist lists them (your own groups first).
        "playlist" -> regular
        // A–Z, kept per playlist when playlist headings are on.
        "name" -> regular.sortedWith(
            compareBy<ChannelGroup>(
                { g -> if (g.sourceId == null) -1 else if (s.groupPlaylistHeadings) playlistIndex[g.sourceId] ?: Int.MAX_VALUE else 0 },
                { g -> g.title.lowercase() }
            )
        )
        // More automatic orders (Category options > Sort categories): Z–A, by size, by country, by type.
        "name_desc", "size", "size_asc", "region", "type" -> com.nuvio.tv.livetv.model.GroupSorting.sort(
            s.groupSort, regular,
            lead = { g -> if (g.sourceId == null) -1 else if (s.groupPlaylistHeadings) playlistIndex[g.sourceId] ?: Int.MAX_VALUE else 0 },
            regionOf = { t -> com.nuvio.tv.livetv.mui.MuiFlags.detect(t) },
        ) ?: regular
        // Your order (Reorder groups). A group you haven't placed yet (e.g. one just added in
        // the playlist) goes right after the group above it in the playlist.
        else -> if (orderIndex.isEmpty()) regular else {
            val result = regular.filter { it.id in orderIndex }.sortedBy { orderIndex[it.id] }.toMutableList()
            regular.forEachIndexed { i, g ->
                if (g.id !in orderIndex) {
                    val above = if (i > 0) result.indexOfFirst { it.id == regular[i - 1].id } else -1
                    result.add(above + 1, g)
                }
            }
            result
        }
    }
    // Favorite groups (starred from the group menu) go first, in the order above.
    val pinned = if (user.favoriteGroups.isEmpty()) orderedRegular else {
        val (fav, rest) = orderedRegular.partition { it.id in user.favoriteGroups }
        fav.map { it.copy(favorite = true) } + rest
    }
    groups += pinned

    val defaultGroupId = when {
        s.showAllChannelsGroup -> ChannelGroup.ALL
        pinned.isNotEmpty() -> pinned.first().id
        s.showFavoritesGroup -> ChannelGroup.FAVORITES
        else -> ChannelGroup.ALL
    }
    val allRows by lazy(LazyThreadSafetyMode.NONE) { stations?.rows(sortedVisible) }
    val orderableGroupIds = pinned.map { it.id }
    return GuideLists { groupIdRaw, query, hasSrc, exactGroup, showKeys ->
        val groupId = when {
            exactGroup -> groupIdRaw ?: ""
            // The shared session can outlive the guide's search text on a trip through Home.
            groupIdRaw == ChannelGroup.SEARCH && query.isBlank() -> defaultGroupId
            else -> groupIdRaw?.takeIf { id -> groups.any { it.id == id } } ?: defaultGroupId
        }
        val rawList = when {
            groupId == ChannelGroup.ALL && s.showAllChannelsGroup -> ordered(ChannelGroup.ALL, visible)
            // Favorites follow Name / Number sort, until you move a channel in them by hand:
            // from then on they keep your order (picking a sort again in Settings undoes that).
            groupId == ChannelGroup.FAVORITES -> if (groupId in user.ownOrderLists) favorites else sorted(favorites)
            groupId == ChannelGroup.RECENT -> recent
            groupId == ChannelGroup.SEARCH -> {
                val q = query.trim()
                if (q.isEmpty()) emptyList() else {
                    // Channels whose name or number matches first, then channels showing a matching show.
                    val byName = visible.filter { it.name.contains(q, ignoreCase = true) || it.number.toString() == q }
                    val named = byName.mapTo(HashSet()) { it.key }
                    sorted(byName) + sorted(visible.filter { it.key !in named && it.key in showKeys })
                }
            }
            groupId in lockedIds -> emptyList()
            groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
                // Your own groups work like Favorites: sorted, or your order once you've moved one.
                (user.customGroups.firstOrNull { it.id == groupId }?.channelKeys
                    ?.mapNotNull { spot -> placementBase(spot)?.takeIf { it.groupId !in lockedIds }?.let { com.nuvio.tv.livetv.model.placedChannel(it, spot, user) } }
                    ?.filter { it.key !in user.hiddenChannels }.orEmpty())
                    .let { if (groupId in user.ownOrderLists) it else sorted(it) }
            else -> ordered(groupId, groupChannels(groupId)).distinctBy { it.key }
        }
        val selectedRows = if (rawList === sortedVisible) allRows else stations?.rows(rawList)
        val guideList = selectedRows?.channels ?: rawList
        // TiviMate's number override: 1, 2, 3… in the order the group shows them.
        val list = if (s.sequentialNumbers && groupId != ChannelGroup.SEARCH) {
            guideList.mapIndexed { i, c -> if (c.number == i + 1) c else c.copy(number = i + 1) }
        } else guideList
        LiveTvUiState(
            groups = groups,
            selectedGroupId = groupId,
            channels = list,
            stations = stations, selectedRows = selectedRows, allRows = allRows,
            ungroupedChannels = if (stations == null) list else rawList,
            allVisibleChannels = sortedVisible,
            hasSources = hasSrc,
            searchQuery = query,
            orderableGroupIds = orderableGroupIds,
            customGroups = custom,
            defaultGroupId = defaultGroupId
        )
    }
}

/**
 * The channel [dir] steps from [key] in [list] (wrapping round). When [key] isn't in [list]: the
 * one [dir] steps from [widerKey] in [wider] instead, and only without that [list]'s first channel.
 */
internal fun zapTarget(
    list: List<LiveChannel>, key: String?, dir: Int,
    wider: List<LiveChannel> = emptyList(), widerKey: String? = key
): LiveChannel? {
    if (list.isEmpty()) return null
    fun spot(channels: List<LiveChannel>, k: String?): Int {
        if (k == null) return -1
        val found = channels.indexOfFirst { it.key == k }
        // Playing from one spot, zapping in another spot's group: start from that channel's spot here.
        return if (found >= 0) found else channels.indexOfFirst { ChannelPlacement.baseKeyOf(it.key) == ChannelPlacement.baseKeyOf(k) }
    }
    val idx = spot(list, key)
    if (idx >= 0) return list[Math.floorMod(idx + dir, list.size)]
    val other = spot(wider, widerKey)
    return if (other >= 0) wider[Math.floorMod(other + dir, wider.size)] else list[0]
}

internal fun LiveTvUiState.resolvePreviousChannel(key: String?, lookup: (String) -> LiveChannel?): LiveChannel? {
    if (key == null) return null
    // History stores the original feed. Reuse its visible copy so the guide can
    // find the same row again, including its custom name and group numbering.
    if (selectedGroupId.startsWith(ChannelGroup.CUSTOM_PREFIX)) {
        val spot = ChannelPlacement.keyFor(key, selectedGroupId)
        channels.firstOrNull { it.key == spot || it.key == key }?.let { return it }
    }
    return lookup(key)
}

internal fun channelInGroup(channel: LiveChannel, groupId: String, user: LiveUserState): Boolean = when {
    groupId == ChannelGroup.ALL -> true
    groupId == ChannelGroup.FAVORITES -> channel.key in user.favorites
    groupId == ChannelGroup.RECENT -> channel.key in user.recent
    groupId.startsWith(ChannelGroup.CUSTOM_PREFIX) ->
        user.customGroups.firstOrNull { it.id == groupId }?.channelKeys?.let { keys ->
            channel.key in keys || ChannelPlacement.keyFor(channel.key, groupId) in keys
        } == true
    else -> channel.groupId == groupId || channel.key in user.channelCopies[groupId].orEmpty() ||
        ChannelPlacement.keyFor(channel.key, groupId) in user.channelCopies[groupId].orEmpty()
}
