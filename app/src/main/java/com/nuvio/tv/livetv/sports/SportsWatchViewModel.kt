package com.nuvio.tv.livetv.sports

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.livetv.data.LiveTvChannelStore
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.parental.ParentalControls
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** A small Sports source/permission adapter shared by the single-player strip and pane screen. */
@HiltViewModel
class SportsWatchViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SportsRepository,
    private val channels: LiveTvChannelStore,
    preferences: LiveTvPreferences,
    addons: AddonRepository,
    private val profiles: ProfileManager,
    private val selection: SportsWatchSelection,
) : ViewModel() {
    val settings = repo.settings
    val follows = repo.follows

    /** Today's games with their latest scores (the game panel's live table counts the live ones in). */
    val events: StateFlow<List<SportsEvent>> = repo.events

    /** The game panel over the video: the game's details, scoring and its league's table. */
    suspend fun extras(ev: SportsEvent): GameExtras? = if (profileStillCurrent()) repo.gameExtras(ev) else null
    suspend fun heldExtras(ev: SportsEvent): SportsRepository.HeldExtras? = if (profileStillCurrent()) repo.heldExtras(ev) else null
    suspend fun scoringPlays(ev: SportsEvent): List<ScoringPlay> = if (profileStillCurrent()) repo.scoringPlays(ev) else emptyList()
    suspend fun table(leagueId: String, force: Boolean = false): Standings? = if (profileStillCurrent()) repo.standings(leagueId, force) else null

    /** Add-ons that give live game streams, for the gear panel's Backups & game channels page. */
    suspend fun liveStreamAddonNames(): List<String> = repo.liveStreamAddonNames()
    val currentProfile: StateFlow<Int> = profiles.activeProfileId
    private val openingProfile = currentProfile.value
    private val leases = ConcurrentHashMap.newKeySet<SportsViewingLease>()

    private data class PermissionSnapshot(
        val playlist: List<LiveChannel>,
        val matches: Map<String, List<ChannelMatch>>,
        val rules: SportsWatchRules,
        val allowed: Map<String, LiveChannel>,
    )

    // Keep the small revocation inputs separate from the background channel projection.
    // Native permission checks read this eager value even while a large list is rebuilding.
    private val rules: StateFlow<SportsWatchRules?> = combine(
        preferences.userState.distinctUntilChanged { a, b ->
            a.hiddenChannels == b.hiddenChannels && a.hiddenGroups == b.hiddenGroups &&
                a.hiddenPlaylists == b.hiddenPlaylists && a.lockedGroups == b.lockedGroups
        },
        preferences.settings.distinctUntilChanged { a, b ->
            a.parentalPin == b.parentalPin && a.lockAdultContent == b.lockAdultContent
        },
        settings.distinctUntilChanged { a, b ->
            a.showInSidebar == b.showInSidebar && a.hiddenLeagues == b.hiddenLeagues && a.includeHiddenGroups == b.includeHiddenGroups &&
                a.eventChannels == b.eventChannels && a.networkChannels == b.networkChannels &&
                a.teamChannels == b.teamChannels && a.leagueChannels == b.leagueChannels
        },
        addons.getInstalledAddons().map { installed ->
            installed.enabledAddons().mapTo(HashSet()) {
                "addon:${Integer.toHexString(it.baseUrl.hashCode())}:"
            } as Set<String>
        }.distinctUntilChanged(),
        ParentalControls.unlocked,
    ) { user, live, sports, enabled, unlocked -> SportsWatchRules(user, live, sports, enabled, unlocked) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val permissions: StateFlow<PermissionSnapshot?> = combine(
        channels.allDisplayChannels, repo.matches, rules, currentProfile, profiles.activeProfileReady,
    ) { playlist, matched, currentRules, profile, profileReady ->
        if (!profileReady || currentRules == null || !SportsWatchPolicy.sameProfile(openingProfile, profile)) null
        else PermissionSnapshot(playlist, matched, currentRules,
            SportsWatchPolicy.allowedChannels(playlist, matched, currentRules))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Includes manual hidden-group Sports selections and installed Sports-addon sources. */
    val allowedChannels: StateFlow<List<LiveChannel>> = combine(permissions, currentProfile) { snapshot, profile ->
        if (snapshot == null || !SportsWatchPolicy.sameProfile(openingProfile, profile)) emptyList()
        else snapshot.allowed.values.toList()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val clock = flow {
        while (true) { emit(System.currentTimeMillis()); delay(15_000L) }
    }

    /** Scores or channel matching are being worked on right now (Multiview shows "Loading games" meanwhile). */
    val busy: StateFlow<Boolean> = combine(repo.loading, repo.matching) { a, b -> a || b }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    internal val games: StateFlow<List<SportsWatchGame>> = combine(
        repo.events, permissions, clock, currentProfile,
    ) { events, snapshot, now, profile ->
        if (snapshot == null || !SportsWatchPolicy.sameProfile(openingProfile, profile)) emptyList()
        else SportsWatchPolicy.games(events, snapshot.matches, snapshot.allowed, snapshot.rules.sports, now)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private data class PageInputs(
        val events: List<SportsEvent>, val known: List<SportsEvent>, val follows: SportsFollows,
        val settings: SportsSettings, val selection: SportsWatchPageSelection?,
    )

    private val pageInputs = combine(repo.events, repo.known, repo.follows, settings, selection.current) {
        events, known, follows, sports, selected -> PageInputs(events, known, follows, sports, selected)
    }

    /** Preserve the page's selected filter and arranged rows, dropping results and distant games. */
    internal val rows: StateFlow<List<SportsWatchRow>> = combine(
        pageInputs, permissions, clock, currentProfile,
    ) { input, snapshot, now, profile ->
        if (snapshot == null || !SportsWatchPolicy.sameProfile(openingProfile, profile)) emptyList()
        else {
            val query = SportsWatchPolicy.pageQuery(input.selection, profile, input.follows)
            val page = SportsPageLists.build(repo, query, input.events, input.known, snapshot.matches,
                input.follows, input.settings, snapshot.playlist.isNotEmpty(), now)
            SportsWatchPolicy.rows(page, input.events, snapshot.matches, snapshot.allowed, input.settings, now, context)
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Multiview's filter chips, from the games that are on now or about to start. */
    internal val filters: StateFlow<List<SportsWatchFilter>> = combine(games, repo.follows, settings) { list, follows, sports ->
        SportsWatchPolicy.filters(list, follows, sports, context)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The chip that matches what the list shows now (the Sports page's filter, or the last chip picked). */
    internal val filterKey: StateFlow<String?> = combine(selection.current, currentProfile, repo.follows) { selected, profile, follows ->
        SportsWatchPolicy.filterKey(SportsWatchPolicy.pageQuery(selected, profile, follows))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Picking a chip: the list follows it until a filter is chosen on the Sports page again. */
    internal fun pickFilter(key: String) {
        if (profileStillCurrent()) selection.select(SportsWatchPolicy.filterQuery(key))
    }

    /** A game highlighted or picked here: its streams from your sports add-ons are looked for (see [SportsRepository.lookForLiveStreams]). */
    fun lookForStreams(eventId: String) {
        if (profileStillCurrent()) repo.lookForLiveStreams(eventId)
    }

    /** Resolve the requested broadcast at the press, or Sports' best allowed source when omitted. */
    fun resolve(eventId: String, channelKey: String? = null): ChannelMatch? {
        if (!profileStillCurrent()) return null
        val event = repo.events.value.firstOrNull { it.id == eventId } ?: return null
        val currentSettings = settings.value
        if (!currentSettings.showInSidebar || event.leagueId in currentSettings.hiddenLeagues ||
            !SportsWatchPolicy.liveEvent(event, System.currentTimeMillis())) return null
        val snapshot = permissions.value ?: return null
        val latestRules = (rules.value ?: return null).copy(
            sports = currentSettings, unlockedGroups = ParentalControls.unlocked.value)
        val matches = repo.matches.value[eventId].orEmpty()
        val saved = if (channelKey == null) repo.lastGameChannel(eventId) else null
        val ordered = if (saved == null) matches else matches.sortedByDescending { it.channel.key == saved }
        val match = SportsWatchPolicy.resolveMatch(ordered, channelKey) {
            freshSource(it, snapshot, latestRules)
        } ?: return null
        return match.takeIf {
            profileStillCurrent() && repo.matches.value[eventId].orEmpty()
                .any { current -> current.channel.key == match.channel.key } && mayPlay(match.channel)
        }
    }

    /** Only the open picker owns these live add-on results. They expire when it closes. */
    internal fun liveAddonsForEndedGame(ev: SportsEvent) = flow {
        val current = rules.first { it != null }
        if (!profileStillCurrent() || current == null || !current.sports.showInSidebar ||
            ev.leagueId in current.sports.hiddenLeagues || !SportsWatchPolicy.lookupOvertimeAddons(ev, System.currentTimeMillis())) {
            emit(emptyList())
            return@flow
        }
        val found = repo.liveAddonsForEndedGame(ev)
        emitAll(combine(rules, currentProfile, profiles.activeProfileReady) { _, _, _ ->
            found.filter { mayPlayEndedGameAddon(ev, it) }
        })
    }.flowOn(Dispatchers.Default)

    internal fun mayPlayEndedGameAddon(ev: SportsEvent, channel: LiveChannel): Boolean {
        val sports = settings.value
        val current = rules.value ?: return false
        return profileStillCurrent() && ev.leagueId !in sports.hiddenLeagues && "${ev.id}|${channel.key}" !in sports.blocked &&
            current.copy(sports = sports, unlockedGroups = ParentalControls.unlocked.value).permitsAddon(channel)
    }

    /** Also used inside native focus/resume callbacks, before the next Compose snapshot. */
    fun mayPlay(channel: LiveChannel): Boolean {
        if (!profileStillCurrent()) return false
        val snapshot = permissions.value ?: return false
        val latestRules = (rules.value ?: return false).copy(
            sports = settings.value, unlockedGroups = ParentalControls.unlocked.value)
        return freshSource(channel, snapshot, latestRules) == channel && profileStillCurrent()
    }

    private fun profileStillCurrent(): Boolean = profiles.activeProfileReady.value &&
        SportsWatchPolicy.sameProfile(openingProfile, currentProfile.value)

    private fun freshSource(
        candidate: LiveChannel,
        snapshot: PermissionSnapshot,
        currentRules: SportsWatchRules,
    ): LiveChannel? {
        if (candidate.sourceId == SportsAddonSource.SOURCE_ID) {
            // Synthetic addon channels are absent from the playlist store. Public Sports matches
            // are their authority; removal/replacement must not keep an older URL or headers alive.
            val published = repo.matches.value.values.asSequence().flatMap { it.asSequence() }
                .firstOrNull { it.channel.key == candidate.key }?.channel ?: return null
            return published.takeIf { currentRules.permitsAddon(it) }
        }
        val current = if (snapshot.playlist === channels.allDisplayChannels.value) snapshot.allowed[candidate.key]
        else channels.allDisplayChannels.value.firstOrNull { it.key == candidate.key }
        return current?.takeIf { currentRules.permits(it) }
    }

    /** Register only while the watching surface exists; ordinary VM/back-stack retention is idle. */
    fun acquireViewing(): AutoCloseable {
        val lease = SportsViewingLease({ repo.start(); repo.setViewing(true) }, { repo.setViewing(false) })
        leases += lease
        return AutoCloseable { lease.close(); leases -= lease }
    }

    override fun onCleared() {
        leases.forEach { it.close() }
        leases.clear()
        super.onCleared()
    }
}
