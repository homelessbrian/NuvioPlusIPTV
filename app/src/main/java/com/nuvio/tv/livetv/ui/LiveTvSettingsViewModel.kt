package com.nuvio.tv.livetv.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LiveTvSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LiveTvRepository,
    private val prefs: LiveTvPreferences,
    val driveSync: com.nuvio.tv.livetv.sync.LiveTvDriveSync,
    val cloudSync: com.nuvio.tv.livetv.sync.LiveTvCloudSync,
    val onDemand: com.nuvio.tv.livetv.ondemand.OnDemandRepository,
    private val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver,
    private val matcher247: com.nuvio.tv.livetv.data.LiveTv247Matcher,
    private val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    private val sportsSettingsRepo: dagger.Lazy<com.nuvio.tv.livetv.sports.SportsRepository>,
    private val sportsAddons: com.nuvio.tv.livetv.sports.SportsAddonSource,
    private val addons: com.nuvio.tv.domain.repository.AddonRepository
) : ViewModel() {

    internal val channelChecksRepository get() = sportsSettingsRepo.get()

    /** The channel lists your installed (switched on) add-ons offer, for Add channels from an add-on. */
    suspend fun addonChannelLists(): List<com.nuvio.tv.livetv.data.AddonChannels.ListChoice> =
        runCatching { addons.getInstalledAddons().first() }.getOrDefault(emptyList())
            .filter { it.enabled }
            .let { com.nuvio.tv.livetv.data.AddonChannels.channelLists(it) }

    fun addAddonList(choice: com.nuvio.tv.livetv.data.AddonChannels.ListChoice) = viewModelScope.launch {
        repository.addAddonList(choice.listName, choice.addon.baseUrl, choice.catalog.apiType, choice.catalog.id)
    }

    fun setGuideNameMatch(playlistId: String, on: Boolean) = viewModelScope.launch { repository.setGuideNameMatch(playlistId, on) }

    /** Add-ons that give live game streams, for Backups & Game Channels' order. */
    suspend fun liveStreamAddonNames(): List<String> = sportsAddons.liveStreamAddonNames()

    /** A playlist's channel groups, for Channel Order's preferred groups. */
    suspend fun groupNames(playlistId: String): List<String> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.nuvio.tv.livetv.model.BackupOrder.groupNames(repository.channels.value, playlistId)
        }

    /** Nuvio's profiles, for "Show on Profiles" on a playlist. */
    val profiles: StateFlow<List<com.nuvio.tv.domain.model.UserProfile>> = profileManager.profiles

    /** Which playlists each profile doesn't show (profile id → playlist ids). */
    val hiddenPlaylistsByProfile: StateFlow<Map<Int, Set<String>>> =
        prefs.hiddenPlaylistsByProfile.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // ------------------------------------------------------------ backup file (.nptv)

    /** This TV's Live TV setup as a backup file: its name and contents. */
    suspend fun backupFile(): Pair<String, ByteArray> {
        val data = prefs.exportForBackup()
        return com.nuvio.tv.livetv.sync.LiveTvBackupFile.fileName() to com.nuvio.tv.livetv.sync.LiveTvBackupFile.encode(data)
    }

    /** Saves a backup on this TV; [onDone] gets where it went (null if it couldn't be saved). */
    fun saveBackupOnTv(onDone: (String?) -> Unit) = viewModelScope.launch {
        val where = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val (name, bytes) = backupFile()
            com.nuvio.tv.livetv.sync.LiveTvBackupFile.saveOnTv(context, bytes, name)
        }
        onDone(where)
    }

    /** The backups saved on this TV, newest first. */
    suspend fun tvBackups(): List<com.nuvio.tv.livetv.sync.LiveTvBackupFile.Saved> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.nuvio.tv.livetv.sync.LiveTvBackupFile.listOnTv(context) }

    suspend fun readTvBackup(saved: com.nuvio.tv.livetv.sync.LiveTvBackupFile.Saved): com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.nuvio.tv.livetv.sync.LiveTvBackupFile.read(context, saved) }

    /**
     * Replaces this TV's Live TV setup with [backup] (like restoring from Google Drive): playlists
     * and guides that changed download again. With Setup Sync on, the other TVs follow.
     */
    fun restoreBackup(backup: com.nuvio.tv.livetv.sync.LiveTvBackupFile.Backup, onDone: (Boolean) -> Unit) = viewModelScope.launch {
        val ok = runCatching {
            if (!prefs.canRestoreBackup(backup.data)) error("empty backup")
            val changed = prefs.importFromBackup(backup.data)
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Backup file: restored a backup from ${backup.device.ifBlank { "another device" }}")
            repository.reloadAfterSync(changed)
        }.onFailure { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Backup file: couldn't restore (${it.message})") }.isSuccess
        onDone(ok)
    }

    /** Shows or hides a playlist on one profile; the playlist itself stays for everyone. */
    fun setPlaylistShownOn(playlistId: String, profileId: Int, shown: Boolean) =
        viewModelScope.launch { prefs.setPlaylistShownOn(playlistId, profileId, shown) }

    val playlists: StateFlow<List<PlaylistSource>> =
        prefs.playlists.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    /** Read from the saved setup itself: [playlists] is empty until that has been read. */
    suspend fun hasPlaylists(): Boolean = prefs.playlists.first().isNotEmpty()
    val epgSources: StateFlow<List<EpgSource>> =
        prefs.epgSources.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings: StateFlow<LiveTvSettings> =
        prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())
    val userState: StateFlow<LiveUserState> =
        prefs.userState.stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())
    val status: StateFlow<LiveTvStatus> = repository.status
    /** Expiry and connections per playlist, when the provider gives them. */
    val accounts: StateFlow<Map<String, com.nuvio.tv.livetv.model.PlaylistAccount>> =
        prefs.playlistAccounts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        repository.ensureLoaded()
        driveSync.start()
        cloudSync.start()
    }

    fun update(transform: (LiveTvSettings) -> LiveTvSettings) {
        viewModelScope.launch { prefs.updateSettings(transform) }
    }

    /** Picking a channel sort: Favorites and your own groups follow it again, even if you'd arranged them by hand. */
    fun setChannelSort(sort: com.nuvio.tv.livetv.model.ChannelSort) {
        viewModelScope.launch {
            prefs.updateSettings { it.copy(channelSort = sort) }
            prefs.clearOwnOrder()
        }
    }

    /** "Hide Stray Entries": the channel list is made again once the switch is saved. */
    fun toggleHideStrayEntries() {
        viewModelScope.launch {
            prefs.updateSettings { it.copy(hideStrayEntries = !it.hideStrayEntries) }
            repository.rebuildChannelList()
        }
    }

    /** Settings that change which programs are kept need the guide re-read. */
    fun updateAndReloadEpg(transform: (LiveTvSettings) -> LiveTvSettings) {
        viewModelScope.launch {
            prefs.updateSettings(transform)
            repository.refreshEpgOnly()
        }
    }

    fun setXtreamLineup(id: String, url: String) {
        viewModelScope.launch { repository.setXtreamLineup(id, url) }
    }

    fun addPlaylist(name: String, url: String, userAgent: String, epgUrl: String = "", importVod: Boolean = true, sportsOnly: Boolean = false) =
        viewModelScope.launch { repository.addPlaylist(name, url, userAgent, epgUrl, importVod, sportsOnly) }

    fun addXtream(name: String, server: String, user: String, pass: String, importVod: Boolean = true, importLive: Boolean = true, epgUrl: String = "", backupHosts: List<String> = emptyList(), sportsOnly: Boolean = false) =
        viewModelScope.launch {
            repository.addXtream(name, server, user, pass, importVod, importLive, epgUrl, backupHosts, sportsOnly)
            onDemand.refreshSoon()
        }

    fun addStalker(name: String, config: com.nuvio.stalker.StalkerConfig, importVod: Boolean = true, importLive: Boolean = true, useEmbeddedEpg: Boolean = true, epgUrl: String = "", sportsOnly: Boolean = false) =
        viewModelScope.launch {
            repository.addStalker(name, config, importVod, importLive, useEmbeddedEpg, epgUrl, sportsOnly)
            onDemand.refreshSoon()
        }

    /** A playlist's Guides switch for an added guide or another playlist's built-in guide. */
    fun setPlaylistGuide(playlistId: String, guideKey: String, on: Boolean) =
        viewModelScope.launch { repository.setPlaylistGuide(playlistId, guideKey, on) }

    fun playlistsWithOwnGuide(playlists: List<PlaylistSource>): Set<String> = repository.playlistsWithOwnGuide(playlists)

    fun savePlaylist(source: PlaylistSource) = viewModelScope.launch {
        val before = playlists.value.firstOrNull { it.id == source.id }
        repository.updatePlaylist(source)
        // Movies & series just switched on: import this provider now, whenever it was last
        // imported (switched off earlier, it had its titles removed but still counted as
        // "imported recently", so nothing came back for up to a day).
        if (source.hasVod && source.importVod && source.enabled && (before?.importVod == false || before?.stalkerConfig != source.stalkerConfig)) onDemand.refreshNow(source.id)
        else onDemand.refreshSoon()
    }
    /**
     * "Update now" on a playlist. A login with TV channels off only has On Demand to update, so
     * its movies and series are re-imported straight away (and Live TV isn't touched).
     */
    fun updatePlaylistNow(source: PlaylistSource) = viewModelScope.launch {
        repository.updatePlaylist(source)
        if (source.hasCatalog && source.importVod && !source.liveEnabled) onDemand.refreshNow(source.id)
        else onDemand.refreshSoon()
    }
    fun removePlaylist(id: String) = viewModelScope.launch {
        repository.removePlaylist(id)
        onDemand.refreshSoon() // its movies and series go too
    }
    fun setPlaylistCatchupZone(id: String, zone: String) =
        viewModelScope.launch { repository.setPlaylistCatchupZone(id, zone) }

    fun setPlaylistCatchupFormat(id: String, format: String) =
        viewModelScope.launch { repository.setPlaylistCatchupFormat(id, format) }

    /** "Prefer HLS for Catch-Up" switched on or off; on also lets every playlist try HLS again. */
    fun setCatchupPreferHls(on: Boolean) = viewModelScope.launch {
        prefs.updateSettings { it.copy(catchupPreferHls = on) }
        if (on) repository.forgetLearnedCatchupHls()
    }

    fun setSportsOnly(id: String, enabled: Boolean) = viewModelScope.launch {
        repository.setSportsOnly(id, enabled)
    }

    fun setPlaylistLogoSource(id: String, logoSource: String) =
        viewModelScope.launch { repository.setPlaylistLogoSource(id, logoSource) }
    fun setPlaylistEnabled(id: String, enabled: Boolean) = viewModelScope.launch {
        repository.setPlaylistEnabled(id, enabled)
        // Its movies and series go away with it, and come back (imported again) when re-enabled.
        val pl = playlists.value.firstOrNull { it.id == id }
        if (enabled && pl != null && pl.hasVod && pl.importVod) onDemand.refreshNow(id) else onDemand.refreshSoon()
    }
    fun movePlaylist(id: String, delta: Int) = viewModelScope.launch { repository.movePlaylist(id, delta) }
    fun setPlaylistGuideShift(id: String, minutes: Int) = viewModelScope.launch { repository.setPlaylistGuideShift(id, minutes) }
    fun setPlaylistCatchupShift(id: String, minutes: Int) = viewModelScope.launch { repository.setPlaylistCatchupShift(id, minutes) }
    fun setEpgShift(id: String, minutes: Int) = viewModelScope.launch { repository.setEpgShift(id, minutes) }

    fun addEpg(name: String, url: String, userAgent: String = "") = viewModelScope.launch { repository.addEpg(name, url, userAgent) }
    fun saveEpg(source: EpgSource) = viewModelScope.launch { repository.updateEpg(source) }
    fun removeEpg(id: String) = viewModelScope.launch { repository.removeEpg(id) }
    fun setEpgEnabled(id: String, enabled: Boolean) = viewModelScope.launch { repository.setEpgEnabled(id, enabled) }

    fun refreshAll() = repository.refreshAll(force = true)

    fun unhideChannel(key: String) = viewModelScope.launch { prefs.setChannelHidden(key, false) }
    fun unhideAllChannels() = viewModelScope.launch { prefs.clearHiddenChannels() }
    fun unhideGroup(id: String) = viewModelScope.launch { prefs.setGroupHidden(id, false) }
    fun unhideAllGroups() = viewModelScope.launch { prefs.clearHiddenGroups() }
    fun clearFavorites() = viewModelScope.launch { prefs.clearFavorites() }
    fun clearRecent() = viewModelScope.launch { prefs.clearRecent() }
    fun resetChannelEdits() = viewModelScope.launch { prefs.resetChannelEdits() }
    fun resetGroupEdits() = viewModelScope.launch { prefs.resetGroupEdits() }
    fun resetChannelOrder() = viewModelScope.launch { prefs.resetChannelOrder() }
    fun clearVodHidden() = viewModelScope.launch { prefs.clearVodHiddenCategories() }

    val posterTest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Settings → "Test poster lookup". */
    /** Forgets every Live TV poster and show info, so they're fetched again from your addons. */
    fun clearPosterData() {
        posterResolver.clearAll() // also empties the saved posters, 24/7 matches included
        matcher247.clear()
    }

    fun testPoster(title: String) = viewModelScope.launch {
        posterTest.value = context.withAppLocale().getString(R.string.iptv_settings_support_poster_searching)
        posterTest.value = runCatching { posterResolver.diagnose(title) }.getOrElse {
            context.withAppLocale().getString(R.string.iptv_settings_support_poster_test_failed, it.message ?: it.javaClass.simpleName)
        }
    }
    fun removeReminder(channelKey: String, startMs: Long) = viewModelScope.launch { prefs.removeReminder(channelKey, startMs) }
    fun clearChannelCopies() = viewModelScope.launch { prefs.clearChannelCopies() }
    fun resetEpgAssignments() = viewModelScope.launch {
        prefs.clearEpgOverrides()
        repository.rematchEpg()
    }
    fun deleteCustomGroup(id: String) = viewModelScope.launch { prefs.deleteCustomGroup(id) }

    /** Readable name for a hidden channel key, even if its playlist is currently disabled. */
    fun channelLabel(key: String): String {
        // A copy spot's hidden entry is labelled by its original channel.
        val base = com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(key)
        repository.channels.value.firstOrNull { it.key == base }?.let { return "${it.number}  ${it.name}" }
        return base.substringAfterLast('|').substringBefore('#')
    }

    /** Every group that can go in Quick Channels (see [buildRowGroupOptions]). */
    fun rowGroupOptions(): List<RowGroupOption> =
        buildRowGroupOptions(userState.value, playlists.value, repository.channels.value,
            context.withAppLocale().getString(R.string.iptv_settings_support_playlist_fallback))

    fun groupLabel(id: String): String {
        userState.value.customGroups.firstOrNull { it.id == id }?.let { return it.name }
        userState.value.groupNames[id]?.let { return it }
        repository.channels.value.firstOrNull { it.groupId == id }?.let { return it.group }
        return id.substringAfter("::")
    }
}

/** A group that can be added to Quick Channels: [playlist] is null for your own groups. */
data class RowGroupOption(val id: String, val name: String, val playlist: String?, val count: Int)

/**
 * Every group that can go in Quick Channels (the row under the play bar): your own groups first,
 * then each playlist's groups (in the playlist's order), with the playlist's name and how many
 * channels. Used by Settings and by the play bar's gear panel.
 */
internal fun buildRowGroupOptions(
    user: LiveUserState,
    lists: List<PlaylistSource>,
    channels: List<com.nuvio.tv.livetv.model.LiveChannel>,
    fallbackPlaylistName: String
): List<RowGroupOption> {
    val names = lists.associate { it.id to it.name }
    val order = lists.withIndex().associate { (i, p) -> p.id to i }
    val found = LinkedHashMap<String, Triple<String, String, Int>>()
    val sportsOnly = lists.filter { it.sportsOnly }.mapTo(HashSet()) { it.id }
    channels.forEach { c ->
        if (c.sourceId in sportsOnly) return@forEach
        val cur = found[c.groupId]
        found[c.groupId] = Triple(cur?.first ?: c.group, cur?.second ?: c.sourceId, (cur?.third ?: 0) + 1)
    }
    val playlistGroups = found.entries
        .sortedBy { order[it.value.second] ?: Int.MAX_VALUE }
        .map { (id, v) -> RowGroupOption(id, user.groupNames[id] ?: v.first, names[v.second] ?: fallbackPlaylistName, v.third) }
    return user.customGroups.map { RowGroupOption(it.id, it.name, null, it.channelKeys.size) } + playlistGroups
}
