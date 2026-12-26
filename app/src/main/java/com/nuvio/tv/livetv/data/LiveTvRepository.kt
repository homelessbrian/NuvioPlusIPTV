package com.nuvio.tv.livetv.data

import io.ktor.http.encodeURLParameter

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.stalker.streamUsableGuide
import com.nuvio.tv.core.util.withAppLocale
import android.util.Log
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.EpgAssignment
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.model.EpgChannelEntry
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.EpgSourceChannels
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvLoadReport as LIVE_REPORT
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.model.PlaylistGroupOrder
import com.nuvio.tv.livetv.model.PlaylistAccount
import com.nuvio.vpn.android.VpnHttpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class LiveTvStatus(
    val loading: Boolean = false,
    val message: String? = null,
    val error: String? = null,
    val loadedOnce: Boolean = false,
    /** Busy, but nothing worth announcing (reading the saved channels at start-up). */
    val quiet: Boolean = false,
    /** A routine update (scheduled check, start-up): no "working on it" pill; failures still get their own. */
    val silent: Boolean = false
)

@Singleton
class LiveTvRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LiveTvPreferences,
    private val guideDb: EpgDatabase,
    private val stalker: com.nuvio.tv.livetv.stalker.StalkerGateway
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Declared before anything that starts work on [scope] (a playlist update reads them).
    /** Server time zone lookups in progress, per playlist (shared, so a second replay doesn't ask again). */
    private val zoneLookups = HashMap<String, kotlinx.coroutines.Deferred<String?>>()

    /** Playlist id -> when its server time zone lookup last failed (asked again after [ZONE_RETRY_MS]). */
    private val zoneFailedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Playlist id -> when its time zone was last found (this session), for the background re-check. */
    private val zoneCheckedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val mutex = Mutex()

    private val playlistClient = ForkHttp.builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        // A provider that trickles data forever would otherwise hold up every other update
        // (deleting a playlist, turning one off) until the app is restarted.
        .callTimeout(10, TimeUnit.MINUTES)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .dns(ForkDns.provider)
        .apply { ForgivingTls.trustManager?.let { tm -> ForgivingTls.socketFactory?.let { sslSocketFactory(it, tm) } } }
        .build()

    private val http = VpnHttpClient.wrapForRefresh(playlistClient, XtreamHostRouting.interceptor)

    /** Guide files: a busy provider can take minutes to start sending one (playlists keep 90 s). */
    private val guideHttp by lazy {
        VpnHttpClient.wrapForRefresh(playlistClient.newBuilder().readTimeout(4, TimeUnit.MINUTES).build(), XtreamHostRouting.interceptor)
    }

    private val baseDir = File(context.filesDir, "livetv")
    private val playlistDir = File(baseDir, "playlists")
    private val epgDir = File(baseDir, "epg")
    /** Where the next guide file's early read waits to be stored (see [GuideAhead]). */
    private val aheadDir = File(context.cacheDir, "guide-ahead")
    /** Free storage where the guide is read ahead and stored. Replaced in tests. */
    internal var freeStorage: () -> Long = { context.cacheDir.usableSpace }

    private val _channels = MutableStateFlow<List<LiveChannel>>(emptyList())
    val channels: StateFlow<List<LiveChannel>> = _channels.asStateFlow()

    /** Provider names for guide filters, grouping and backups. Matching and guide downloads use all channels. */
    internal val guideChannels = channels.forLiveTv(prefs.playlists)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** Programs keyed by [LiveChannel.key], sorted by start. Offset is not applied here. */
    private val _programs = MutableStateFlow<Map<String, List<EpgProgram>>>(emptyMap())
    val programs: StateFlow<Map<String, List<EpgProgram>>> = _programs.asStateFlow()
    private val storedGuideMode = MutableStateFlow(false)
    /** Guide/archive/remap writes, excluding now/next and viewport-cache publication. */
    internal val guideContentChanges = programs.guideContentChanges(
        guideDb.writeEvents.storedGuideRevisions(storedGuideMode, BackgroundWork.guideBuilding) {
            runCatching { guideDb.revision() }.getOrElse { guideDb.changes }
        }.flowOn(Dispatchers.IO)
    )

    /** Channel key -> the guide channel picked automatically (shown in Assign EPG). */
    private val _autoMatches = MutableStateFlow<Map<String, EpgAssignment>>(emptyMap())
    val autoMatches: StateFlow<Map<String, EpgAssignment>> = _autoMatches.asStateFlow()

    /**
     * Copy spots (see ChannelPlacement) that have a guide picked for that spot alone.
     * Their listings are stored under the spot's own tag; every other spot reads the
     * original channel's listings.
     */
    @Volatile private var placementGuideKeys: Set<String> = emptySet()

    /** The tag listings are stored under for [key]: the original's, unless this spot has its own guide. */
    internal fun guideKeyFor(key: String): String =
        if (key in placementGuideKeys) key else ChannelPlacement.baseKeyOf(key)

    private fun guideKeysFor(keys: Collection<String>): List<String> = keys.map { guideKeyFor(it) }.distinct()

    /** Every loaded EPG source with its channel list (for "Change EPG"). */
    private val _epgSources = MutableStateFlow<List<EpgSourceChannels>>(emptyList())
    val epgSources: StateFlow<List<EpgSourceChannels>> = _epgSources.asStateFlow()

    private val _status = MutableStateFlow(LiveTvStatus())
    val status: StateFlow<LiveTvStatus> = _status.asStateFlow()

    private var initialized = false
    /** The start-up update check has run (later checks may start). */
    @Volatile private var firstCheckDone = false

    /** Loads cached data immediately, then refreshes anything older than the configured interval. */
    @Synchronized
    fun ensureLoaded(updateCheckDelayMs: Long = 0L) {
        if (initialized) return
        initialized = true
        scope.launch {
            // The guides' channel lists used to be saved in a file of their own; they're in the
            // stored guide now.
            withContext(Dispatchers.IO) { runCatching { File(baseDir, "epg_channel_lists.bin").delete() } }
            // Saved channels and guide first: reading them only uses the device's storage.
            loadFromCache()
            // Copy spots with a guide of their own, kept up to date for listing lookups.
            scope.launch {
                prefs.userState.collect { user ->
                    placementGuideKeys = user.epgOverrides.keys.filterTo(HashSet()) { ChannelPlacement.isPlacement(it) }
                }
            }
            // Copies made before they had tags of their own get them now (once; safe to re-run).
            runCatching {
                val n = prefs.convertCopiesToPlacements(_channels.value)
                if (n > 0) LIVE_REPORT.add("Copied channels: $n spot(s) given tags of their own, so hiding or deleting the original no longer takes the copy with it")
            }.onFailure { Log.w(TAG, "Converting copied channels failed", it) }
            // Settings left behind by playlists deleted before this was done on delete (or deleted
            // on another TV and synced here). Not with no playlists at all: a fresh install or a
            // restore still on its way.
            runCatching {
                val ids = prefs.currentPlaylists().mapTo(HashSet()) { it.id }
                if (ids.isNotEmpty()) {
                    val n = prefs.forgetDeletedPlaylists(ids)
                    if (n > 0) LIVE_REPORT.add("Took out $n saved settings for channels and groups of deleted playlists")
                }
            }.onFailure { Log.w(TAG, "Clean-up of deleted playlists failed", it) }
            // The servers channels play from get the player's automatic DNS retry.
            scope.launch { channels.collect { ForkDns.addProviderHosts(it) } }
            // A playlist running out within a week: say so (once per app start).
            runCatching {
                val names = prefs.currentPlaylists().associate { it.id to it.name }
                prefs.playlistAccounts.first().forEach { (id, a) -> names[id]?.let { warnIfExpiring(id, it, a) } }
            }
            // Groups hidden or shown since the guide was stored (and from now on).
            watchHidden()
            // Space left empty in the guide database by earlier versions or updates.
            scheduleCompact()
            // Checking for playlist / guide updates uses the network and a lot of processing,
            // so when this starts with the app it waits a little, out of Nuvio's way.
            if (updateCheckDelayMs > 0 && _channels.value.isNotEmpty()) delay(updateCheckDelayMs)
            refreshStale()
            firstCheckDone = true
            // Then keep checking while the app stays open. TV boxes keep the app running for
            // days (Home only sends it to the background), and the check used to happen only
            // when the app started: the guide ran out after a day or two and never refreshed
            // until the box restarted or someone pressed Update now.
            while (true) {
                delay(STALE_CHECK_MS)
                runCatching { refreshStale() }.onFailure { Log.w(TAG, "Update check failed", it) }
            }
        }
    }

    /** Opening Live TV: update anything past its update time (the playlist or guide interval). */
    fun refreshIfStale() {
        // Not before the start-up check (the saved channels may not be read yet).
        if (!firstCheckDone) return
        if (mutex.isLocked) return // an update is already running
        // Just checked (the start-up check, or Live TV opened a moment ago): nothing can be due yet.
        if (System.currentTimeMillis() - lastAutoCheckAt < RECHECK_GAP_MS) return
        scope.launch { runCatching { refreshStale() } }
    }

    fun refreshAll(force: Boolean = true) {
        scope.launch { refreshInternal(forcePlaylists = force, forceEpg = force, forceGuideRead = false) }
    }

    /** After a restore from Google Drive: rebuild from the new sources, downloading what's missing. */
    /** After another TV's setup was applied: [changedPlaylists] get downloaded again straight away. */
    fun reloadAfterSync(changedPlaylists: Set<String> = emptySet()) {
        scope.launch {
            // Brought in from the other TV in the background: no bubble while this TV already has
            // channels to show (a new TV restoring its setup still shows what it's doing).
            refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = changedPlaylists, quiet = _channels.value.isNotEmpty(), rebuildChannels = true)
        }
    }

    fun refreshEpgOnly() {
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = true) }
    }

    // Automatic updates run at low priority, so the screen and video stay smooth meanwhile.
    private suspend fun refreshStale() = withContext(BackgroundWork.quietUpdate) { refreshInternal(forcePlaylists = false, forceEpg = false) }

    // ---------------------------------------------------------------- sources CRUD

    suspend fun addPlaylist(name: String, url: String, userAgent: String = "", epgUrl: String = "", importVod: Boolean = true, sportsOnly: Boolean = false): String {
        val id = UUID.randomUUID().toString()
        prefs.updatePlaylists {
            it + PlaylistSource(
                id = id, name = name.ifBlank { statusText(R.string.iptv_settings_support_playlist_fallback) }, url = url.trim(), userAgent = userAgent.trim(),
                importVod = importVod, vodSwitchSet = !importVod, sportsOnly = sportsOnly
            )
        }
        val guideId = addGuideForNewPlaylist(id, name.ifBlank { statusText(R.string.iptv_settings_support_playlist_fallback) }, epgUrl)
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOfNotNull(id, guideId)) }
        return id
    }

    /**
     * The guide link typed in while adding a playlist: added as a guide that's switched on for
     * that playlist only (switched off in every other playlist's Guides settings). Null when no
     * link was given. The same link as a guide already added: that guide is switched on for the
     * new playlist (it is already, unless every other playlist has it off) and no copy is made.
     */
    private suspend fun addGuideForNewPlaylist(playlistId: String, playlistName: String, epgUrl: String): String? {
        val url = PlaylistSource.tidyLink(epgUrl)
        if (url.isBlank()) return null
        // The same link written a little differently (http/https, a trailing slash, letter case in
        // the server name) is still the same guide: making a second copy switched it off for the
        // playlists that were already getting their listings from it.
        fun sameLink(u: String): String {
            val t = PlaylistSource.tidyLink(u).trimEnd('/')
            val rest = t.substringAfter("://", t)
            val host = rest.substringBefore('/').lowercase()
            return host + rest.removePrefix(rest.substringBefore('/'))
        }
        val key = sameLink(url)
        prefs.currentEpgSources().firstOrNull { it.url.trim() == url || sameLink(it.url) == key }?.let { existing ->
            prefs.updatePlaylists { list -> list.map { if (it.id == playlistId) it.copy(guidesOff = it.guidesOff - existing.id) else it } }
            if (!existing.enabled) prefs.updateEpgSources { l -> l.map { if (it.id == existing.id) it.copy(enabled = true) else it } }
            return existing.id
        }
        val guideId = UUID.randomUUID().toString()
        prefs.updateEpgSources { it + EpgSource(id = guideId, name = statusText(R.string.iptv_repository_default_guide_name, playlistName), url = url) }
        prefs.updatePlaylists { list -> list.map { if (it.id == playlistId) it else it.copy(guidesOff = it.guidesOff + guideId) } }
        return guideId
    }

    /**
     * A playlist's Guides switch: [guideKey] (an added guide's id, or another playlist's
     * [PlaylistSource.builtInGuideKey]) on or off for playlist [playlistId]. The guide is matched
     * again; a guide that wasn't used by any playlist before is downloaded now.
     */
    suspend fun setPlaylistGuide(playlistId: String, guideKey: String, on: Boolean) {
        prefs.updatePlaylists { list ->
            list.map { if (it.id == playlistId) it.copy(guidesOff = if (on) it.guidesOff - guideKey else it.guidesOff + guideKey) else it }
        }
        scope.launch {
            refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
        }
    }

    /**
     * An add-on's channel list added as a playlist (Settings › Add channels from an add-on). The
     * same list added again is left as it is. Returns the playlist's id.
     */
    suspend fun addAddonList(name: String, addonUrl: String, type: String, catalogId: String): String {
        prefs.currentPlaylists().firstOrNull { it.isAddon && it.url == addonUrl && it.addonType == type && it.addonCatalog == catalogId }
            ?.let { return it.id }
        val id = UUID.randomUUID().toString()
        prefs.updatePlaylists {
            it + PlaylistSource(
                id = id, name = name.ifBlank { statusText(R.string.iptv_repository_default_addon_name) }, url = addonUrl,
                sourceType = PlaylistSource.ADDON_TYPE, addonType = type, addonCatalog = catalogId,
                importVod = false, vodSwitchSet = true
            )
        }
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(id)) }
        return id
    }

    /** One playlist downloaded again now (the guide's playlist heading menu). */
    fun updatePlaylistNow(playlistId: String) {
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(playlistId)) }
    }

    /**
     * Guide matching by channel name for an add-on list switched on or off (its channels have no
     * guide ids, so names are all there is to go on). The guide is matched again.
     */
    suspend fun setGuideNameMatch(playlistId: String, on: Boolean) {
        prefs.updatePlaylists { list -> list.map { if (it.id == playlistId) it.copy(guideNameMatch = on) else it } }
        scope.launch {
            refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
        }
    }

    suspend fun addXtream(
        name: String,
        server: String,
        username: String,
        password: String,
        importVod: Boolean = true,
        importLive: Boolean = true,
        epgUrl: String = "",
        backupHosts: List<String> = emptyList(),
        sportsOnly: Boolean = false
    ): String {
        val id = UUID.randomUUID().toString()
        // Accept a pasted full link: keep just the server, and take the login from it if needed.
        val fromLink = PlaylistSource.credentialsFromLink(server)
        val user = username.trim().ifBlank { fromLink?.first.orEmpty() }
        val pass = password.trim().ifBlank { fromLink?.second.orEmpty() }
        prefs.updatePlaylists {
            it + PlaylistSource(
                id = id, name = name.ifBlank { "Xtream" }, url = "",
                xtreamServer = PlaylistSource.cleanXtreamServer(server),
                xtreamUsername = user, xtreamPassword = pass,
                xtreamBackupHosts = backupHosts,
                sportsOnly = sportsOnly,
                importVod = importVod,
                importLive = importLive
            )
        }
        XtreamHostRouting.update(prefs.currentPlaylists())
        val guideId = addGuideForNewPlaylist(id, name.ifBlank { "Xtream" }, epgUrl)
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOfNotNull(id, guideId)) }
        return id
    }

    suspend fun addStalker(name: String, config: com.nuvio.stalker.StalkerConfig, importVod: Boolean = true, importLive: Boolean = true, useEmbeddedEpg: Boolean = true, epgUrl: String = "", sportsOnly: Boolean = false): String {
        val id = UUID.randomUUID().toString()
        prefs.updatePlaylists { it + PlaylistSource(id, name.ifBlank { statusText(R.string.iptv_repository_default_stalker_name) }, "",
            sourceType = "stalker", stalkerConfig = config, importVod = importVod, importLive = importLive, useEmbeddedEpg = useEmbeddedEpg, sportsOnly = sportsOnly) }
        val guideId = addGuideForNewPlaylist(id, name.ifBlank { statusText(R.string.iptv_repository_default_stalker_name) }, epgUrl)
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOfNotNull(id, guideId)) }
        return id
    }

    suspend fun setXtreamLineup(id: String, url: String) {
        val clean = PlaylistSource.tidyLink(url)
        var changed = false
        prefs.updatePlaylists { list ->
            list.map {
                if (it.id == id && it.isXtream && it.lineupM3uUrl.orEmpty() != clean) {
                    changed = true
                    it.copy(lineupM3uUrl = clean)
                } else it
            }
        }
        if (changed) scope.launch {
            refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(id), rebuildChannels = true)
        }
    }

    suspend fun updatePlaylist(input: PlaylistSource) {
        val source = if (input.isXtream) {
            val fromLink = PlaylistSource.credentialsFromLink(input.xtreamServer)
            input.copy(
                xtreamServer = PlaylistSource.cleanXtreamServer(input.xtreamServer),
                xtreamUsername = input.xtreamUsername.trim().ifBlank { fromLink?.first.orEmpty() },
                xtreamPassword = input.xtreamPassword.trim().ifBlank { fromLink?.second.orEmpty() }
            )
        } else input
        val saved = prefs.currentPlaylists().firstOrNull { it.id == source.id }
        // Visibility alone does not invalidate credentials, channel data or guide listings.
        if (saved != null && saved.sportsOnly != source.sportsOnly &&
            sameSetup(saved.copy(sportsOnly = source.sportsOnly), source) && saved.name == source.name) {
            setSportsOnly(source.id, source.sportsOnly)
            return
        }
        // Only the name changed: nothing to download again (an add-on list was asked for again
        // and could fail with "no longer offers" while its channels were fine).
        if (saved != null && saved.name != source.name && sameSetup(saved, source)) {
            renamePlaylist(source.id, source.name)
            return
        }
        val wasLive = saved?.liveEnabled == true
        prefs.updatePlaylists { list -> list.map { if (it.id == source.id) source else it } }
        XtreamHostRouting.update(prefs.currentPlaylists())
        stalker.invalidate(source.id)
        if (!source.liveEnabled) {
            // TV channels switched off (or never on, for an On Demand-only login): take them out
            // of the guide straight away and leave Live TV alone. Nothing to download for the
            // guide, so no "Loading Live TV" bubble; On Demand imports on its own.
            dropPlaylistNow(source.id)
            if (wasLive) scope.launch { rebuild() }
            return
        }
        scope.launch {
            refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(source.id), rebuildChannels = true)
        }
    }

    /**
     * A playlist's name changed (Settings › Edit, or holding OK on its heading in the guide).
     * The channel list is made again from the saved playlist so the new name shows everywhere;
     * nothing is downloaded.
     */
    suspend fun renamePlaylist(id: String, name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        var changed = false
        prefs.updatePlaylists { list ->
            list.map { if (it.id == id && it.name != clean) { changed = true; it.copy(name = clean) } else it }
        }
        if (changed) scope.launch { rebuild() }
    }

    /** The same playlist apart from its name and what the app notes about it after each update. */
    private fun sameSetup(a: PlaylistSource, b: PlaylistSource): Boolean {
        fun PlaylistSource.setup() = copy(name = "", lastUpdatedMs = 0L, lastError = null, channelCount = 0,
            fallbackUserAgent = "", serverTimezone = "")
        return a.setup() == b.setup()
    }

    suspend fun removePlaylist(id: String) {
        prefs.updatePlaylists { list -> list.filterNot { it.id == id } }
        stalker.invalidate(id)
        File(playlistDir, "$id.m3u").delete()
        playlistDir.listFiles()?.filter { it.name.startsWith("$id-lineup-") }?.forEach { it.delete() }
        groupOrderFile(id).delete()
        addonGuideFile(id).delete()
        embeddedEpgUrls.remove(id)
        dropPlaylistNow(id)
        // Its hidden groups, favorites, custom groups' channels, reminders and so on go with it.
        runCatching {
            val n = prefs.forgetDeletedPlaylists(prefs.currentPlaylists().mapTo(HashSet()) { it.id })
            if (n > 0) LIVE_REPORT.add("Playlist deleted: took out $n saved settings for its channels and groups")
        }.onFailure { Log.w(TAG, "Clean-up of deleted playlist failed", it) }
        scope.launch { rebuild() }
    }

    /**
     * Takes a deleted or turned-off playlist's channels out of the guide straight away, without
     * waiting for the full rebuild (which can be queued behind a long guide download).
     */
    private fun dropPlaylistNow(id: String) {
        builtSegments = builtSegments - id
        val remaining = _channels.value.filterNot { it.sourceId == id }
        if (remaining.size == _channels.value.size) return
        val keys = remaining.mapTo(HashSet()) { it.key }
        _channels.value = remaining
        _programs.value = _programs.value.filterKeys { it in keys }
    }

    suspend fun setPlaylistEnabled(id: String, enabled: Boolean) {
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
        if (!enabled) dropPlaylistNow(id)
        // Rebuild from the cached files first (turning a playlist on or off downloads nothing,
        // so the refresh alone wouldn't rebuild the channel list), then fetch anything missing.
        scope.launch {
            refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
        }
    }

    suspend fun movePlaylist(id: String, delta: Int) {
        prefs.updatePlaylists { list ->
            val m = list.toMutableList()
            val i = m.indexOfFirst { it.id == id }
            if (i < 0) return@updatePlaylists list
            val item = m.removeAt(i)
            m.add((i + delta).coerceIn(0, m.size), item)
            m
        }
        scope.launch { rebuild() }
    }

    suspend fun addEpg(name: String, url: String, userAgent: String = ""): String {
        val id = UUID.randomUUID().toString()
        prefs.updateEpgSources { it + EpgSource(id = id, name = name.ifBlank { "EPG" }, url = url.trim(), userAgent = userAgent.trim()) }
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(id)) }
        return id
    }

    suspend fun updateEpg(source: EpgSource) {
        // Another guide at the new link: a smaller one isn't a copy still being filled in, so its first download is used.
        val before = prefs.currentEpgSources().firstOrNull { it.id == source.id }
        if (before != null && guideKey(before.url) != guideKey(source.url)) writeGuideShrunk(source.id, "", GUIDE_COLLAPSE_ACCEPT_AFTER - 1)
        prefs.updateEpgSources { list ->
            list.map { old ->
                if (old.id != source.id) old
                // A new link or user agent: the remembered fallback is worked out again.
                else if (old.url.trim() != source.url.trim() || old.userAgent.trim() != source.userAgent.trim())
                    source.copy(url = source.url.trim(), userAgent = source.userAgent.trim(), fallbackUserAgent = "")
                else source
            }
        }
        scope.launch { refreshInternal(forcePlaylists = false, forceEpg = false, forceIds = setOf(source.id)) }
    }

    suspend fun removeEpg(id: String) {
        prefs.updateEpgSources { list -> list.filterNot { it.id == id } }
        File(epgDir, "$id.xml").delete()
        scope.launch { rebuild() }
    }

    suspend fun setEpgEnabled(id: String, enabled: Boolean) {
        prefs.updateEpgSources { list -> list.map { if (it.id == id) it.copy(enabled = enabled) else it } }
        scope.launch {
            refreshInternal(forcePlaylists = false, forceEpg = false, rebuildChannels = true)
        }
    }

    // ---------------------------------------------------------------- core

    private suspend fun loadFromCache() {
        if (_epgLogos.value.isEmpty()) _epgLogos.value = withContext(Dispatchers.IO) { readEpgLogos() }
        mutex.withLock { rebuildLocked(waitForMovie = true) }
        // A guide left out for memory when the app last ran: tried again once things are quiet.
        if (guideLeftOutFile.exists() && !guideSkippedForMemory) {
            guideSkippedForMemory = true
            scheduleSkippedGuideRetry()
        }
    }

    // ---------------------------------------------------------------- logos from the guide

    private val epgLogosFile get() = File(baseDir, "epg_logos.json")

    /**
     * The soft-launch file of the profile in use (see [LiveTvSoftLaunch]), or null while it isn't known yet which profile
     * that is (a snapshot of another profile's list is never shown).
     */
    internal fun softLaunchFile(): File? = runCatching {
        val pm = dagger.hilt.android.EntryPointAccessors
            .fromApplication(context, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java).profileManager()
        if (!pm.activeProfileReady.value) null else File(baseDir, "soft_launch_p${pm.activeProfileId.value}.json")
    }.getOrNull()
    private val _epgLogos = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Channel key -> the logo its matched guide channel has (playlists can prefer these). */
    val epgLogos: StateFlow<Map<String, String>> = _epgLogos.asStateFlow()

    private fun readEpgLogos(): Map<String, String> = runCatching {
        val f = epgLogosFile
        if (!f.exists()) return@runCatching emptyMap<String, String>()
        val o = org.json.JSONObject(f.readText())
        val out = HashMap<String, String>(o.length())
        o.keys().forEach { k -> o.optString(k).takeIf { it.isNotBlank() }?.let { out[k] = it } }
        out
    }.getOrDefault(emptyMap())

    // ---- The guides' channel lists (Assign EPG and the logo picker), only while one of them is open.
    /** A picker that shows the lists is open: only then are they kept in memory. */
    @Volatile private var listsWanted = false

    /** Stops reading a guide once its channel list has been read (the programmes aren't needed). */
    private class ChannelListRead(val channels: Map<String, XmltvChannel>) : RuntimeException()

    /** Short label shown under each guide channel in the picker, e.g. "github.com". */
    private fun guideLabel(t: EpgTarget): String =
        runCatching { java.net.URI(t.url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() } ?: t.name

    /** Just a guide file's channel list (the short part at the top of the file), for a guide not stored yet. */
    private fun readChannelList(t: EpgTarget): List<EpgChannelEntry> {
        val channels: Map<String, XmltvChannel> = try {
            openMaybeGzip(epgFile(t.fileId)).use { input ->
                XmltvParser.parse(input, 0L, 0L) { xc -> throw ChannelListRead(LinkedHashMap(xc)) }
            }
            emptyMap()
        } catch (e: ChannelListRead) {
            e.channels
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the channel list of ${t.name}", e)
            emptyMap()
        }
        return channels.values.map { EpgChannelEntry(it.id, it.displayNames, it.icon) }
    }

    /**
     * The guides' channel lists, as the last guide update left them: from the stored guide (each
     * file's own list), or for a guide not stored yet, read from the top of its file. Marked with
     * the guide channels already feeding a playlist channel (matched or assigned).
     */
    private suspend fun sourceListsFromDb(targets: List<EpgTarget>): List<EpgSourceChannels> {
        // Hand-picked guides of channels that are shown, as a guide update counts them.
        val hidden = prefs.currentHiddenEverywhere()
        val shown = _channels.value.filter { !hidden.hides(it.key, it.groupId) }.mapTo(HashSet()) { it.key }
        val overrides = prefs.userState.first().epgOverrides.filterKeys { it in shown }
        val used = HashMap<String, MutableSet<String>>()
        (_autoMatches.value.values + overrides.values).forEach { used.getOrPut(it.sourceId) { HashSet() } += it.xmltvId }
        val lists = ArrayList<EpgSourceChannels>()
        var fromFiles = 0
        for (t in targets) {
            if (!epgFile(t.fileId).exists()) continue
            val stored = runCatching { guideDb.sourceChannels(t.fileId) }.getOrNull().orEmpty()
            val entries = if (stored.isNotEmpty() || runCatching { guideDb.sourceState(t.fileId) }.getOrNull() != null) {
                stored.map { (id, names, icon) -> EpgChannelEntry(id, names, icon) }
            } else {
                fromFiles++
                readChannelList(t)
            }
            lists += EpgSourceChannels(t.fileId, t.name, guideLabel(t), entries.sortedBy { it.displayName.lowercase() }, used[t.fileId].orEmpty(), guideUsers[t.fileId])
        }
        if (fromFiles > 0) LIVE_REPORT.add("Assign EPG lists: $fromFiles guide(s) not stored yet, their channel lists read from the files")
        return lists
    }

    private val _epgListsLoading = MutableStateFlow(false)
    /** Assign EPG's channel lists are being read (see [ensureSourceLists]). */
    val epgListsLoading: StateFlow<Boolean> = _epgListsLoading.asStateFlow()

    /**
     * Assign EPG or the logo picker opened: the guides' channel lists, from the stored guide.
     * Kept in memory until [releaseSourceLists] (both pickers closed).
     */
    fun ensureSourceLists() {
        listsWanted = true
        if (_epgSources.value.isNotEmpty() || _epgListsLoading.value) return
        _epgListsLoading.value = true
        scope.launch(Dispatchers.IO) {
            try {
                val lists = sourceListsFromDb(collectEpgTargets())
                // Only if still wanted, and nothing filled them in the meantime (a guide update wins).
                if (listsWanted && _epgSources.value.isEmpty()) _epgSources.value = lists
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't get the guides' channel lists", e)
            } finally {
                _epgListsLoading.value = false
            }
        }
    }

    /** Both pickers closed: the lists aren't kept in memory (they're read again next time, in a moment). */
    fun releaseSourceLists() {
        listsWanted = false
        _epgSources.value = emptyList()
    }

    private fun saveEpgLogos(map: Map<String, String>) {
        runCatching {
            val o = org.json.JSONObject()
            map.forEach { (k, v) -> o.put(k, v) }
            baseDir.mkdirs()
            epgLogosFile.writeText(o.toString())
        }
    }

    /** Catch-up time zone picked for one playlist ("" = Automatic): only replay links change, nothing reloads. */
    suspend fun setPlaylistCatchupZone(id: String, zone: String) {
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(catchupTimezone = zone) else it } }
    }

    /**
     * Catch-up format picked for one playlist ("" Automatic, "hls", "ts"). Also forgets what the
     * app had learned there, so the pick (or Automatic starting fresh) counts from the next replay.
     */
    suspend fun setPlaylistCatchupFormat(id: String, format: String) {
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(catchupFormat = format) else it } }
        prefs.forgetLearnedCatchupHls(id)
    }

    /** "Prefer HLS for Catch-Up" switched on: every playlist tries HLS again on its next replay. */
    suspend fun forgetLearnedCatchupHls() = prefs.forgetLearnedCatchupHls(null)

    suspend fun setSportsOnly(id: String, enabled: Boolean) {
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(sportsOnly = enabled) else it } }
    }

    /** "Prefer logos from playlist / EPG" for one playlist: only the logos change, nothing reloads. */
    suspend fun setPlaylistLogoSource(id: String, logoSource: String) {
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(logoSource = logoSource) else it } }
    }

    /** A playlist's built-in guide time shift: the guide is matched and stored again with it. */
    suspend fun setPlaylistGuideShift(id: String, minutes: Int) {
        val before = prefs.currentPlaylists().firstOrNull { it.id == id }?.guideShiftMinutes ?: return
        if (before == minutes) return
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(guideShiftMinutes = minutes) else it } }
        restoreShiftedGuide()
    }

    /** A playlist's catch-up time shift: only the next catch-up link changes, nothing reloads. */
    suspend fun setPlaylistCatchupShift(id: String, minutes: Int) {
        prefs.updatePlaylists { list -> list.map { if (it.id == id) it.copy(catchupShiftMinutes = minutes) else it } }
    }

    /** A guide source's time shift: the guide is matched and stored again with it. */
    suspend fun setEpgShift(id: String, minutes: Int) {
        val before = prefs.currentEpgSources().firstOrNull { it.id == id }?.shiftMinutes ?: return
        if (before == minutes) return
        prefs.updateEpgSources { list -> list.map { if (it.id == id) it.copy(shiftMinutes = minutes) else it } }
        restoreShiftedGuide()
    }

    private fun restoreShiftedGuide() {
        // Past listings from the Xtream API are fetched again (with the new shift) as you browse.
        archiveCoverage.clear()
        rematchEpg()
    }

    private suspend fun rebuild() {
        manualQueued.value = true
        refreshQueue.submit(GuideRefreshRequest(download = false, rebuildChannels = true, quiet = true))
    }

    /** "Hide stray entries" switched: the channel list is made again from the downloaded playlists. */
    fun rebuildChannelList() {
        scope.launch { rebuild() }
    }

    private val refreshQueue = GuideRefreshQueue(scope) { initial, drain ->
        mutex.withLock {
            var request = drain()?.let(initial::merge) ?: initial
            var forceMatch = false
            var forceRead = false
            var automatic = request.automatic
            var quiet = request.quiet || automatic
            val t0 = System.currentTimeMillis()
            LIVE_REPORT.add(if (automatic) "Update check started" else "Update started")
            runCatching { sweepStrayTempFiles() }.onFailure { Log.w(TAG, "Temp file sweep failed", it) }
            // Off screen, Android freezes the app and the update with it: ask to carry on. One
            // started by itself only asks where there is room, so a weak box leaves the app in
            // front alone and finishes when this one is opened again.
            val keepGoing = scope.launch {
                BackgroundWork.appResumed.collect { resumed ->
                    if (!resumed && (!automatic || roomForSecondTask())) GuideUpdateJob.ask(context)
                }
            }
            try {
                do {
                    automatic = automatic && request.automatic
                    quiet = quiet && (request.quiet || request.automatic)
                    if (!automatic) manualQueued.value = false
                    routineRun = quiet
                    forceMatch = forceMatch || request.forceEpg
                    forceRead = forceRead || request.forceGuideRead
                    // The queue owns its coroutine; explicitly retain automatic work's low
                    // priority marker instead of inheriting the submitting caller's context.
                    withContext(if (automatic) BackgroundWork.quietUpdate else Dispatchers.IO) {
                        if (request.rebuildChannels) rebuildLocked(matchGuide = false)
                        routineRun = quiet
                        if (request.download) refreshBody(request.forcePlaylists, request.forceEpg, request.forceIds, automatic)
                    }
                    val next = drain() ?: break
                    LIVE_REPORT.add("Update: queued changes included before matching the guide")
                    request = next
                } while (true)
                withContext(if (automatic) BackgroundWork.quietUpdate else Dispatchers.IO) {
                    finishGuideRefresh(forceMatch, forceRead, automatic)
                }
            } finally {
                routineRun = false
                if (automatic) lastAutoCheckAt = System.currentTimeMillis()
                LIVE_REPORT.add("Update finished in ${(System.currentTimeMillis() - t0) / 1000} s")
                // Stopped first, so it can't ask again after the job is given back.
                withContext(kotlinx.coroutines.NonCancellable) { keepGoing.cancelAndJoin() }
                GuideUpdateJob.done(context)
            }
            runCatching { sweepLeftoverFiles() }.onFailure { Log.w(TAG, "Leftover file sweep failed", it) }
        }
    }

    private suspend fun refreshInternal(
        forcePlaylists: Boolean,
        forceEpg: Boolean,
        forceIds: Set<String> = emptySet(),
        quiet: Boolean = false,
        rebuildChannels: Boolean = false,
        forceGuideRead: Boolean = forceEpg,
    ) {
        val automatic = !rebuildChannels && !forcePlaylists && !forceEpg && forceIds.isEmpty()
        if (!automatic) manualQueued.value = true
        refreshQueue.submit(GuideRefreshRequest(
            rebuildChannels = rebuildChannels, forcePlaylists = forcePlaylists,
            forceEpg = forceEpg, forceIds = forceIds, automatic = automatic,
            forceGuideRead = forceGuideRead,
            quiet = quiet || (rebuildChannels && _channels.value.isNotEmpty()),
        ))
    }

    /** When the last automatic check finished (see [refreshIfStale]). */
    @Volatile private var lastAutoCheckAt = 0L

    /** Manual work wakes an automatic check waiting for playback to finish. */
    private val manualQueued = MutableStateFlow(false)

    /**
     * Something asked for by hand that needs the guide to itself. An automatic update holds the
     * guide while it waits for playback to end, so it's told to get on with it first.
     */
    private suspend fun <T> withManualLock(block: suspend () -> T): T {
        manualQueued.value = true
        return mutex.withLock {
            manualQueued.value = false
            block()
        }
    }

    private suspend fun waitForUpdateWindow(automatic: Boolean) {
        if (!automatic || manualQueued.value) return
        if (_channels.value.isNotEmpty()) {
            BackgroundWork.awaitLiveTune(manualQueued)
            BackgroundWork.awaitRemoteIdle(manualQueued)
        }
        if (!(BackgroundWork.nuvioPlaying.value || BackgroundWork.liveHold.value) || manualQueued.value) return
        LIVE_REPORT.add("Update check waiting while a channel is playing full screen or Nuvio's player is open")
        kotlinx.coroutines.flow.combine(BackgroundWork.nuvioPlaying, BackgroundWork.liveHold, manualQueued) { playing, hold, manual -> (!playing && !hold) || manual }
            .first { it }
    }

    /**
     * Deletes saved guide and playlist files no source uses any more. A playlist's built-in
     * guide is saved under a name made from its web address, so removing the playlist, or the
     * provider changing that address (a new domain, a new login), left the old file behind for
     * good. Guides are often 50–200 MB, and a box with little storage left slows right down.
     * Only files untouched for two weeks go, so a guide that's just turned off for a while, or
     * a source being added right now, is left alone (one turned back on is downloaded again).
     */
    private suspend fun sweepLeftoverFiles() {
        val now = System.currentTimeMillis()
        val oldEnough = now - 14L * 24 * HOUR
        val guideIds = collectEpgTargets().mapTo(HashSet()) { it.fileId }
        prefs.currentEpgSources().forEach { guideIds += it.id }
        val playlistIds = HashSet<String>()
        for (playlist in prefs.currentPlaylists()) {
            playlistIds += playlist.id
            xtreamLineupFile(playlist)?.let { playlistIds += it.nameWithoutExtension }
        }
        var freed = 0L
        var count = 0
        fun sweep(dir: File, idOf: (String) -> String, keep: Set<String>) {
            dir.listFiles()?.forEach { f ->
                if (!f.isFile || f.lastModified() > oldEnough) return@forEach
                if (idOf(f.name) in keep) return@forEach
                val size = f.length()
                if (f.delete()) { freed += size; count++ }
            }
        }
        sweep(epgDir, { it.substringBefore(".xml").substringBefore(".tmp") }, guideIds)
        sweep(playlistDir, { it.substringBefore(".m3u").substringBefore(".tmp") }, playlistIds)
        if (count > 0) LIVE_REPORT.add("Cleanup: deleted $count saved guide/playlist files no source uses (${freed / (1024 * 1024)} MB freed)")
    }

    /**
     * Half-written download files (".tmp") left by an update that was cut off when the app was
     * closed or the box lost power. A big guide's can be 100 MB or more, and on a box that is
     * nearly full that space is what the next update needs. Only ones untouched for an hour go,
     * so nothing being written right now is touched.
     */
    private fun sweepStrayTempFiles() {
        val cutoff = System.currentTimeMillis() - HOUR
        var freed = 0L
        var count = 0
        listOf(epgDir, playlistDir, baseDir).forEach { dir ->
            dir.listFiles()?.forEach { f ->
                if (!f.isFile || !f.name.endsWith(".tmp") || f.lastModified() > cutoff) return@forEach
                val size = f.length()
                if (f.delete()) { freed += size; count++ }
            }
        }
        if (count > 0) LIVE_REPORT.add("Cleanup: deleted $count unfinished download file(s) from an update that was cut off (${freed / (1024 * 1024)} MB freed)")
    }

    private suspend fun refreshBody(
        forcePlaylists: Boolean,
        forceEpg: Boolean,
        forceIds: Set<String>,
        automatic: Boolean
    ) {
        val settings = prefs.currentSettings()
        val now = System.currentTimeMillis()
        val playlists = prefs.currentPlaylists().filter { it.liveEnabled }
        var changed = false
        // Playlists downloaded for the first time (just added): the channel list is still read
        // from every saved playlist, but the message only names these.
        val newlyAdded = ArrayList<String>()
        val playlistsT0 = System.currentTimeMillis()
        for (pl in playlists) {
            waitForUpdateWindow(automatic)
            val file = playlistFile(pl.id)
            val stale = !file.exists() ||
                now - file.lastModified() > settings.playlistRefreshHours.coerceAtLeast(1) * HOUR
            if (forcePlaylists || stale || pl.id in forceIds) {
                LIVE_REPORT.add("Checking playlist \"${pl.name}\" for updates")
                setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_playlist, pl.name))
                val before = if (file.exists()) file.length() to file.lastModified() else null
                val result = runCatching {
                    if (pl.hasCatalog || pl.isAddon) {
                        val old = if (file.exists()) File(file.parentFile, file.name + ".prev").also { file.copyTo(it, overwrite = true) } else null
                        when {
                            pl.isAddon -> downloadAddonList(pl, file)
                            pl.isStalker -> downloadStalker(pl, file)
                            else -> downloadXtream(pl, file)
                        }
                        // Xtream lists are rebuilt each time: unchanged if identical to before.
                        val unchanged = old != null && sameDecoded(old, file)
                        old?.delete()
                        if (!unchanged) markChanged(file)
                        LIVE_REPORT.add(if (unchanged) "Playlist \"${pl.name}\": no changes" else "Playlist \"${pl.name}\": new content")
                        !unchanged
                    } else downloadM3u(pl, file, full = forcePlaylists || pl.id in forceIds)
                }
                // M3U links from Xtream providers (get.php with a login): the account's details.
                if (!pl.hasCatalog && !pl.isAddon) refreshM3uAccount(pl)
                val err = result.exceptionOrNull()?.let { e ->
                    if (pl.isStalker) com.nuvio.tv.livetv.stalker.StalkerGateway.safeUpdateError(e) else when (e) {
                        is java.net.UnknownHostException -> statusText(R.string.iptv_repository_status_unknown_host_address,
                            e.message?.substringAfter("\"")?.substringBefore("\"") ?: statusText(R.string.iptv_repository_status_address))
                        is java.net.SocketTimeoutException -> statusText(R.string.iptv_repository_status_provider_timeout)
                        else -> e.message ?: e.javaClass.simpleName
                    }
                }
                prefs.updatePlaylists { list ->
                    list.map {
                        if (it.id == pl.id) it.copy(lastUpdatedMs = if (err == null) now else it.lastUpdatedMs, lastError = err) else it
                    }
                }
                if (err != null) {
                    // Stored lastError stays English (reports); the notice shows the user's language.
                    val noticeErr = if (pl.isStalker) result.exceptionOrNull()?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.safeUpdateErrorRes(it).resolve(context.withAppLocale()) } ?: err else err
                    LiveTvNotice.show(statusText(R.string.iptv_repository_status_playlist_update_failed, pl.name, if (pl.isStalker || pl.isAddon) noticeErr else result.exceptionOrNull()?.let { playlistNoticeError(it) }.orEmpty()), retry = true)
                    Log.w(TAG, "Playlist ${pl.name} failed: $err")
                    LIVE_REPORT.add("Playlist \"${pl.name}\" failed: $err" + if (pl.isXtream) " (Xtream login: server ${if (pl.xtreamServer.isBlank()) "missing" else "set"}, user ${if (pl.xtreamUsername.isBlank()) "missing" else "set"}, password ${if (pl.xtreamPassword.isBlank()) "missing" else "set"})" else "")
                }
                if (before == null && file.exists()) newlyAdded += pl.name
                if (result.getOrNull() == true || (before == null && file.exists())) changed = true
            } else if (!pl.hasCatalog && !pl.isAddon && pl.m3uLogin == null && !pl.vodInPlaylist && file.exists() && linkLoginChecked.add(pl.id)) {
                // Playlists saved before movies, series and logins were read from their links:
                // looked at once per start, so On Demand doesn't wait for the next playlist update.
                refreshM3uAccount(pl)
            }

            val lineup = xtreamLineupFile(pl) ?: continue
            val forceLineup = forcePlaylists || pl.id in forceIds
            val lineupStale = !lineup.exists() ||
                now - lineup.lastModified() > settings.playlistRefreshHours.coerceAtLeast(1) * HOUR
            if (forceLineup || lineupStale) {
                try {
                    val updated = download(
                        pl.lineupM3uUrl.orEmpty(), lineup, DEFAULT_UA,
                        full = forceLineup, checkPlaylist = true
                    )
                    changed = changed || updated
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    val message = statusText(R.string.iptv_repository_xtream_lineup_failed, pl.name)
                    LIVE_REPORT.add(message)
                    if (forceLineup || !lineup.exists()) LiveTvNotice.show(message)
                }
            }
        }

        // Build channels first so EPG matching knows which channels exist.
        if (changed || _channels.value.isEmpty()) {
            waitForUpdateWindow(automatic)
            setStatus(loading = true, message = addingMessage(newlyAdded) ?: statusText(R.string.iptv_repository_status_reading_channels))
            buildChannels(addingMessage(newlyAdded))
            saveChannels() // so the next start uses it straight away
        }

        LIVE_REPORT.add("Guide update: playlist downloads/channel preparation took ${System.currentTimeMillis() - playlistsT0} ms")
        val guidesT0 = System.currentTimeMillis()
        val epgTargets = collectEpgTargets()
        // Files saved by earlier versions, unzipped: zipped once (see download()).
        (epgTargets.map { epgFile(it.fileId) } + playlists.map { playlistFile(it.id) }).forEach { zipInPlace(it) }
        class Due(val target: EpgTarget, val file: File, val full: Boolean)
        suspend fun fetch(due: Due): Result<Boolean> {
            val target = due.target
            val file = due.file
            setStatus(loading = true, message = statusText(R.string.iptv_repository_status_downloading_guide, target.name))
            LIVE_REPORT.add("Downloading guide \"${target.name}\" (user agent: ${target.userAgent.ifBlank { "app default" }})")
            return runCatching {
                if (target.url.startsWith("stalker:")) {
                    val source = playlists.firstOrNull { it.id == target.playlistId }
                        ?: throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
                    downloadStalkerGuide(source, file, settings)
                } else if (target.url.startsWith("addon:")) {
                    // As saved now: the list may have just been found at a new address above.
                    val source = prefs.currentPlaylists().firstOrNull { it.id == target.playlistId }
                        ?: throw AddonChannels.AddonLinkException(statusText(R.string.iptv_repository_addon_list_removed))
                    downloadAddonGuide(source, file, settings)
                } else downloadGuide(target, file, full = due.full)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
        suspend fun record(due: Due, result: Result<Boolean>) {
            if (result.getOrNull() == true) changed = true
            val target = due.target
            val isStalkerGuide = target.url.startsWith("stalker:")
            val isAddonGuide = target.url.startsWith("addon:")
            val err = result.exceptionOrNull()?.let {
                if (isStalkerGuide) com.nuvio.tv.livetv.stalker.StalkerGateway.safeUpdateError(it) else it.message ?: it.javaClass.simpleName
            }
            if (target.sourceId != null) {
                prefs.updateEpgSources { list ->
                    list.map { if (it.id == target.sourceId) it.copy(lastUpdatedMs = if (err == null) now else it.lastUpdatedMs, lastError = err) else it }
                }
            }
            if (err != null) {
                // Stored lastError stays English (reports); the notice shows the user's language.
                val noticeErr = if (isStalkerGuide) result.exceptionOrNull()?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.safeUpdateErrorRes(it).resolve(context.withAppLocale()) } ?: err else err
                LiveTvNotice.show(statusText(R.string.iptv_repository_status_guide_update_failed, target.name, if (isStalkerGuide || isAddonGuide) noticeErr else result.exceptionOrNull()?.let { plainDownloadError(it) }.orEmpty()), retry = true)
                Log.w(TAG, "EPG ${target.name} failed: $err")
                LIVE_REPORT.add("Guide \"${target.name}\" failed: $err")
            }
        }

        val waiting = ArrayDeque<Due>()
        for (target in epgTargets) {
            val file = epgFile(target.fileId)
            val stale = !file.exists() ||
                now - file.lastModified() > settings.epgRefreshHours.coerceAtLeast(1) * HOUR
            // A playlist saved again (its login, user agent…): its own guide is downloaded again too.
            val forcedHere = target.sourceId in forceIds || target.playlistId in forceIds || target.alsoFor.any { it in forceIds }
            if (forceEpg || stale || forcedHere || guideHoles || (target.sourceId == null && changed && !file.exists())) {
                // Also whole when the guide has gone stale: a provider that keeps answering
                // "not changed" to the short check left channels without listings overnight.
                waiting += Due(target, file, full = forceEpg || forcedHere || stale || guideHoles)
            }
        }
        // Stalker and add-on guides ask their server many things in one session: left on their own.
        fun plain(due: Due) = !due.target.url.startsWith("stalker:") && !due.target.url.startsWith("addon:")
        while (waiting.isNotEmpty()) {
            waitForUpdateWindow(automatic)
            val first = waiting.removeFirst()
            val second = waiting.firstOrNull()?.takeIf { plain(first) && plain(it) && roomForSecondTask() }
                ?.also { waiting.removeFirst() }
            if (second == null) {
                record(first, fetch(first))
                continue
            }
            LIVE_REPORT.add("Guide update: downloading two guides at once")
            val results = kotlinx.coroutines.coroutineScope {
                listOf(first, second).map { due -> async { fetch(due) } }.map { it.await() }
            }
            listOf(first, second).zip(results).forEach { (due, result) ->
                // A server that won't send two at once: the one turned down is asked again alone.
                val again = if (result.isFailure) {
                    LIVE_REPORT.add("Guide \"${due.target.name}\": failed beside another download, trying it by itself")
                    fetch(due)
                } else result
                record(due, again)
            }
        }

        LIVE_REPORT.add("Guide update: guide downloads took ${System.currentTimeMillis() - guidesT0} ms")
    }

    /**
     * A guide file that had more days than were kept when it was read, a while ago: reading it
     * again brings the later days in, even though the file itself hasn't changed.
     */
    private fun laterDaysDue(state: EpgDatabase.SourceState, futureMs: Long, now: Long): Boolean =
        now - state.made > REUSE_MAX_AGE_MS && (state.meta.values.maxOfOrNull { it.lastStop } ?: 0L) >= state.made + futureMs - HOUR

    /** When a guide was last read again for its later days: one that can't be read isn't tried at every check. */
    @Volatile private var laterDaysTriedAt = 0L

    private suspend fun laterDaysDue(settings: LiveTvSettings, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
        val futureMs = settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
        val now = System.currentTimeMillis()
        if (now - laterDaysTriedAt < LATER_DAYS_RETRY_MS) return@withContext false
        val due = targets.any { t ->
            // Only the file the stored listings came from: a newer copy that was refused (broken, or
            // nearly empty) would be refused again, after reading all of it.
            epgFile(t.fileId).exists() && runCatching { guideDb.sourceState(t.fileId) }.getOrNull()?.let {
                laterDaysDue(it, futureMs, now) && it.stamp == targetStamp(t) + guideWindowStamp(settings)
            } == true
        }
        if (due) laterDaysTriedAt = now
        due
    }

    /** What a guide's stored listings depend on besides the file itself: the hours kept. */
    private fun guideWindowStamp(settings: LiveTvSettings): String = "|${settings.epgPastHours}|${settings.epgFutureDays}"

    private suspend fun finishGuideRefresh(forceMatch: Boolean, forceRead: Boolean, automatic: Boolean) {
        val settings = prefs.currentSettings()
        val targets = collectEpgTargets()
        // Source/account timestamps and playback URLs are not matching inputs. Explicit guide
        // repair still reads every file, even if the downloaded XML was unchanged.
        val stored = runCatching { guideDb.fingerprint() }.getOrNull()
        if (forceMatch || guideHoles || stored != guideFingerprint(settings, targets) ||
            (_programs.value.isEmpty() && (!guideInDb || storedGuideEmpty)) || laterDaysDue(settings, targets)) {
            // Always rematch manual updates, so a new channel, override or time window can
            // invalidate a stored source. Preserve recovery from missing or rejected data.
            val reread = forceRead || (forceMatch &&
                (guideHoles || storedGuideEmpty || stored == null || readGuideCollapse() != null))
            storedGuideEmpty = false
            guideHoles = false
            waitForUpdateWindow(automatic)
            setStatus(loading = true, message = statusText(R.string.iptv_repository_status_matching_data))
            val t0 = System.currentTimeMillis()
            if (!forceMatch && dropRemovedPlaylistsFromGuide(settings, targets)) {
                LIVE_REPORT.add("Guide update: kept unaffected playlists' listings")
            } else buildPrograms(settings, targets, forceRead = reread)
            LIVE_REPORT.add("Guide update: final matching/storage took ${System.currentTimeMillis() - t0} ms")
        } else LIVE_REPORT.add("Guide update: matching inputs unchanged; kept the stored guide")
        _status.value = LiveTvStatus(loading = false, loadedOnce = true)
    }

    /**
     * [waitForMovie]: the start-up load. When the saved copy is out of date and has to be read
     * again from the playlist or guide files, that waits while a movie or episode plays in Nuvio's
     * player: those reads take hundreds of MB, and the video stalled while memory was cleared.
     * (Automatic updates already wait the same way; the quick read of the saved copy never does.)
     */
    private suspend fun rebuildLocked(matchGuide: Boolean = true, waitForMovie: Boolean = false) {
        // Reading the saved channels and guide takes a second or two and changes nothing, so no
        // "Loading channels…" bubble for it (people took it for a full reload every time). The
        // bubble only shows if the playlists really have to be read again.
        setStatus(loading = true, message = null, quiet = true)
        // The channel list as it was last read, when no playlist has changed since: Live TV
        // (Favorites included) appears straight away instead of re-reading every playlist file.
        var t0 = System.currentTimeMillis()
        // The stored guide is read at the same time as the channel list (it only has to be
        // checked against the channels afterwards), so the two waits overlap.
        val guidePreRead = if (matchGuide) scope.async(Dispatchers.IO) { preReadGuide() } else null
        try {
        val savedUsed = loadSavedChannels()
        // The saved list was out of date but is on screen anyway (see loadSavedChannels).
        val shownOutdated = !savedUsed && _channels.value.isNotEmpty()
        // Channels are already there: bringing them and the guide up to date isn't announced.
        // (Only a first setup, with nothing to show yet, says what it's doing.)
        if (savedUsed || shownOutdated) routineRun = true
        var guideShown = false
        val pre = if (shownOutdated) guidePreRead?.await() else null
        if (pre?.fingerprint != null) {
            // The stored guide too, as it was, while the changed playlists are read again.
            guideShown = showStoredGuide(pre, checkGaps = false, targets = emptyList())
            if (guideShown) LIVE_REPORT.add("Saved channels and stored guide shown while the channel list is brought up to date")
        }
        if (!savedUsed) {
            if (waitForMovie) awaitMovieForStartupRead("channel list")
            // No bubble here: buildChannels says so itself for each playlist it has to read.
            buildChannels()
            saveChannels()
            LIVE_REPORT.add("Channel list updated: ${_channels.value.size} in ${System.currentTimeMillis() - t0} ms")
        } else {
            LIVE_REPORT.add("Saved channel list used: ${_channels.value.size} channels in ${System.currentTimeMillis() - t0} ms")
            carryOverRenamedChannels(null, _channels.value)
        }
        if (!matchGuide) return
        val targets = collectEpgTargets()
        val settings = prefs.currentSettings()
        // The guide as it was last matched, if nothing it depends on has changed: the guide
        // fills in straight away instead of re-reading every guide file at each start.
        t0 = System.currentTimeMillis()
        if (!loadGuideFromDb(settings, targets, guidePreRead?.await(), alreadyShown = guideShown)) {
            if (dropRemovedPlaylistsFromGuide(settings, targets)) {
                LIVE_REPORT.add("Guide kept: turned-off playlists' channels taken out in ${System.currentTimeMillis() - t0} ms")
            } else {
                if (waitForMovie) awaitMovieForStartupRead("guide")
                buildPrograms(settings, targets)
                LIVE_REPORT.add("Guide re-read from guide files in ${System.currentTimeMillis() - t0} ms")
            }
        } else {
            LIVE_REPORT.add("Stored guide used: ${_programs.value.size} channels with listings in ${System.currentTimeMillis() - t0} ms")
        }
        } finally { routineRun = false }
        _status.value = LiveTvStatus(loading = false, loadedOnce = true)
    }

    /** See [rebuildLocked]: waits while a movie or episode plays, and says so in the report. */
    private suspend fun awaitMovieForStartupRead(what: String) {
        if (!BackgroundWork.onDemandPlaying.value) return
        val t0 = System.currentTimeMillis()
        BackgroundWork.awaitOnDemandIdle()
        LIVE_REPORT.add("Start-up $what read waited ${(System.currentTimeMillis() - t0) / 1000} s for the movie or episode to finish")
    }

    /** Which parts of a saved copy's fingerprint differ (for the start-up report). */
    private fun fingerprintDiff(old: String, new: String): String {
        val a = old.split('|', ',').toSet()
        val b = new.split('|', ',').toSet()
        val changed = (b - a).take(4).joinToString("; ") { it.take(60) }
        return if (changed.isBlank()) "format changed" else "changed: $changed"
    }

    // ---------------------------------------------------------------- saved channel list

    private val savedChannelsFile get() = File(baseDir, "channels_cache3.bin")

    internal fun indexedSavedGroup(groupId: String, generation: String? = null): SavedChannelIndex.Group? =
        SavedChannelIndex.readGroup(savedChannelsFile, groupId, generation)

    /** Everything the channel list is built from; a different value means it must be re-read. */
    private suspend fun channelsFingerprint(
        playlists: List<PlaylistSource>? = null
    ): String {
        val sb = StringBuilder().append(CHANNELS_CACHE_VERSION).append('|')
        (playlists ?: prefs.currentPlaylists().filter { it.liveEnabled }).forEach { pl ->
            sb.append(playlistSegment(pl)).append(',')
        }
        return sb.toString()
    }

    /** One playlist's part of [channelsFingerprint]: the same value means its channels are unchanged. */
    private suspend fun playlistSegment(pl: PlaylistSource): String {
        val f = playlistFile(pl.id)
        val sb = StringBuilder()
        sb.append(pl.id).append(':').append(pl.name.hashCode()).append(':').append(pl.effectiveUserAgent.hashCode())
            .append(':').append(f.length()).append(':').append(contentStamp(f))
        // M3U links: the chosen stream format changes the channel links (Auto adds nothing,
        // so lists saved before this setting existed stay valid).
        if (!pl.hasCatalog && pl.streamFormat != "auto") sb.append(":fmt=").append(pl.streamFormat)
        xtreamLineupFile(pl)?.let { lineup ->
            sb.append(":lineup=").append(lineup.nameWithoutExtension)
                .append(':').append(lineup.length()).append(':').append(contentStamp(lineup))
        }
        if (pl.isStalker) sb.append(":stalker=").append(pl.stalkerConfig?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.configIdentity(it) } ?: "invalid")
        // Stray entries are left out unless that's switched off. Only "off" is added, so lists
        // saved before this setting existed stay valid (they're cleaned at the next update).
        if (!pl.isStalker && !prefs.currentSettings().hideStrayEntries) sb.append(":stray=off")
        // Playlist reading version: changing it makes each playlist read once more after an
        // update, so channels saved by an older version pick up what it couldn't read (the
        // newer Kodi DRM lines). The saved list still shows right away while that happens.
        if (!pl.isStalker) sb.append(":read=2")
        return sb.toString()
    }

    /**
     * Saved channel list, format 3: not zipped (unzipping cost more than reading a slightly
     * bigger file on TV boxes), and text that repeats across channels (playlist, group,
     * catch-up type) stored once and referred to by number. Faster to read, less memory.
     */
    private suspend fun loadSavedChannels(): Boolean = withContext(Dispatchers.IO) {
        runCatching { File(baseDir, "channels_cache.bin").delete() } // the old zipped format
        val file = savedChannelsFile
        if (!file.exists()) return@withContext false
        val livePlaylists = prefs.currentPlaylists().filter { it.liveEnabled }
        val expected = channelsFingerprint(livePlaylists)
        runCatching {
            java.io.DataInputStream(java.io.BufferedInputStream(file.inputStream(), 256 * 1024)).use { input ->
                val stored = input.readUTF()
                // Out of date: only the playlists that changed are read again (see
                // [buildChannels]); the others' channels are taken from here as they are.
                val outdated = stored != expected
                if (outdated) {
                    LIVE_REPORT.add("Saved channel list out of date: ${fingerprintDiff(stored, expected)}")
                    if (stored.substringBefore('|').toIntOrNull() !in 8..CHANNELS_CACHE_VERSION) return@withContext false
                }
                val storedVersion = stored.substringBefore('|').toInt()
                val epg = HashMap<String, List<String>>()
                repeat(input.readInt()) {
                    val id = input.readUTF()
                    epg[id] = List(input.readInt()) { input.readUTF() }
                }
                val table = Array(input.readInt()) { input.readUTF() }
                val count = input.readInt()
                val list = ArrayList<LiveChannel>(count)
                // Channels from a playlist that's turned off (a list saved while one was being
                // switched off): left out, and the saved copy is put right.
                val liveIds = livePlaylists.mapTo(HashSet()) { it.id }
                var strayFound = false
                repeat(count) {
                    val channel = readSavedChannel(input, table, storedVersion)
                    if (channel.sourceId !in liveIds) strayFound = true else list += channel
                }
                embeddedEpgUrls.clear()
                embeddedEpgUrls.putAll(epg.filterKeys { it in liveIds })
                if (outdated || strayFound) {
                    if (strayFound && !outdated) LIVE_REPORT.add("Saved channel list had channels from a turned-off playlist: taking them out")
                    // Kept for [buildChannels] (it reuses the playlists that haven't changed and
                    // lets go of this straight after), stream links included for renamed channels.
                    // Older rows are still displayed, but their cached playlist files need
                    // parsing once more to populate the newly stored metadata.
                    val savedSegments = if (storedVersion >= 10) segmentsOf(stored) else emptyMap()
                    reusable = Reusable(list, savedSegments)
                    // Shown as it is in the meantime: the channels (and the stored guide) are on
                    // screen straight away while the playlists that changed are read again,
                    // instead of an empty Live TV until that's done. (An update cut short, for
                    // one, left the saved list out of date and every start looked like a reload.)
                    if (list.isNotEmpty()) {
                        loadGroupOrder()
                        _channels.value = list
                        builtSegments = savedSegments
                    }
                    return@withContext false
                }
                loadGroupOrder()
                _channels.value = list
                builtSegments = segmentsOf(stored)
                true
            }
        }.getOrElse {
            Log.w(TAG, "Saved channel list unreadable", it)
            reusable = null
            false
        }
    }

    /** Channels from the saved list kept for [buildChannels], with each playlist's fingerprint part. */
    private class Reusable(val channels: List<LiveChannel>, val segments: Map<String, String>)
    @Volatile private var reusable: Reusable? = null

    /** Each playlist's part of the fingerprint the current channel list was read with. */
    @Volatile private var builtSegments: Map<String, String> = emptyMap()

    /** Startup playback may use the published channels before the guide, but only if the
     * playlist has already been read from its current inputs. */
    internal suspend fun startupChannelIsCurrent(channel: LiveChannel): Boolean = withContext(Dispatchers.IO) {
        val source = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId && it.liveEnabled }
            ?: return@withContext false
        builtSegments[source.id] == playlistSegment(source) && _channels.value.any { it === channel }
    }

    /** Splits a fingerprint into each playlist's part, by playlist id. */
    private fun segmentsOf(fingerprint: String): Map<String, String> =
        fingerprint.substringAfter('|').split(',').filter { it.isNotBlank() }.associateBy { it.substringBefore(':') }

    private suspend fun saveChannels() = withContext(BackgroundWork.cpu()) {
        // Labelled with the playlists the list was actually read from, not the ones on now: a
        // playlist switched on or off while it was being read makes the next start read again.
        val fingerprint = CHANNELS_CACHE_VERSION.toString() + "|" + builtSegments.values.joinToString("") { "$it," }
        runCatching {
            val list = _channels.value
            // Text shared by many channels, stored once.
            val index = LinkedHashMap<String, Int>()
            fun id(v: String): Int = index.getOrPut(v) { index.size }
            list.forEach { c ->
                id(c.sourceId); id(c.sourceName); id(c.groupId); id(c.group)
                c.headers.keys.forEach { id(it) }
                c.catchup?.let { id(it.type) }
                c.drm?.let { id(it.scheme) }
            }
            val tmp = File(baseDir, "channels_cache3.tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(tmp.outputStream(), 256 * 1024)).use { out ->
                out.writeUTF(fingerprint)
                out.writeInt(embeddedEpgUrls.size)
                embeddedEpgUrls.forEach { (eid, urls) -> out.writeUTF(eid); out.writeInt(urls.size); urls.forEach { out.writeUTF(it) } }
                out.writeInt(index.size)
                index.keys.forEach { out.writeUTF(it) }
                out.writeInt(list.size)
                val groupIndex = SavedChannelIndex.Builder()
                list.forEach { c ->
                    groupIndex.record(index.getValue(c.groupId), out.size())
                    writeSavedChannel(out, c, index)
                }
                groupIndex.write(out)
            }
            if (!tmp.renameTo(savedChannelsFile)) { tmp.copyTo(savedChannelsFile, overwrite = true); tmp.delete() }
        }.onFailure { Log.w(TAG, "Couldn't save the channel list", it) }
    }

    // ---------------------------------------------------------------- saved guide

    /** Assign EPG needs the full guide-channel lists, which the saved guide skips. */
    @Volatile private var epgDetailsPending = false

    // ---------------------------------------------------------------- hidden channels

    /** The channels the stored guide left out (hidden in every profile), as last stored. */
    private val skippedFile get() = File(baseDir, "guide_skipped.txt")
    @Volatile private var guideSkipped: Set<String>? = null

    private fun saveSkipped(keys: Set<String>) {
        guideSkipped = keys
        runCatching {
            val tmp = File(baseDir, skippedFile.name + ".tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(java.util.zip.GZIPOutputStream(tmp.outputStream()))).use { out ->
                out.writeInt(keys.size)
                keys.forEach { out.writeUTF(it) }
            }
            if (!tmp.renameTo(skippedFile)) { tmp.copyTo(skippedFile, overwrite = true); tmp.delete() }
        }
    }

    /** Null for a guide stored before channels were left out (it has everything). */
    private fun loadSkipped(): Set<String>? = guideSkipped ?: runCatching {
        if (!skippedFile.exists()) return@runCatching null
        java.io.DataInputStream(java.io.BufferedInputStream(java.util.zip.GZIPInputStream(skippedFile.inputStream()))).use { input ->
            HashSet<String>().apply { repeat(input.readInt()) { add(input.readUTF()) } }
        }
    }.getOrNull()?.also { guideSkipped = it }

    private var hiddenWatch: kotlinx.coroutines.Job? = null

    /** Follows hiding and showing groups and channels (in any profile) once the guide is loaded. */
    private fun watchHidden() {
        if (hiddenWatch != null) return
        hiddenWatch = scope.launch {
            // The first value is how things already were, not something just hidden or shown.
            var changed = false
            prefs.hiddenEverywhere.collectLatest {
                val byHand = changed
                changed = true
                delay(2_000) // a few changes in a row are handled together
                // Once started, finished (a newer change waits its turn instead of cutting it short).
                withContext(kotlinx.coroutines.NonCancellable) { if (byHand) withManualLock { syncHidden() } else mutex.withLock { syncHidden() } }
            }
        }
    }

    /**
     * Keeps the stored guide in step with what's hidden everywhere:
     *  - newly hidden channels: their listings are deleted (nothing is read);
     *  - channels shown again: the guide is read from the saved guide files, so they get listings.
     */
    private suspend fun syncHidden() = withContext(Dispatchers.IO) {
        if (!guideInDb) return@withContext
        val channels = _channels.value
        if (channels.isEmpty()) return@withContext
        val hidden = prefs.currentHiddenEverywhere()
        val nowHidden = channels.filter { hidden.hides(it.key, it.groupId) }.mapTo(HashSet()) { it.key }
        val skipped = loadSkipped() ?: emptySet() // older guides stored every channel
        val keys = channels.mapTo(HashSet()) { it.key }
        val shownAgain = skipped.filter { it in keys && it !in nowHidden }
        if (shownAgain.isNotEmpty()) {
            LIVE_REPORT.add("Guide: ${shownAgain.size} channels shown again, reading their listings")
            setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_guide))
            buildPrograms(prefs.currentSettings(), collectEpgTargets())
            _status.value = LiveTvStatus(loading = false, loadedOnce = true)
            return@withContext
        }
        val newlyHidden = nowHidden - skipped
        if (newlyHidden.isEmpty()) return@withContext
        runCatching { guideDb.deleteChannels(newlyHidden) }.onFailure { Log.w(TAG, "Couldn't drop hidden listings", it) }
        rangeMutex.withLock {
            guideShowing.incrementAndGet()
            rangeBusy.set(0)
            guideNowNext.removeAll(newlyHidden)
            guideRangeCache.removeAll(newlyHidden)
            fullRangeChannels.removeAll(newlyHidden)
            _programs.value = _programs.value - newlyHidden
        }
        _guideGeneration.value++
        saveSkipped(skipped.filterTo(HashSet()) { it in keys } + newlyHidden)
        scheduleCompact()
    }

    private var compactJob: kotlinx.coroutines.Job? = null

    /** Gives the guide database's empty space back, a little after a big change, out of the way. */
    private fun scheduleCompact() {
        compactJob?.cancel()
        compactJob = scope.launch {
            delay(30_000)
            BackgroundWork.awaitIdle()
            mutex.withLock { withContext(Dispatchers.IO) { guideDb.compact() } }
        }
    }

    /**
     * What Assign EPG needs when the stored guide was used: only the guides' channel lists. It
     * used to read every guide again here (minutes on big guides, "Reading guide…" as soon as
     * Assign EPG opened), but the automatic matches come from the stored guide and the channel
     * lists are saved or read on their own, which is all Assign EPG uses.
     */
    fun ensureEpgDetails() {
        if (!epgDetailsPending) return
        epgDetailsPending = false
        ensureSourceLists()
    }

    private val savedGuideFile get() = File(baseDir, "guide_cache.bin")

    // ---------------------------------------------------------------- guide database

    /** Now/next is a pair of rows, not proof that a contiguous time window was read. */
    private val noBaseWindow = GuideRangeCache.Window(Long.MAX_VALUE, Long.MIN_VALUE)
    @Volatile private var guideInDb = false
    /** The stored guide turned out to have no listings around now: match the guides again. */
    @Volatile private var storedGuideEmpty = false

    /** The stored guide is missing listings for many channels that were matched (it ran out for them). */
    @Volatile private var guideHoles = false
    @Volatile private var holeRefreshTried = false
    private val rangeMutex = Mutex()
    private val windowedGuide = com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
    private val guideNowNext = GuideNowNext(windowedGuide)

    // An intentionally partial display projection is independent of the guide's
    // persisted fingerprint, matching state and public content generation.
    private val partialGuide = MutableStateFlow(false)
    internal val guideIsPartial = partialGuide.asStateFlow()
    private fun needsAllPairs() = !windowedGuide &&
        PlaybackMemory.destination.value == PlaybackMemory.Destination.GUIDE

    /**
     * Goes up each time the guide baseline is replaced (a guide
     * update, a rebuild after changing Guide Days Ahead…). The guide screen then asks for its
     * group's days ahead again: before, they were only asked for when you changed group, so
     * after an update the guide ran out "tomorrow" whatever Guide Days Ahead was set to.
     */
    private val _guideGeneration = MutableStateFlow(0)
    val guideGeneration: StateFlow<Int> = _guideGeneration.asStateFlow()

    @Volatile private var mappedGuideCache: Pair<Long, Set<String>>? = null

    /** The shown channels' keys that have a guide; kept until the channels or the guide change. */
    @Volatile private var liveGuideKeysCache: Triple<List<LiveChannel>, Set<String>, Set<String>>? = null

    private fun liveGuideKeys(): Set<String> {
        val chans = _channels.value
        val mapped = mappedGuideKeys()
        liveGuideKeysCache?.let { (c, m, live) -> if (c === chans && m === mapped) return live }
        val live = HashSet<String>(mapped.size)
        for (channel in chans) if (channel.key in mapped) live += channel.key
        if (!PlaybackMemory.compact.value) liveGuideKeysCache = Triple(chans, mapped, live)
        return live
    }

    private fun mappedGuideKeys(): Set<String> {
        val revision = guideDb.changes
        mappedGuideCache?.takeIf { it.first == revision }?.let { return it.second }
        val keys = guideDb.mappedChannels()
        if (guideDb.changes == revision && !PlaybackMemory.compact.value) mappedGuideCache = revision to keys
        return keys
    }
    // This is optional browsing prefetch; the full guide always remains in SQLite.
    private val guidePrefetchLimit = if (com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) 128 else MAX_FULL_RANGE_CHANNELS
    private val guideRangeCache = if (com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) {
        GuideRangeCache(maxChannels = 64, maxPrograms = 6_000)
    } else {
        GuideRangeCache(maxChannels = MAX_FULL_RANGE_CHANNELS, maxPrograms = 80_000)
    }
    private var browseRangeJob: kotlinx.coroutines.Job? = null
    private data class GuideViewport(val keys: Set<String>, val window: GuideRangeCache.Window?)
    @Volatile private var guideViewport = GuideViewport(emptySet(), null)

    // Read only the rows on screen from the replacement database before retiring the
    // old generation. No old programme or coverage can leak into the new generation.
    private class VisibleGuide(
        val viewport: GuideViewport, val profile: Int, val revision: Long,
        val rows: Map<String, List<EpgProgram>>,
    )

    private fun showingGuide() = PlaybackMemory.destination.value == PlaybackMemory.Destination.GUIDE &&
        !PlaybackMemory.compact.value && !BackgroundWork.onDemandPlaying.value

    private fun readVisibleGuide(): VisibleGuide? {
        val viewport = guideViewport
        val window = viewport.window ?: return null
        if (viewport.keys.isEmpty() || !showingGuide()) return null
        val profile = prefs.activeProfileId.value
        val revision = guideDb.changes
        return try {
            val rows = guideDb.range(window.from, window.to, light = true, channels = viewport.keys)
            VisibleGuide(viewport, profile, revision, rows)
        } catch (failure: Exception) {
            Log.w(TAG, "Couldn't read visible guide rows", failure)
            null // Leave coverage unknown so the screen retries on the generation change.
        }
    }

    /** Called under rangeMutex. The user may have moved, left the Guide or changed profiles during the read. */
    private fun replaceGuideBase(base: Map<String, List<EpgProgram>>, visible: VisibleGuide?) {
        val current = visible?.takeIf { showingGuide() && it.profile == prefs.activeProfileId.value &&
            it.revision == guideDb.changes && it.viewport == guideViewport }
        if (current == null) {
            _programs.value = base
            return
        }
        val window = checkNotNull(current.viewport.window)
        guideRangeCache.record(current.viewport.keys, window.from, window.to)
        publishGuideBase(base, current.rows)
    }
    private val scheduleWindow = GuideWindowLease()
    private var scheduleReadJob: kotlinx.coroutines.Job? = null
    private val catchupWindow = GuideWindowLease()
    private var catchupReadJob: kotlinx.coroutines.Job? = null
    @Volatile private var catchupLoadedRequest = -1L
    @Volatile private var catchupLoadedGeneration = -1
    @Volatile private var catchupLoadedRevision = -1L

    private fun pinnedGuideWindows(): Map<String, List<GuideRangeCache.Window>> = buildMap {
        listOfNotNull(scheduleWindow.current(), catchupWindow.current()).forEach { selection ->
            put(selection.channel, get(selection.channel).orEmpty() + selection.window)
        }
    }

    /** Called under [rangeMutex], after changing the baseline or optional browsed hours. */
    private fun retainGuideRanges(
        programs: Map<String, List<EpgProgram>>,
        trimBase: Boolean = false,
        trimKeys: Collection<String>? = null,
    ): Map<String, List<EpgProgram>> {
        val viewport = guideViewport
        val kept = guideRangeCache.retain(programs, noBaseWindow,
            viewport.keys, viewport.window, trimBase, guideNowNext::programsFor, pinnedGuideWindows(), trimKeys = trimKeys)
        fullRangeChannels.removeAll(kept.incomplete)
        return kept.programs
    }

    /** A complete now/next projection, merged with valid extra hours; called under [rangeMutex]. */
    private fun publishGuideBase(read: Map<String, List<EpgProgram>>, keep: Map<String, List<EpgProgram>> = _programs.value) {
        val viewport = guideViewport
        val retained = guideRangeCache.mergeBase(read, keep, noBaseWindow,
            viewport.keys, viewport.window, read, pinnedGuideWindows())
        fullRangeChannels.removeAll(retained.incomplete)
        _programs.value = retained.programs
    }

    private suspend fun guideClock() = System.currentTimeMillis() - prefs.currentSettings().epgOffsetMinutes * 60_000L

    /**
     * Opening Live TV reads only current/next programme models; schedules stay in SQLite.
     */
    /** What [preReadGuide] read ahead: the stored fingerprint, and the priority channels' listings. */
    private class GuidePreRead(val fingerprint: String?, val at: Long, val keys: List<String>,
        val revision: Long, val window: Map<String, List<EpgProgram>>)

    /** Channels to fill in first: the group you were last looking at, and your Favorites. */
    private val priorityFile get() = File(baseDir, "guide_priority.txt")

    private fun priorityKeys(): List<String> =
        runCatching { priorityFile.readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())

    /** Optional browsing reads release their cursor if a movie starts, then retry on return. */
    private suspend fun browsingRange(
        fromMs: Long,
        toMs: Long,
        light: Boolean,
        channels: Collection<String>? = null
    ): Map<String, List<EpgProgram>>? = try {
        BackgroundWork.browsingRead { checkpoint ->
            guideDb.range(fromMs, toMs, light = light, channels = channels, checkpoint = checkpoint)
        }
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w(TAG, "Couldn't read browsing listings", failure)
        null
    }

    private suspend fun browsingNowNext(
        at: Long,
        keys: Collection<String>,
        pre: GuidePreRead? = null,
        generation: Int? = null,
    ): Map<String, List<EpgProgram>>? = try {
        val reusable = if (pre == null || at < pre.at || at - pre.at >= 5 * 60_000L) emptyList()
            else pre.keys.filter { key -> pre.window[key]?.firstOrNull()?.let { it.stopMs > at } ?: true }
        BackgroundWork.browsingRead(discardOnTrim = true) { checkpoint ->
            guideDb.nowNext(at, channels = keys, reusableChannels = reusable,
                reuse = pre?.window.orEmpty(), reuseRevision = pre?.revision ?: -1) {
                if (generation != null && generation != guideShowing.get()) {
                    throw BackgroundWork.ProjectionReleased()
                }
                checkpoint()
            }
        }
    } catch (_: BackgroundWork.ProjectionReleased) {
        // Discard just this read. Home's clock and selection collectors still own their jobs.
        null
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Log.w(TAG, "Couldn't read now and next", failure)
        null
    }

    private suspend fun loadBaseChannels(keys: List<String>, token: Int = guideShowing.get()) {
        if (PlaybackMemory.compact.value) return
        val profile = prefs.activeProfileId.value
        if (token != guideShowing.get()) return
        val at = guideClock()
        // A row request after eviction must not scan or rebuild the entire channel map.
        val partial = partialGuide.value
        val live = if (partial) guideDb.mappedChannels(keys) else liveGuideKeys()
        val request = rangeMutex.withLock {
            if (token != guideShowing.get()) return
            if (!partial) guideNowNext.retainKeys(live)
            val missing = guideNowNext.due(keys.filter { it in live }, at)
            if (missing.isEmpty()) null else guideNowNext.request(missing, at)
        }
        if (request == null) return
        var finished = false
        try {
            val got = browsingNowNext(at, request.keys, generation = token) ?: return
            rangeMutex.withLock {
                if (token != guideShowing.get()) return
                if (PlaybackMemory.compact.value || profile != prefs.activeProfileId.value) return
                guideNowNext.record(request, got)
                finished = true
                if (windowedGuide && PlaybackMemory.destination.value != PlaybackMemory.Destination.HOME) {
                    // Quick Channels, search results (up to 200), and the playing station can
                    // coexist. A long series of channel changes must not grow this indefinitely.
                    guideNowNext.trim(256, keys)
                }
                publishGuideBase(guideNowNext.programs())
            }
        } finally {
            if (!finished) withContext(kotlinx.coroutines.NonCancellable) {
                rangeMutex.withLock { guideNowNext.cancel(request) }
            }
        }
    }

    /** A grid on another day is not authoritative for Remind me or Schedule next. */
    internal suspend fun menuPrograms(channelKey: String, offsetMinutes: Int): List<EpgProgram> =
        withContext(Dispatchers.IO) {
            val profile = prefs.activeProfileId.value
            val token = guideShowing.get()
            val key = guideKeyFor(channelKey)
            // Actions own this one small read. A simultaneous scroll can replace a pending
            // display request, but cannot turn this result into an empty programme list.
            val shift = offsetMinutes * 60_000L
            val rows = if (guideInDb) {
                try {
                    guideDb.nowNext(System.currentTimeMillis() - shift, channels = listOf(key))[key].orEmpty()
                } catch (failure: android.database.sqlite.SQLiteException) {
                    Log.w(TAG, "Could not read current programme", failure)
                    _programs.value[key].orEmpty()
                }
            } else _programs.value[key].orEmpty()
            if (profile != prefs.activeProfileId.value || token != guideShowing.get()) return@withContext emptyList()
            if (offsetMinutes == 0) rows else {
                rows.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
            }
        }

    /** Prioritize the first cards. Ending order and hidden placeholders also
     * need the remainder of the selected row. Never run that pass behind Details. */
    internal suspend fun loadHomeGuide(keys: List<String>) {
        if (keys.isEmpty() || !guideInDb || BackgroundWork.onDemandPlaying.value) return
        val profile = prefs.activeProfileId.value
        val token = guideShowing.get()
        fun visible() = profile == prefs.activeProfileId.value && token == guideShowing.get() &&
            !BackgroundWork.onDemandPlaying.value &&
            (!partialGuide.value || PlaybackMemory.destination.value == PlaybackMemory.Destination.HOME)
        if (!visible()) return
        withContext(Dispatchers.IO) {
            loadBaseChannels(guideKeysFor(keys.take(200)), token)
            if (keys.size > 200 && visible() && partialGuide.value) {
                loadBaseChannels(guideKeysFor(keys.drop(200)), token)
            }
        }
    }

    /** Owned by a list on screen. Scrolling away cancels even a queued read. */
    internal suspend fun loadChannelWindow(keys: List<String>) {
        if (!guideInDb || keys.isEmpty() || BackgroundWork.onDemandPlaying.value) return
        val token = guideShowing.get()
        val profile = prefs.activeProfileId.value
        withContext(BackgroundWork.reads) {
            if (profile == prefs.activeProfileId.value) loadBaseChannels(guideKeysFor(keys), token)
        }
    }

    /** Loads these channels' listings straight away if they aren't loaded yet (the group you open). */
    fun loadChannelsNow(keys: List<String>) {
        if (!guideInDb || keys.isEmpty() || BackgroundWork.onDemandPlaying.value) return
        val token = guideShowing.get()
        val profile = prefs.activeProfileId.value
        scope.launch(Dispatchers.IO) {
            if (profile == prefs.activeProfileId.value) loadBaseChannels(guideKeysFor(keys), token)
        }
    }

    /** Remembers which channels to load first next time, and loads them now if needed. */
    fun rememberPriority(keys: List<String>) {
        // The saved list is one tag per line, and a copy's tag contains a line break: originals only.
        val list = keys.map { ChannelPlacement.baseKeyOf(it) }.distinct().take(600)
        if (list.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            runCatching { priorityFile.writeText(list.joinToString("\n")) }
            if (!guideInDb || BackgroundWork.onDemandPlaying.value || partialGuide.value) return@launch
            loadBaseChannels(guideKeysFor(keys))
        }
    }

    private suspend fun preReadGuide(): GuidePreRead? = runCatching {
        val at = guideClock()
        val fp = guideDb.fingerprint() ?: return@runCatching null
        val revision = guideDb.changes
        // A small opening window can paint while the full assignment map is read.
        val priority = if (windowedGuide) priorityKeys().take(40) else priorityKeys()
        val mapped = if (priority.isEmpty()) emptySet() else guideDb.mappedChannels(priority)
        val keys = priority.filter { it in mapped }
        val window = if (keys.isEmpty()) emptyMap() else guideDb.nowNext(at, channels = keys)
        GuidePreRead(fp, at, keys, revision, window)
    }.getOrNull()

    /**
     * Opening Live TV: if the guide database matches the current guide and channels, show the
     * requested rows from SQLite. Larger devices also read saved priorities and fill the
     * remaining now/next pairs in the background.
     *
     * When it doesn't match (a guide file or playlist changed since it was stored, often an update
     * cut short when the app was closed), the stored guide is still shown as it was, and false
     * tells the caller to bring it up to date in the background. It used to be left out until
     * then, so the guide stayed empty for minutes and every start looked like a full reload.
     * [alreadyShown]: the stored guide is on screen already (see [rebuildLocked]).
     */
    private suspend fun loadGuideFromDb(settings: LiveTvSettings, targets: List<EpgTarget>, pre: GuidePreRead?, alreadyShown: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (_channels.value.isEmpty()) return@withContext false
        runCatching { savedGuideFile.delete() } // the old single-file copy isn't used any more
        val expected = guideFingerprint(settings, targets)
        val stored = pre?.fingerprint ?: runCatching { guideDb.fingerprint() }.getOrNull()
        if (stored != expected || guideDb.hasPendingTitleMigration()) {
            LIVE_REPORT.add(when (stored) {
                null -> "No stored guide yet"
                expected -> "Stored guide has XMLTV titles still to read"
                else -> "Stored guide out of date: ${fingerprintDiff(stored, expected)}"
            })
            if (stored != null && !alreadyShown && showStoredGuide(pre, checkGaps = false, targets = targets)) {
                LIVE_REPORT.add("Stored guide shown as it was while it's brought up to date")
            }
            return@withContext false
        }
        if (!alreadyShown) showStoredGuide(pre, checkGaps = true, targets = targets)
        true
    }

    /** Bumped each time a different guide goes on screen, so a slower read of the one before is dropped. */
    private val guideShowing = java.util.concurrent.atomic.AtomicInteger()

    /**
     * Publish the new guide generation so the current screen can request its own rows.
     * On low-memory devices there is no implicit all-channel pass. [checkGaps]: the
     * stored guide is up to date, so look out for one that ran out (see below).
     */
    private suspend fun showStoredGuide(pre: GuidePreRead?, checkGaps: Boolean, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
        if (_channels.value.isEmpty()) return@withContext false
        val at = pre?.at ?: guideClock()
        // A guide already on screen (shown out of date a moment ago) stays until the new one is
        // read, rather than dropping to just the first channels for a moment.
        val replacing = _programs.value.isNotEmpty()
        val first = pre?.window.orEmpty()
        val visibleGuide = if (!replacing || windowedGuide) readVisibleGuide() else null
        val token = rangeMutex.withLock {
            val next = guideShowing.incrementAndGet()
            rangeBusy.set(if (windowedGuide) 0 else next)
            if (windowedGuide) {
                pendingRange = null
                partialGuide.value = true
            }
            browseRangeJob?.cancel()
            fullRangeJob.getAndSet(null)?.cancel()
            guideRangeCache.clear()
            guideNowNext.clear()
            if (pre != null) guideNowNext.record(pre.keys, first, at)
            fullRangeChannels.clear()
            if (!replacing || windowedGuide) replaceGuideBase(first, visibleGuide)
            next
        }
        _autoMatches.value = runCatching { guideDb.autoMatches() }.getOrDefault(_autoMatches.value)
        guideInDb = true
        storedGuideMode.value = true
        lightPrograms = true
        epgDetailsPending = true
        _guideGeneration.value++
        if (PlaybackMemory.compact.value) {
            releasePlaybackGuide()
            if (token != guideShowing.get()) return@withContext true
        }
        if (windowedGuide) {
            if (checkGaps && targets.isNotEmpty()) checkStoredCoverage(token, targets)
            return@withContext true
        }
        LIVE_REPORT.add("First channels' listings ready: ${first.size} channels")
        // Everything else (short form), in the background.
        scope.launch(BackgroundWork.reads) {
          try {
            BackgroundWork.awaitLiveTune()
            val t0 = System.currentTimeMillis()
            // A viewport can arrive just after the saved priority read. Give it the head
            // start too, without turning the background pass into one read per alias.
            val visible = guideViewport.keys.toList()
            if (!replacing && visible.isNotEmpty()) loadBaseChannels(visible, token)
            BackgroundWork.awaitRemoteIdle()
            val keys = liveGuideKeys()
            val queryAt = guideClock()
            val request = rangeMutex.withLock {
                if (token != guideShowing.get()) return@launch
                guideNowNext.request(keys, queryAt)
            }
            // Priority aliases reuse the first read, including an empty result. Every other
            // guide identity is read only once; no overlapping all-channel 5h/21h passes.
            val near = browsingNowNext(queryAt, keys, pre, generation = token) ?: return@launch
            val complete = rangeMutex.withLock {
                // A newer guide went on screen meanwhile (an update finished): this read is old.
                if (token != guideShowing.get()) return@launch
                // Replacing an out-of-date guide: only what was read from this one is kept.
                val extraKeys = guideRangeCache.channels()
                val keep = if (replacing) first + _programs.value.filterKeys { it in extraKeys } else _programs.value
                guideNowNext.retainKeys(keys)
                guideNowNext.record(request, near)
                publishGuideBase(guideNowNext.programs(), keep)
                partialGuide.value = false
                _programs.value
            }
            LIVE_REPORT.add("Now and next ready for all channels: ${near.size} in ${System.currentTimeMillis() - t0} ms")
            if (!checkGaps) return@launch
            val matched = _autoMatches.value.keys
            checkStoredGaps(targets, complete.isEmpty(), matched.size,
                matched.count { complete[it].isNullOrEmpty() }, checkedRecently(targets))
          } finally {
            if (rangeBusy.compareAndSet(token, 0)) {
                pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
            }
          }
        }
        true
    }

    private fun checkedRecently(targets: List<EpgTarget>) =
        targets.none { System.currentTimeMillis() - epgFile(it.fileId).lastModified() > 3 * HOUR }

    private fun checkStoredCoverage(token: Int, targets: List<EpgTarget>) {
        val profile = prefs.activeProfileId.value
        val revision = guideDb.changes
        fun current() = token == guideShowing.get() && revision == guideDb.changes &&
            profile == prefs.activeProfileId.value
        scope.launch(BackgroundWork.quiet) {
            // Give the first viewport and any immediately requested station priority.
            delay(2_000)
            BackgroundWork.awaitRemoteIdle()
            if (!current()) return@launch
            val recent = checkedRecently(targets)
            val matched = _autoMatches.value.size
            val count = !recent && !holeRefreshTried && matched >= 20
            val at = guideClock()
            val coverage = try {
                BackgroundWork.browsingRead(discardOnTrim = true) { checkpoint ->
                    guideDb.storedCoverage(at, count) {
                        checkpoint()
                        if (!current()) throw BackgroundWork.ProjectionReleased()
                    }
                }
            } catch (_: BackgroundWork.ProjectionReleased) {
                null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Could not check stored guide coverage", failure)
                null
            } ?: return@launch
            if (!current()) return@launch
            val missing = if (count) matched - coverage.matchedWithListings else 0
            checkStoredGaps(targets, !coverage.hasListings, matched, missing, recent)
        }
    }

    // Absence of a display row is never evidence of a gap on a windowed guide.
    private fun checkStoredGaps(
        targets: List<EpgTarget>, empty: Boolean, matched: Int, missing: Int, checkedRecently: Boolean
    ) {
        // Once per run of the app: a provider whose guide simply lacks many channels would
        // otherwise have the whole guide downloaded and read again every few hours, which
        // makes the app crawl while it works.
        if (!holeRefreshTried && !checkedRecently && !empty && matched >= 20 && missing * 100 > matched * 15 && targets.isNotEmpty()) {
            holeRefreshTried = true
            guideHoles = true
            LIVE_REPORT.add("Stored guide has no listings now for $missing of $matched matched channels: updating the guides")
            scope.launch { runCatching { refreshStale() } }
        }
        if (empty && _channels.value.isNotEmpty() && targets.isNotEmpty()) {
            storedGuideEmpty = true
            // Also download the guides whole (not "only if changed"): a guide file that stopped
            // refreshing kept being matched again and again, still empty. At most every 3 hours.
            guideHoles = !checkedRecently
            LIVE_REPORT.add("Stored guide has no listings for now: reading the guides again")
            scope.launch { runCatching { refreshStale() } }
        }
    }

    /** Programs in memory may be the short form (no descriptions): see [programDetails]. */
    @Volatile var lightPrograms = false
        private set

    /** One show's full details (description, cast…), from the stored guide. */
    suspend fun programDetails(channelKey: String, startMs: Long): EpgProgram? = withContext(Dispatchers.IO) {
        if (!guideInDb) null else runCatching { guideDb.program(guideKeyFor(channelKey), startMs) }.getOrNull()
    }

    /** A calendar recording can have just the title and times, including with an in-memory guide. */
    internal suspend fun recordingProgramDetails(channelKey: String, startMs: Long): EpgProgram? =
        if (guideInDb) programDetails(channelKey, startMs) else withContext(Dispatchers.Default) {
            _programs.value[guideKeyFor(channelKey)]?.firstOrNull { it.startMs == startMs }
        }

    /** Search reads its full requested window from SQLite, independent of the browsing cache. */
    /** Every airing of shows whose title contains [query] (see EpgDatabase.titleAirings). */
    suspend fun searchAirings(
        query: String, channelKeys: List<String>, fromMs: Long, toMs: Long, limit: Int,
        eligible: (String, EpgProgram) -> Boolean,
    ): List<Pair<String, EpgProgram>> =
        withContext(Dispatchers.IO) {
            if (query.isBlank() || channelKeys.isEmpty()) return@withContext emptyList()
            // Asked by spot tag, answered by spot tag; listings are read by original tag.
            val askedByGuide = channelKeys.groupBy { guideKeyFor(it) }
            if (guideInDb) try {
                val found = BackgroundWork.browsingRead { checkpoint ->
                    guideDb.titleAirings(fromMs, toMs, query, askedByGuide.keys.toList(), limit, checkpoint) { key, p ->
                        askedByGuide[key].orEmpty().any { eligible(it, p) }
                    }
                }
                return@withContext found.flatMap { (guideKey, p) ->
                    askedByGuide[guideKey].orEmpty().filter { eligible(it, p) }.map { it to p }
                }
                    .sortedBy { it.second.startMs }.take(limit)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Couldn't search stored listings", failure)
            }
            val loaded = _programs.value
            channelKeys.asSequence().flatMap { key ->
                loaded[guideKeyFor(key)].orEmpty().asSequence()
                    .filter { it.stopMs > fromMs && it.startMs < toMs && it.title.contains(query, ignoreCase = true) }
                    .filter { eligible(key, it) }
                    .map { key to it }
            }.sortedBy { it.second.startMs }.take(limit).toList()
        }

    suspend fun searchListings(query: String, channelKeys: Collection<String>, fromMs: Long, toMs: Long): Map<String, EpgProgram> =
        withContext(Dispatchers.IO) {
            if (query.isBlank() || channelKeys.isEmpty()) return@withContext emptyMap()
            val askedByGuide = channelKeys.groupBy { guideKeyFor(it) }
            if (guideInDb) try {
                val found = BackgroundWork.browsingRead { checkpoint ->
                    guideDb.titleMatches(fromMs, toMs, query, askedByGuide.keys, checkpoint)
                }
                return@withContext buildMap {
                    found.forEach { (guideKey, p) -> askedByGuide[guideKey].orEmpty().forEach { put(it, p) } }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Couldn't search stored listings", failure)
            }
            buildMap {
                channelKeys.forEach { key ->
                    _programs.value[guideKeyFor(key)]?.firstOrNull {
                        it.stopMs > fromMs && it.startMs < toMs && it.title.contains(query, ignoreCase = true)
                    }?.let { put(key, it) }
                }
            }
        }

    /**
     * Replenishes due now/next pairs, and loads [fromMs]..[toMs] for supplied visible channels.
     * Browse windows remain bounded; no time span is retained for all channels.
     */
    /** A big read is running: further requests wait for it instead of starting another. */
    private val rangeBusy = java.util.concurrent.atomic.AtomicInteger(0)

    /** True while the guide is being read in bulk (start-up): other big guide searches wait for it. */
    fun guideReadBusy(): Boolean = rangeBusy.get() != 0
    @Volatile private var pendingRange: Pair<Long, Long>? = null

    fun ensureRange(fromMs: Long, toMs: Long, channelKeys: List<String>? = null) {
        if (channelKeys != null) {
            ensureBrowseRange(fromMs, toMs, channelKeys, rolling = false)
            return
        }
        if (!guideInDb || BackgroundWork.onDemandPlaying.value) return
        if (windowedGuide || (partialGuide.value && !needsAllPairs())) return
        val token = guideShowing.get()
        if (!rangeBusy.compareAndSet(0, token)) {
            pendingRange = fromMs to toMs
            return
        }
        scope.launch(BackgroundWork.reads) {
          try {
            val at = guideClock()
            val live = liveGuideKeys()
            val keys = rangeMutex.withLock {
                if (token != guideShowing.get()) return@launch
                guideNowNext.retainKeys(live)
                guideNowNext.due(live, at)
            }
            if (keys.isEmpty()) {
                rangeMutex.withLock {
                    if (partialGuide.value && token == guideShowing.get() && needsAllPairs()) {
                        publishGuideBase(guideNowNext.programs())
                        partialGuide.value = false
                    }
                }
                return@launch
            }
            val priority = (guideViewport.keys + pinnedGuideWindows().keys + priorityKeys()).distinct()
            val prioritySet = priority.toHashSet()
            val due = keys.toHashSet()
            val ordered = priority.filter { it in due } + keys.filter { it !in prioritySet }
            val pace = com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
            var processed = 0
            for (batch in ordered.chunked(60)) {
                if (pace && processed >= priority.size && BackgroundWork.remoteInputActive()) delay(8)
                val request = rangeMutex.withLock {
                    if (token != guideShowing.get() || (partialGuide.value && !needsAllPairs())) return@launch
                    guideNowNext.request(batch, at)
                }
                val got = browsingNowNext(at, batch, generation = token) ?: return@launch
                rangeMutex.withLock {
                    if (token != guideShowing.get()) return@launch
                    guideNowNext.record(request, got)
                    processed += batch.size
                    if (processed == batch.size || processed == ordered.size) publishGuideBase(guideNowNext.programs())
                    if (processed == ordered.size) partialGuide.value = false
                }
            }
          } finally {
            if (rangeBusy.compareAndSet(token, 0)) {
                pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
            }
          }
        }
    }

    // Directional Guide reads contributed by ghbarker (2026) for Nuvio + IPTV.
    /** The visible rows, with a small margin, at the guide's current horizontal position. */
    internal fun ensureBrowseRange(fromMs: Long, toMs: Long, channelKeys: List<String>, rolling: Boolean): kotlinx.coroutines.Job? {
        // Saved opening rows may already be visible while the playlist is still being read.
        if ((!guideInDb && !showingGuide()) || BackgroundWork.onDemandPlaying.value) return null
        val trimPage = rolling && windowedGuide
        val keys = guideKeysFor(channelKeys).take(60)
        val page = GuideRangeCache.Window(fromMs, toMs)
        val changedHours = guideViewport.window != page
        guideViewport = GuideViewport(keys.toSet(), page)
        browseRangeJob?.cancel()
        if (keys.isEmpty()) return null
        val token = guideShowing.get()
        return scope.launch(BackgroundWork.reads) {
            var read = page
            val todo = rangeMutex.withLock {
                if (token != guideShowing.get()) return@launch
                if (windowedGuide &&
                    PlaybackMemory.destination.value == PlaybackMemory.Destination.GUIDE &&
                    guideNowNext.trim(64, keys + pinnedGuideWindows().keys)) {
                    publishGuideBase(guideNowNext.programs())
                }
                val missing = keys.filter { !guideRangeCache.covers(it, fromMs, toMs) }
                if (trimPage && missing.isEmpty() && changedHours) {
                    // Back can restore a smaller page already inside the cached one.
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    guideRangeCache.record(keys, fromMs, toMs)
                    _programs.value = retainGuideRanges(_programs.value, trimBase = true, trimKeys = keys)
                }
                if (trimPage && missing.isNotEmpty()) read = guideRangeCache.missingEdge(missing, page)
                missing
            }
            if (todo.isEmpty()) return@launch
            while (true) {
                val got = browsingRange(read.from, read.to, lightPrograms || !guideInDb, todo) ?: return@launch
                rangeMutex.withLock {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (token != guideShowing.get()) return@launch
                    // If the overlap was evicted during the read, retry once with the whole page.
                    if (read != page && guideRangeCache.missingEdge(todo, page) != read) {
                        read = page
                        return@withLock
                    }
                    val current = _programs.value
                    var merged: HashMap<String, List<EpgProgram>>? = null
                    got.forEach { (key, list) ->
                        val previous = current[key]
                        val combined = addShows(previous, list)
                        if (combined !== previous) {
                            val next = merged ?: HashMap(current).also { merged = it }
                            next[key] = combined
                        }
                    }
                    guideRangeCache.record(todo, fromMs, toMs)
                    _programs.value = retainGuideRanges(merged ?: current, trimBase = trimPage, trimKeys = todo)
                    return@launch
                }
            }
        }.also { browseRangeJob = it }
    }

    // ---------------------------------------------------------------- a group's full guide

    /** Channels whose listings are loaded for the whole guide (as many days ahead as set). */
    private val fullRangeJob = java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>()
    private val fullRangeChannels = java.util.Collections.synchronizedSet(HashSet<String>())

    init {
        XtreamHostRouting.initialize(context)
        // Left by an app that was closed part-way through an update.
        scope.launch { aheadDir.deleteRecursively() }
        scope.launch { prefs.playlists.collect { XtreamHostRouting.update(prefs.currentPlaylists()) } }
        // Drop extra hours off screen, preserving any active schedule and catch-up windows.
        scope.launch { MemoryPressure.events.collect { releaseOffScreenGuide() } }
        scope.launch { PlaybackMemory.compact.collect { if (it) releasePlaybackGuide() } }
        if (!windowedGuide) scope.launch {
            kotlinx.coroutines.flow.combine(partialGuide, PlaybackMemory.destination, guideGeneration) { partial, destination, generation ->
                generation.takeIf { partial && destination == PlaybackMemory.Destination.GUIDE }
            }.collectLatest { generation ->
                if (generation == null) return@collectLatest
                // Let the actual screen submit its fresh selection and time window first.
                delay(750)
                val at = guideClock()
                ensureRange(at - 3 * HOUR, at + 12 * HOUR)
            }
        }
    }

    private suspend fun releasePlaybackGuide() {
        rangeMutex.withLock {
            if (!guideInDb || !PlaybackMemory.compact.value) return
            // Invalidate cursors, but do not announce a new guide to Sports/recordings.
            guideShowing.incrementAndGet()
            rangeBusy.set(0)
            pendingRange = null
            browseRangeJob?.cancel()
            browseRangeJob = null
            fullRangeJob.getAndSet(null)?.cancel()
            fullRangeChannels.clear()
            guideViewport = GuideViewport(emptySet(), null)
            guideNowNext.clear()
            liveGuideKeysCache = null
            mappedGuideCache = null
            guideDb.releaseReadCache()
            partialGuide.value = true
            _programs.value = guideRangeCache.releaseForPlayback(_programs.value, pinnedGuideWindows())
        }
    }

    private suspend fun releaseOffScreenGuide() {
        fullRangeJob.getAndSet(null)?.cancel()
        if (!guideInDb) return
        rangeMutex.withLock {
            val viewport = guideViewport
            val kept = guideRangeCache.retain(_programs.value, noBaseWindow, viewport.keys, viewport.window,
                baseProgramsFor = guideNowNext::programsFor, pinnedWindows = pinnedGuideWindows(),
                maxChannels = 0, maxPrograms = 0)
            fullRangeChannels.removeAll(kept.incomplete)
            if (kept.programs !== _programs.value) _programs.value = kept.programs
        }
    }

    internal val needsHomeGuide = kotlinx.coroutines.flow.combine(
        partialGuide, PlaybackMemory.destination, guideGeneration
    ) { partial, destination, generation ->
        generation.takeIf { partial && destination == PlaybackMemory.Destination.HOME }
    }

    /** A cold window cannot distinguish an unloaded row from an unassigned channel. */
    internal suspend fun unassignedChannels(channels: List<LiveChannel>): List<LiveChannel>? =
        withContext(BackgroundWork.reads) {
            val token = guideShowing.get()
            val revision = guideDb.changes
            val profile = prefs.activeProfileId.value
            if (!guideInDb) return@withContext null
            val at = guideClock()
            try {
                BackgroundWork.browsingRead(discardOnTrim = true) { checkpoint ->
                    val known = guideDb.listedKeys(at, channels.map { guideKeyFor(it.key) }, checkpoint)
                    channels.filterNot { guideKeyFor(it.key) in known }.takeIf {
                        token == guideShowing.get() && revision == guideDb.changes && profile == prefs.activeProfileId.value
                    }
                }
            } catch (_: BackgroundWork.ProjectionReleased) {
                null
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w(TAG, "Could not check selected group", failure)
                null
            }
        }

    /**
     * The English filter needs to decide visibility even for dedicated event stations
     * outside the viewport. Read only those candidates and discard each batch immediately.
     */
    internal suspend fun hiddenEventChannels(
        candidates: Sequence<String>, hidden: (String, List<EpgProgram>) -> Boolean
    ): Set<String>? = withContext(BackgroundWork.reads) {
        if (!guideInDb || BackgroundWork.onDemandPlaying.value) return@withContext null
        val token = guideShowing.get()
        val profile = prefs.activeProfileId.value
        val revision = guideDb.changes
        val at = guideClock()
        val result = HashSet<String>()
        for (batch in candidates.chunked(128)) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (token != guideShowing.get() || revision != guideDb.changes) return@withContext null
            val rows = browsingNowNext(at, guideKeysFor(batch), generation = token) ?: return@withContext null
            for (key in batch) if (hidden(key, rows[guideKeyFor(key)].orEmpty())) result.add(key)
        }
        result.takeIf { profile == prefs.activeProfileId.value && token == guideShowing.get() && revision == guideDb.changes }
    }

    /** Only the guide's coverage filter asks for this; leave the default guide startup alone. */
    internal suspend fun providerGuideCoverage(
        channels: List<LiveChannel>,
        fromMs: Long,
        toMs: Long
    ): Map<String, com.nuvio.tv.livetv.model.GuideListings>? = withContext(Dispatchers.IO) {
        if (!guideInDb || channels.isEmpty()) return@withContext emptyMap()
        try {
            BackgroundWork.browsingRead { checkpoint ->
                val revision = guideDb.changes
                val scan = GuideListingCoverage(channels)
                guideDb.scanCoverage(fromMs, toMs, checkpoint, scan::add)
                scan.result().takeIf { revision == guideDb.changes }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w(TAG, "Couldn't check provider guide coverage", failure)
            null
        }
    }

    /**
     * Days-ahead listings for the rows around the guide cursor, read in the background so
     * scrolling ahead doesn't run out. Low-memory devices skip this (and the read while
     * watching below): there the guide reads what's on screen from disk as you browse.
     */
    suspend fun ensureFullRange(channelKeys: List<String>) {
        if (channelKeys.isNotEmpty()) readGuideAhead(false) { guideKeysFor(channelKeys).take(guidePrefetchLimit) }
    }

    internal suspend fun warmGuideWhileWatching(
        playing: String, group: List<LiveChannel>, all: List<LiveChannel>
    ) {
        readGuideAhead(true) {
            // Work outwards from playback, then fill spare room from other visible groups.
            // Stop generating keys at the cache limit, even with tens of thousands of stations.
            val anchor = guideKeyFor(playing)
            val groupIndex = group.indexOfFirst { guideKeyFor(it.key) == anchor }
            val allIndex = if (groupIndex < 0) all.indexOfFirst { guideKeyFor(it.key) == anchor } else 0
            sequence {
                yield(anchor)
                if (groupIndex < 0 && allIndex >= 0) yieldAll(nearbyGuideKeys(all, allIndex).take(40))
                yieldAll(nearbyGuideKeys(group, groupIndex.coerceAtLeast(0)))
                yieldAll(nearbyGuideKeys(all, allIndex.coerceAtLeast(0)))
            }.distinct().take(guidePrefetchLimit).toList()
        }
    }

    private fun nearbyGuideKeys(rows: List<LiveChannel>, center: Int): Sequence<String> = sequence {
        for (distance in rows.indices) {
            rows.getOrNull(center + distance)?.let { yield(guideKeyFor(it.key)) }
            if (distance > 0 && distance <= center) yield(guideKeyFor(rows[center - distance].key))
        }
    }

    private suspend fun readGuideAhead(watching: Boolean, select: () -> List<String>) {
        if (!guideInDb || BackgroundWork.onDemandPlaying.value || com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) return
        val token = guideShowing.get()
        withContext(if (watching) BackgroundWork.quiet else BackgroundWork.reads) {
            val owner = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]!!
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            fullRangeJob.getAndSet(owner)?.cancel()
            owner.invokeOnCompletion { fullRangeJob.compareAndSet(owner, null) }
            if (watching) delay(8_000)
            if (token != guideShowing.get()) return@withContext
            val keys = select()
            val settings = prefs.currentSettings()
            val now = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
            val from = now - HOUR
            val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
            val todo = rangeMutex.withLock {
                keys.filter { it !in fullRangeChannels || !guideRangeCache.covers(it, from, to - HOUR) }
            }
            for ((index, batch) in todo.chunked(if (watching) 16 else 40).withIndex()) {
                if (watching) {
                    if (index > 0) delay(750)
                    BackgroundWork.awaitNoHeavy()
                }
                if (token != guideShowing.get()) return@withContext
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val got = browsingRange(from, to, light = lightPrograms, channels = batch) ?: return@withContext
                rangeMutex.withLock {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (token != guideShowing.get()) return@withContext
                    val merged = HashMap(_programs.value)
                    batch.forEach { ch ->
                        val list = got[ch].orEmpty()
                        val cur = merged[ch]
                        merged[ch] = if (list.isEmpty()) cur ?: return@forEach else addShows(cur, list)
                    }
                    guideRangeCache.record(batch, from, to)
                    fullRangeChannels += batch
                    _programs.value = retainGuideRanges(merged)
                    // Stop when the program budget is reached instead of churning the cache.
                    if (watching && keys.first() !in fullRangeChannels) return@withContext
                }
            }
        }
    }

    // ---------------------------------------------------------------- Xtream catch-up archive

    // Grid, custom-group copies and Past shows share one in-flight read. Only successful
    // responses cover a window. Throttle empty answers without locking out the whole session.
    private val archiveFetched = java.util.Collections.synchronizedMap(HashMap<String, Job>())
    private data class ArchiveCoverage(val profile: Int, val generation: Int, val hours: Int, val until: Long)
    private val archiveCoverage = java.util.concurrent.ConcurrentHashMap<String, ArchiveCoverage>()
    private val archivePermits = kotlinx.coroutines.sync.Semaphore(3)
    @Volatile private var archivePausedUntil = 0L
    /**
     * Space between catch-up lookups. 0 for providers that never refuse; each "too many
     * requests" doubles it (2 s to 1 minute), and every answer that comes back halves it again.
     */
    @Volatile private var archiveSpacingMs = 0L
    @Volatile private var apiFillReported = false

    /** Only ask about the selected catch-up channel, and only when the stored guide runs out. */
    internal suspend fun fillGuideHistory(channel: LiveChannel, from: Long, before: Long) {
        if (channel.catchup == null || from >= before) return
        val key = ChannelPlacement.baseKeyOf(channel.key)
        if (archiveFetched[key]?.isCompleted == false || guideKeyFor(channel.key) != key) return
        val generation = guideShowing.get()
        val profile = prefs.activeProfileId.value
        if (listingsBetween(key, from, before).isNotEmpty()) return
        if (generation == guideShowing.get() && profile == prefs.activeProfileId.value &&
            guideKeyFor(channel.key) == key) loadXtreamArchive(listOf(channel))
    }

    /**
     * Past listings for Xtream catch-up channels, the way TiviMate gets them: many providers'
     * guide file only covers about a day back, while the Xtream API keeps the full catch-up
     * archive (up to 7 days or more) per channel. Fetched for the channels you're looking at,
     * once per session, and stored with the rest of the guide.
     */
    fun loadXtreamArchive(channels: List<LiveChannel>, missingOnly: Boolean = false) {
        requestArchive(channels, missingOnly)
    }

    internal suspend fun fillPastShows(channel: LiveChannel) {
        if (channel.catchup == null || guideKeyFor(channel.key) != ChannelPlacement.baseKeyOf(channel.key)) return
        val profile = prefs.activeProfileId.value
        val generation = guideGeneration.value
        // A pending import may belong to an older profile or a smaller window.
        // Wait for it, then re-evaluate coverage against the caller's settings.
        archiveFetched[ChannelPlacement.baseKeyOf(channel.key)]?.join()
        if (profile == prefs.activeProfileId.value && generation == guideGeneration.value) {
            requestArchive(listOf(channel), missingOnly = false)?.join()
        }
    }

    private fun requestArchive(channels: List<LiveChannel>, missingOnly: Boolean): Job? = synchronized(archiveFetched) {
        if (System.currentTimeMillis() < archivePausedUntil) return null
        // missingOnly: channels the guide file has nothing for. Most Xtream apps read each
        // channel's listings from the provider's API by stream number, so they show a guide
        // even when the guide file's ids don't line up with the channel list; this does the same.
        // Archive listings belong to the original channel, whichever spot asked for them.
        val originals = channels.map { ch ->
            val base = ChannelPlacement.baseKeyOf(ch.key)
            if (base == ch.key) ch else ch.copy(key = base)
        }.distinctBy { it.key }
        val candidates = originals.filter { ch ->
            if (missingOnly) ch.stalkerRef == null && _programs.value[ch.key].isNullOrEmpty()
            else ch.catchup != null
        }
        // A finished lookup stays listed until its completion handler has run, on another thread.
        val pending = candidates.filterNot { archiveFetched[it.key]?.isCompleted == false }
        if (pending.isEmpty()) return candidates.singleOrNull()?.let { archiveFetched[it.key] }

        val profile = prefs.activeProfileId.value
        val generation = guideGeneration.value
        fun current() = prefs.activeProfileId.value == profile && guideGeneration.value == generation
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val settings = prefs.currentSettings()
            val hours = settings.epgPastHours.coerceAtLeast(1)
            val wanted = pending.filterNot { ch ->
                val old = archiveCoverage[ch.key]
                old != null && old.profile == profile && old.generation == generation &&
                    old.hours >= hours && old.until > android.os.SystemClock.elapsedRealtime()
            }
            if (wanted.isEmpty() || !current()) return@launch
            fun remember(ch: LiveChannel, incomplete: Boolean = false) {
                if (current()) archiveCoverage[ch.key] = ArchiveCoverage(profile, generation, hours,
                    if (incomplete) android.os.SystemClock.elapsedRealtime() + 30_000L else Long.MAX_VALUE)
            }
            val playlists = prefs.currentPlaylists().associateBy { it.id }
            val overrides = runCatching { prefs.userState.first().epgOverrides }.getOrDefault(emptyMap())
            // Eviction is not evidence of a provider gap. Check the authoritative
            // pairs in one batch before attempting the missing-listings fallback.
            val stored = if (missingOnly && guideInDb) {
                runCatching { guideDb.nowNext(guideClock(), channels = wanted.map { it.key }) }.getOrElse {
                    return@launch
                }
            } else emptyMap()
            wanted.forEach { ch ->
                if (!current()) return@launch
                if (!stored[ch.key].isNullOrEmpty()) {
                    return@forEach
                }
                val pl = playlists[ch.sourceId]?.takeIf { it.hasCatalog && it.liveEnabled }
                if (pl == null) {
                    return@forEach
                }
                if (pl.isStalker) {
                    // Bulk guide loading stays one streaming request. Archive dates are fetched only
                    // when the existing guide UI asks for a channel's catch-up, never during import.
                    if (!missingOnly && ch.stalkerRef != null && ch.catchup != null) archivePermits.withPermit {
                        try { remember(ch, incomplete = !loadStalkerArchive(pl, ch, overrides)) }
                        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { Log.w(TAG, "Stalker archive is unavailable") }
                    }
                    return@forEach
                }
                val streamId = Regex("""/(\d+)(?:\.[a-z0-9]+)?(?:\?.*)?$""", RegexOption.IGNORE_CASE)
                    .find(ch.url)?.groupValues?.get(1) ?: return@forEach
                archivePermits.withPermit {
                    // The provider said "too many requests": leave it alone for a few minutes, so
                    // these lookups never stand between you and playing something.
                    if (!current() || System.currentTimeMillis() < archivePausedUntil) return@withPermit
                    archiveSpacingMs.takeIf { it > 0 }?.let { kotlinx.coroutines.delay(it) }
                    runCatching {
                        val url = "${pl.xtreamBase()}/player_api.php?username=" +
                            java.net.URLEncoder.encode(pl.xtreamUsername.trim(), "UTF-8") +
                            "&password=" + java.net.URLEncoder.encode(pl.xtreamPassword.trim(), "UTF-8") +
                            "&action=get_simple_data_table&stream_id=$streamId"
                        val json = JSONObject(getText(url, pl.userAgent.ifBlank { DEFAULT_UA }))
                        // It answered: the pace comes back up.
                        if (archiveSpacingMs > 0) archiveSpacingMs = (archiveSpacingMs / 2).let { if (it < 500) 0L else it }
                        val arr = json.optJSONArray("epg_listings") ?: return@runCatching remember(ch, incomplete = true)
                        fun b64(v: String): String = runCatching {
                            String(android.util.Base64.decode(v, android.util.Base64.DEFAULT), Charsets.UTF_8)
                        }.getOrDefault(v)
                        val list = ArrayList<EpgProgram>()
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val start = o.optString("start_timestamp").toLongOrNull()?.times(1000) ?: continue
                            val stop = o.optString("stop_timestamp").toLongOrNull()?.times(1000)
                                ?: o.optString("end_timestamp").toLongOrNull()?.times(1000) ?: continue
                            if (stop <= start) continue
                            val title = b64(o.optString("title")).trim()
                            if (title.isEmpty()) continue
                            list += EpgProgram(
                                startMs = start,
                                stopMs = stop,
                                title = title,
                                description = b64(o.optString("description")).trim().takeIf { it.isNotEmpty() }
                            )
                        }
                        if (list.isEmpty()) return@runCatching remember(ch, incomplete = true)
                        list.sortBy { it.startMs }
                        // Moved like the rest of this channel's listings (its guide's time shift).
                        val shift = guideShiftMs(ch, overrides)
                        if (shift != 0L) for (i in list.indices) list[i] = list[i].let { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
                        val displayAt = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
                        val keptFrom = displayAt - hours * HOUR
                        val accepted = rangeMutex.withLock {
                            if (!current()) return@withLock false
                            // Only the on-screen window may be in memory. Check saved rows under the
                            // same lock as the write, including when another channel shares this guide.
                            val existing = _programs.value[ch.key].orEmpty()
                            val end = if (guideInDb) guideDb.channelEnd(ch.key) else existing.maxOfOrNull { it.stopMs }
                            val candidates = list.filter {
                                it.stopMs > keptFrom && (it.startMs < displayAt || it.startMs >= (end ?: displayAt))
                            }
                            if (candidates.isEmpty()) return@withLock true
                            val from = candidates.first().startMs
                            val to = candidates.maxOf { it.stopMs }
                            val stored = if (guideInDb) guideDb.channelRange(ch.key, from, to) else existing
                            val additions = archiveGaps(candidates, stored)
                            if (additions.isEmpty()) return@withLock true
                            prefs.publishXtreamArchive(pl) {
                                if (!current()) return@publishXtreamArchive
                                if (guideInDb) {
                                    guideDb.putChannelRange(ch.key, from, to, additions)
                                    // The player needs neither a new request nor an expanded range.
                                    if (PlaybackMemory.compact.value) return@publishXtreamArchive
                                    val keys = listOf(ch.key)
                                    val base = guideDb.nowNext(displayAt, channels = keys)
                                    guideRangeCache.track(ch.key)
                                    guideNowNext.record(keys, base, displayAt)
                                }
                                val next = _programs.value + (ch.key to addShows(existing, additions))
                                _programs.value = if (guideInDb) retainGuideRanges(next) else next
                            }
                        }
                        if (!accepted) return@runCatching
                        // A live or future row alone is not proof of a working archive.
                        val complete = if (ch.catchup == null) list.any { it.isLive(displayAt) } else {
                            val from = maxOf(keptFrom, displayAt - ch.catchup.days.coerceIn(1, 14) * 24L * HOUR)
                            archiveCovers(list, ch, from, displayAt)
                        }
                        remember(ch, incomplete = !complete)
                        if (missingOnly && !apiFillReported) {
                            apiFillReported = true
                            LIVE_REPORT.add("Guide: listings for channels the guide file doesn't cover are coming from the Xtream API (first: ${ch.name})")
                        }
                    }.onFailure {
                        // Failed requests are retryable on a later visit, including after losing connectivity.
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        Log.w(TAG, "Catch-up archive for ${ch.name} unavailable", it)
                        if (it is HttpStatusException && it.code == 429) {
                            // Slow down rather than stop: the next lookups wait longer, and the
                            // pace recovers as the provider answers again.
                            archiveSpacingMs = (archiveSpacingMs * 2).coerceIn(2_000L, 60_000L)
                            archivePausedUntil = System.currentTimeMillis() + archiveSpacingMs
                            LIVE_REPORT.add("Provider said too many requests (HTTP 429): catch-up lookups now ${archiveSpacingMs / 1000} s apart")
                        }
                    }
                }
            }
        }
        pending.forEach { archiveFetched[it.key] = job }
        job.invokeOnCompletion {
            synchronized(archiveFetched) {
                // A newer lookup may already hold the entry.
                pending.forEach { if (archiveFetched[it.key] === job) archiveFetched.remove(it.key) }
            }
        }
        job.start()
        job
    }

    private val stalkerGuideRequests = StalkerGuideRequests()

    /** Called by the visible guide, never by the playlist importer or the sports scan. */
    internal suspend fun fillStalkerGuide(rows: List<LiveChannel>, at: Long) = withContext(Dispatchers.IO) {
        val settings = prefs.currentSettings()
        val target = at - settings.epgOffsetMinutes * 60_000L
        val now = System.currentTimeMillis()
        val from = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
        val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24L * HOUR
        if (target !in from until to) return@withContext
        val sources = prefs.currentPlaylists().filter { it.isStalker && it.liveEnabled && it.useEmbeddedEpg }.associateBy { it.id }
        val generation = guideGeneration.value
        val overrides = prefs.userState.first().epgOverrides
        for (row in rows) {
            coroutineContext.ensureActive()
            val ref = row.stalkerRef ?: continue
            val pl = sources[row.sourceId] ?: continue
            val key = ChannelPlacement.baseKeyOf(row.key)
            val identity = ref.sourceIdentity ?: continue
            if (key in overrides || row.key in overrides || identity != com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl)) continue
            // putChannelRange writes through shared guide links. Never write portal data
            // into an external guide or a different channel matched by name.
            val auto = _autoMatches.value[key]
            if (auto != null && (auto.sourceId != "auto_stalker_${pl.id}_$identity" || auto.xmltvId != ref.providerId)) continue
            val ch = if (key == row.key) row else row.copy(key = key)
            val shift = guideShiftMs(ch, overrides)
            try {
                if (_programs.value[key].orEmpty().any { it.stopMs > target && it.startMs < target + HOUR }) continue
                if (guideInDb && guideDb.channelRange(key, target, target + HOUR).isNotEmpty()) continue
                val zone = java.time.ZoneId.of(pl.stalkerConfig?.timezone ?: "UTC")
                val date = java.time.Instant.ofEpochMilli(target - shift).atZone(zone).toLocalDate().toString()
                stalkerGuideRequests.request(identity, ref.providerId, date) {
                    val day = stalker.client(pl).channelDay(ref.providerId, date)
                    val imported = day.mapNotNull { p ->
                        if (p.stopMillis + shift <= from || p.startMillis + shift >= to || p.title.isBlank() ||
                            (p.description.isNullOrBlank() && isPlaceholderTitle(p.title))) null
                        else EpgProgram(p.startMillis + shift, p.stopMillis + shift, p.title,
                            description = p.description, category = p.category, providerProgramId = p.archiveProgramId,
                            providerSourceIdentity = ref.sourceIdentity.takeIf { p.archiveProgramId != null })
                    }
                    coroutineContext.ensureActive()
                    if (imported.isNotEmpty() && guideGeneration.value == generation) {
                        val latest = prefs.userState.first().epgOverrides
                        if (key !in latest && row.key !in latest) storeStalkerListings(pl, ch, imported, missingOnly = true)
                    }
                    LIVE_REPORT.add("Stalker visible guide: ${day.size} decoded, ${imported.size} usable")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                LIVE_REPORT.add("Stalker visible guide: " + com.nuvio.tv.livetv.stalker.StalkerGateway.safeUpdateError(failure))
            }
        }
    }

    private suspend fun loadStalkerArchive(pl: PlaylistSource, ch: LiveChannel, overrides: Map<String, EpgAssignment>): Boolean {
        val ref = ch.stalkerRef ?: return false
        if (ref.sourceIdentity != com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl))
            throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
        val days = ch.catchup?.days?.takeIf { it > 0 } ?: return false
        val client = stalker.client(pl)
        val zone = runCatching { java.time.ZoneId.of(pl.stalkerConfig?.timezone ?: "UTC") }.getOrElse {
            throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.GUIDE_TIMEZONE_UNSUPPORTED)
        }
        val profile = prefs.activeProfileId.value
        val generation = guideGeneration.value
        val settings = prefs.currentSettings()
        val now = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
        val shift = guideShiftMs(ch, overrides)
        val keptFrom = now - minOf(settings.epgPastHours.coerceAtLeast(1), days.coerceAtMost(14) * 24) * HOUR
        // The portal takes local calendar dates, including 23- and 25-hour days.
        fun date(at: Long) = java.time.Instant.ofEpochMilli(at - shift).atZone(zone).toLocalDate()
        var day = date(now)
        val first = date(keptFrom)
        val imported = ArrayList<EpgProgram>()
        var failed: Exception? = null
        while (!day.isBefore(first)) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val rows = try {
                client.archiveGuide(ref.providerId, day.toString())
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (e is com.nuvio.stalker.StalkerException && e.error == com.nuvio.stalker.StalkerError.STALE_SESSION) throw e
                failed = e
                break
            }
            for (p in rows) {
                imported += EpgProgram(p.startMillis + shift, p.stopMillis + shift, p.title,
                    description = p.description, category = p.category,
                    providerProgramId = p.archiveProgramId,
                    providerSourceIdentity = ref.sourceIdentity.takeIf { p.archiveProgramId != null })
            }
            day = day.minusDays(1)
        }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (profile != prefs.activeProfileId.value || generation != guideGeneration.value)
            throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
        // Preserve successful dates, but let the caller retry the incomplete archive.
        if (failed != null) {
            val usable = imported.filter { it.stopMs > keptFrom }
            if (usable.isNotEmpty()) storeStalkerListings(pl, ch, usable, missingOnly = false)
            throw failed
        }
        imported.removeAll { it.stopMs <= keptFrom }
        if (imported.isEmpty()) return false
        storeStalkerListings(pl, ch, imported, missingOnly = false)
        val at = guideClock()
        return imported.any { it.stopMs <= at && CatchupUrlBuilder.isAvailable(ch, it, at) }
    }

    private suspend fun storeStalkerListings(pl: PlaylistSource, ch: LiveChannel, imported: List<EpgProgram>, missingOnly: Boolean) {
        stalker.assertCurrent(pl)
        val from = imported.minOf { it.startMs }
        val to = imported.maxOf { it.stopMs }
        val displayAt = guideClock()
        rangeMutex.withLock {
            // Browsing fills gaps only. An explicit catch-up read can still add replay IDs.
            val existing = if (guideInDb) guideDb.channelRange(ch.key, from, to) else _programs.value[ch.key].orEmpty()
            val additions = if (!missingOnly) imported else imported.filter { p ->
                existing.none { it.stopMs > p.startMs && it.startMs < p.stopMs }
            }
            if (additions.isEmpty()) return
            val merged = (existing + additions).associateBy { it.startMs }.values.sortedBy { it.startMs }
            prefs.withCurrentPlaylist(pl) {
                if (guideInDb) guideDb.putChannelRange(ch.key, from, to, merged)
                if (guideInDb && PlaybackMemory.compact.value) return@withCurrentPlaylist
                val current = _programs.value[ch.key].orEmpty()
                val all = addShows(current, merged)
                if (guideInDb) {
                    guideRangeCache.track(ch.key)
                    guideNowNext.record(listOf(ch.key), guideDb.nowNext(displayAt, channels = listOf(ch.key)), displayAt)
                }
                val next = _programs.value + (ch.key to all)
                _programs.value = if (guideInDb) retainGuideRanges(next) else next
            }
        }
    }

    /** One channel's whole schedule (overlay mode's days, catch-up following into later shows). */
    /** A channel's listings from an hour ago to [days] ahead (series recordings look through these). */
    suspend fun upcomingListings(channelKey: String, days: Int): List<EpgProgram> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val key = guideKeyFor(channelKey)
        if (!guideInDb) return@withContext _programs.value[key].orEmpty()
        runCatching { guideDb.channelRange(key, now - HOUR, now + days * 24 * HOUR) }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: _programs.value[key].orEmpty()
    }

    /** A channel's stored listings between [fromMs] and [toMs] (a series' backup copy looks for its airing). */
    suspend fun listingsBetween(channelKey: String, fromMs: Long, toMs: Long): List<EpgProgram> = withContext(Dispatchers.IO) {
        val key = guideKeyFor(channelKey)
        val list = if (!guideInDb) null else runCatching { guideDb.channelRange(key, fromMs, toMs) }.getOrNull()
        (list?.takeIf { it.isNotEmpty() } ?: _programs.value[key].orEmpty()).filter { it.stopMs > fromMs && it.startMs < toMs }
    }

    fun ensureChannelSchedule(channelKey: String) = loadScheduleWindow(channelKey, full = true)

    /** The overlay's fourteen-row preview previously used the global 21-hour window. */
    fun ensureSchedulePreview(channelKey: String) = loadScheduleWindow(channelKey, full = false)

    fun releaseScheduleViewport() {
        scheduleWindow.clear()
        scheduleReadJob?.cancel()
    }

    private fun loadScheduleWindow(channelKey: String, full: Boolean) {
        if (!guideInDb) return
        val key = guideKeyFor(channelKey)
        val request = scheduleWindow.begin()
        scheduleReadJob?.cancel()
        val token = guideShowing.get()
        scheduleReadJob = scope.launch(BackgroundWork.reads) {
            val settings = prefs.currentSettings()
            val at = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
            val from = at - (if (full) settings.epgPastHours.coerceAtLeast(1) else 3) * HOUR
            val to = at + (if (full) settings.epgFutureDays.coerceAtLeast(1) * 24 else 18) * HOUR
            if (!scheduleWindow.select(request, key, GuideRangeCache.Window(from, to))) return@launch
            val list = browsingRange(from, to, light = !full, channels = listOf(key))?.get(key) ?: return@launch
            rangeMutex.withLock {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (token != guideShowing.get() || !scheduleWindow.owns(request)) return@withLock
                val cur = _programs.value
                guideRangeCache.record(listOf(key), from, to)
                _programs.value = retainGuideRanges(cur + (key to addShows(cur[key], list)))
            }
        }
    }

    /** Keep a replay's playhead/next show available even after its overlay and group are gone. */
    fun ensureCatchupRange(channelKey: String, at: Long) {
        if (!guideInDb) return
        val key = guideKeyFor(channelKey)
        val token = guideShowing.get()
        val existing = catchupWindow.current()
        if (existing?.channel == key && existing.window.contains(at - 5 * 60_000L, at + HOUR) &&
            catchupLoadedGeneration == token && (catchupReadJob?.isActive == true ||
                (catchupLoadedRequest == existing.request && catchupLoadedRevision == guideDb.changes))) return
        val request = catchupWindow.begin()
        catchupReadJob?.cancel()
        val window = GuideRangeCache.Window(at - 3 * HOUR, at + 18 * HOUR)
        if (!catchupWindow.select(request, key, window)) return
        catchupLoadedGeneration = token
        catchupReadJob = scope.launch(BackgroundWork.reads) {
            val revision = guideDb.changes
            val got = browsingRange(window.from, window.to, light = true, channels = listOf(key)) ?: return@launch
            val list = got[key].orEmpty()
            rangeMutex.withLock {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (token != guideShowing.get() || revision != guideDb.changes || !catchupWindow.owns(request)) return@withLock
                val cur = _programs.value
                guideRangeCache.record(listOf(key), window.from, window.to)
                _programs.value = retainGuideRanges(cur + (key to addShows(cur[key], list)))
                catchupLoadedRequest = request
                catchupLoadedRevision = revision
            }
        }
    }

    fun releaseCatchupViewport() { catchupWindow.clear(); catchupReadJob?.cancel() }

    /**
     * [list] added to a channel's loaded listings [cur]: shows already there (by start time) are
     * kept as they are, the rest go in, in start order. The one way every read adds listings,
     * so the guide and overlay mode always have the same shows.
     */
    private fun addShows(cur: List<EpgProgram>?, list: List<EpgProgram>): List<EpgProgram> = updateGuideShows(cur, list)

    /** Everything the matched guide depends on; a different value means the cache is stale. */
    private suspend fun guideFingerprint(settings: LiveTvSettings, targets: List<EpgTarget>): String {
        val overrides = prefs.userState.first().epgOverrides
        val sb = StringBuilder()
        sb.append(GUIDE_CACHE_VERSION).append('|')
        sb.append(settings.epgPastHours).append('|').append(settings.epgFutureDays).append('|')
        targets.forEach { t ->
            val f = epgFile(t.fileId)
            sb.append(t.fileId).append(':').append(f.length()).append(':').append(contentStamp(f))
            if (t.shiftMs != 0L) sb.append(":s=").append(t.shiftMs / 60_000L)
            sb.append(',')
        }
        sb.append('|').append(overrides.hashCode())
        sb.append('|').append(guideChannelSignature(_channels.value))
        guideUsersStamp()?.let { sb.append("|gu=").append(it) }
        sharedShiftStamp()?.let { sb.append("|gs=").append(it) }
        nameMatchOff().takeIf { it.isNotEmpty() }?.let { sb.append("|nm=").append(it.sorted().joinToString(",")) }
        return sb.toString()
    }

    /** Add-on lists whose guide matching by channel name is switched off. */
    private suspend fun nameMatchOff(): Set<String> =
        prefs.currentPlaylists().filter { it.isAddon && !it.guideNameMatch }.mapTo(HashSet()) { it.id }

    /** One guide file as the fingerprint sees it (also the format of the Assign EPG lists' stamp). */
    private fun targetStamp(t: EpgTarget): String {
        val f = epgFile(t.fileId)
        return t.fileId + ":" + f.length() + ":" + contentStamp(f) + (if (t.shiftMs != 0L) ":s=${t.shiftMs / 60_000L}" else "")
    }

    /** The time shift in a stamp made by [targetStamp] (with the hours kept after it). */
    private fun stampShiftMs(stamp: String): Long =
        Regex(""":s=(-?\d+)(?:\||$)""").find(stamp)?.groupValues?.get(1)?.toLongOrNull()?.times(60_000L) ?: 0L

    /** The channels' tvg-shifts as the fingerprint sees them (null when no channel has one: older stamps stay valid). */
    private fun tvgShiftStamp(): String? {
        var h = 0L
        var any = false
        for (c in _channels.value) if (c.tvgShiftMinutes != 0) { any = true; h = h * 31 + c.key.hashCode() * 7L + c.tvgShiftMinutes }
        return if (any) h.toString() else null
    }

    /**
     * The fingerprint's parts, stored next to it: settings and hand-picked guides ("base"), each
     * guide file in order ("targets"), and each playlist's channels ("playlists"). With these, a
     * playlist turned off or removed can be told apart from any other change (see
     * [dropRemovedPlaylistsFromGuide]).
     */
    private suspend fun guideParts(settings: LiveTvSettings, targets: List<EpgTarget>, fingerprint: String): String {
        val overrides = prefs.userState.first().epgOverrides
        val noNameMatch = nameMatchOff()
        val playlists = JSONObject()
        _channels.value.groupBy { it.sourceId }.forEach { (id, list) ->
            // Guides switched off for this playlist go with it (a playlist taken away takes its switches along).
            val off = targets.filter { !guideFor(it.fileId, id) }.map { it.fileId }.sorted()
            playlists.put(id, guideChannelSignature(list) + (if (off.isEmpty()) "" else "|off=" + off.joinToString(",")) +
                (if (id in noNameMatch) "|nm=off" else ""))
        }
        return JSONObject()
            .put("fp", fingerprint)
            .put("base", "$GUIDE_CACHE_VERSION|${settings.epgPastHours}|${settings.epgFutureDays}|${overrides.hashCode()}" +
                (tvgShiftStamp()?.let { "|tvg=$it" } ?: "") + (sharedShiftStamp()?.let { "|gs=$it" } ?: ""))
            .put("targets", org.json.JSONArray(targets.map { targetStamp(it) }))
            .put("playlists", playlists)
            .toString()
    }

    /**
     * A playlist turned off or removed changes the guide's fingerprint, which used to mean reading
     * every other guide file again from start to finish. But each channel's guide match only
     * depends on that channel and the guides, so taking a playlist away changes nothing for the
     * others: its channels' listings are simply deleted from the stored guide.
     *
     * Only when nothing else changed: same settings and hand-picked guides, every other playlist
     * with exactly the channels it had, and the remaining guide files unchanged and in the same
     * order (a playlist's built-in guide may go with it, as long as no remaining channel was
     * matched to it). Otherwise (or for a guide stored by an older version) false: read it all.
     */
    private suspend fun dropRemovedPlaylistsFromGuide(settings: LiveTvSettings, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
        val channels = _channels.value
        if (channels.isEmpty()) return@withContext false
        val stored = runCatching { guideDb.fingerprint() }.getOrNull() ?: return@withContext false
        val old = runCatching { guideDb.parts()?.let { JSONObject(it) } }.getOrNull() ?: return@withContext false
        if (old.optString("fp") != stored) return@withContext false
        val fingerprint = guideFingerprint(settings, targets)
        val partsText = guideParts(settings, targets, fingerprint)
        val now = JSONObject(partsText)
        if (old.optString("base") != now.optString("base")) return@withContext false

        // Guide files: the remaining ones unchanged and in the same order, the rest only taken away.
        fun list(o: JSONObject): List<String> {
            val a = o.optJSONArray("targets") ?: return emptyList()
            return List(a.length()) { a.getString(it) }
        }
        val oldTargets = list(old)
        val newTargets = list(now)
        var i = 0
        for (t in oldTargets) if (i < newTargets.size && newTargets[i] == t) i++
        if (i != newTargets.size) return@withContext false
        val keptTargetIds = targets.mapTo(HashSet()) { it.fileId }
        val removedTargets = oldTargets.map { it.substringBefore(':') }.filterTo(HashSet()) { it !in keptTargetIds }

        // Playlists: every one still on has exactly the channels it had.
        val oldPl = old.optJSONObject("playlists") ?: return@withContext false
        val newPl = now.getJSONObject("playlists")
        for (id in newPl.keys()) if (oldPl.optString(id) != newPl.getString(id)) return@withContext false
        val removedPlaylists = oldPl.keys().asSequence().filterTo(HashSet()) { !newPl.has(it) }
        if (removedPlaylists.isEmpty()) return@withContext false

        val keys = channels.mapTo(HashSet()) { it.key }
        // A remaining channel matched to a guide that went away would need another match: read it all.
        val auto = runCatching { guideDb.autoMatches() }.getOrNull() ?: return@withContext false
        if (auto.any { (key, a) -> key in keys && a.sourceId in removedTargets }) return@withContext false

        // Hidden channels: group ids can change with the number of playlists ("playlist::group"
        // with several, just "group" with one), so check what's hidden against the stored guide.
        val hidden = prefs.currentHiddenEverywhere()
        val nowHidden = channels.filter { hidden.hides(it.key, it.groupId) }.mapTo(HashSet()) { it.key }
        val skipped = (loadSkipped() ?: emptySet()).filterTo(HashSet()) { it in keys }
        if (keys.any { it in skipped && it !in nowHidden }) return@withContext false // shown again: needs listings
        val newlyHidden = nowHidden - skipped
        // The same for one hand-assigned to it: it goes back to an automatic match.
        val overrides = prefs.userState.first().epgOverrides
        if (overrides.any { (key, a) -> ChannelPlacement.baseKeyOf(key) in keys && a.sourceId in removedTargets }) return@withContext false

        runCatching { guideDb.dropPlaylists(removedPlaylists, newlyHidden, fingerprint, partsText, removedTargets) }
            .onFailure { Log.w(TAG, "Couldn't take turned-off playlists out of the guide", it); return@withContext false }
        saveSkipped(skipped + newlyHidden)
        val logos = _epgLogos.value.filterKeys { it in keys }
        if (logos.size != _epgLogos.value.size) { _epgLogos.value = logos; saveEpgLogos(logos) }
        if (_epgSources.value.isNotEmpty()) _epgSources.value = _epgSources.value.filter { it.sourceId !in removedTargets }
        LIVE_REPORT.add("Guide: ${removedPlaylists.size} playlist(s) taken out without re-reading the guides")
        scheduleCompact()
        // The guide now matches its fingerprint: load it the usual way.
        loadGuideFromDb(settings, targets, preReadGuide())
    }

    private suspend fun loadSavedGuide(settings: LiveTvSettings, targets: List<EpgTarget>): Boolean = withContext(Dispatchers.IO) {
        val file = savedGuideFile
        if (!file.exists() || _channels.value.isEmpty()) return@withContext false
        val expected = guideFingerprint(settings, targets)
        runCatching {
            java.io.DataInputStream(java.io.BufferedInputStream(java.util.zip.GZIPInputStream(file.inputStream()), 64 * 1024)).use { input ->
                val storedFingerprint = input.readUTF()
                val hasProviderIdentity = storedFingerprint.startsWith("stalker2|")
                val hasProviderIds = hasProviderIdentity || storedFingerprint.startsWith("stalker1|")
                if (storedFingerprint.removePrefix("stalker1|").removePrefix("stalker2|") != expected) return@withContext false
                val programs = HashMap<String, List<EpgProgram>>()
                val providerIdentities = ProgrammeIdentityPool()
                repeat(input.readInt()) {
                    val key = input.readUTF()
                    val list = ArrayList<EpgProgram>()
                    repeat(input.readInt()) {
                        val start = input.readLong()
                        val stop = input.readLong()
                        val title = input.readUTF()
                        val desc = readOpt(input)
                        val category = readOpt(input)
                        val episode = XmltvParser.cleanEpisode(readOpt(input))
                        val icon = readOpt(input)
                        val year = input.readInt().takeIf { it > 0 }
                        val people = List(input.readInt()) { input.readUTF() }
                        val providerId = if (hasProviderIds) readOpt(input) else null
                        val providerIdentity = if (hasProviderIdentity) providerIdentities.share(readOpt(input)) else null
                        list += EpgProgram(start, stop, title, desc, category, episode, icon, year, people, providerId, providerIdentity)
                    }
                    programs[key] = list
                }
                val auto = HashMap<String, EpgAssignment>()
                repeat(input.readInt()) {
                    auto[input.readUTF()] = EpgAssignment(input.readUTF(), input.readUTF())
                }
                // Drop shows that have ended since the cache was saved (outside the window).
                val windowStart = System.currentTimeMillis() - settings.epgPastHours.coerceAtLeast(1) * HOUR
                _programs.value = programs.mapValues { (_, l) -> l.filter { it.stopMs > windowStart } }
                _autoMatches.value = auto
                epgDetailsPending = true
                true
            }
        }.getOrElse {
            Log.w(TAG, "Saved guide unreadable", it)
            false
        }
    }

    private fun saveGuide(fingerprint: String, programs: Map<String, List<EpgProgram>>, auto: Map<String, EpgAssignment>) {
        // Huge guides (hundreds of thousands of listings) would make a very large file that's
        // slow to write and read; those are simply re-matched at start as before.
        if (programs.values.sumOf { it.size } > MAX_SAVED_LISTINGS) {
            savedGuideFile.delete()
            return
        }
        runCatching {
            val tmp = File(baseDir, "guide_cache.tmp")
            java.io.DataOutputStream(java.io.BufferedOutputStream(java.util.zip.GZIPOutputStream(tmp.outputStream()), 64 * 1024)).use { out ->
                out.writeUTF("stalker2|" + fingerprint)
                out.writeInt(programs.size)
                programs.forEach { (key, list) ->
                    out.writeUTF(key)
                    out.writeInt(list.size)
                    list.forEach { p ->
                        out.writeLong(p.startMs)
                        out.writeLong(p.stopMs)
                        out.writeUTF(p.title.take(500))
                        writeOpt(out, p.description?.take(4000))
                        writeOpt(out, p.category?.take(200))
                        writeOpt(out, p.episode?.take(200))
                        writeOpt(out, p.icon?.take(1000))
                        out.writeInt(p.year ?: 0)
                        out.writeInt(p.people.size.coerceAtMost(20))
                        p.people.take(20).forEach { out.writeUTF(it.take(200)) }
                        writeOpt(out, p.providerProgramId)
                        writeOpt(out, p.providerSourceIdentity)
                    }
                }
                out.writeInt(auto.size)
                auto.forEach { (key, a) -> out.writeUTF(key); out.writeUTF(a.sourceId); out.writeUTF(a.xmltvId) }
            }
            if (!tmp.renameTo(savedGuideFile)) { tmp.copyTo(savedGuideFile, overwrite = true); tmp.delete() }
        }.onFailure { Log.w(TAG, "Couldn't save the guide", it) }
    }

    private fun readOpt(input: java.io.DataInputStream): String? = if (input.readBoolean()) input.readUTF() else null

    private fun writeOpt(out: java.io.DataOutputStream, value: String?) {
        out.writeBoolean(value != null)
        if (value != null) out.writeUTF(value)
    }

    /** True while a routine update runs (see [refreshLocked], [rebuildLocked]): its progress isn't announced. */
    @Volatile private var routineRun = false

    /** Whether part of a guide update may run beside another right now (see [GuideOverlap]). */
    private fun roomForSecondTask(): Boolean = runCatching {
        val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val ram = android.app.ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        val heap = Runtime.getRuntime()
        GuideOverlap.hasRoom(
            lowRamDevice = manager.isLowRamDevice,
            lowMemory = ram.lowMemory,
            totalBytes = ram.totalMem,
            availableBytes = ram.availMem,
            thresholdBytes = ram.threshold,
            heapUsedBytes = heap.totalMemory() - heap.freeMemory(),
            heapMaxBytes = heap.maxMemory(),
            playing = somethingPlaying(),
            cores = heap.availableProcessors(),
        )
    }.getOrDefault(false)

    private fun somethingPlaying(): Boolean = BackgroundWork.nuvioPlaying.value || BackgroundWork.liveHold.value ||
        com.nuvio.tv.livetv.player.LiveWatching.active.value != null

    private fun setStatus(loading: Boolean, message: String?, quiet: Boolean = false, loud: Boolean = false) {
        _status.value = _status.value.copy(loading = loading, message = message, quiet = quiet, silent = routineRun && !loud)
    }

    /** Resolve UI text at emission, against the app setting rather than the system locale. */
    private fun statusText(id: Int, vararg args: Any): String =
        context.withAppLocale().getString(id, *args)

    private fun readingChannelsMessage(name: String, current: Int, total: Int): String =
        if (total > 1) statusText(R.string.iptv_repository_status_reading_channels_from_numbered, name, current, total)
        else statusText(R.string.iptv_repository_status_reading_channels_from, name)

    private fun readingGuideMessage(name: String, current: Int = 1, total: Int = 1, percent: Long? = null): String {
        val localized = context.withAppLocale()
        return when {
            percent != null && total > 1 -> localized.getString(R.string.iptv_repository_status_reading_guide_progress_numbered, name, current, total, percent)
            percent != null -> localized.getString(R.string.iptv_repository_status_reading_guide_progress, name, percent)
            total > 1 -> localized.getString(R.string.iptv_repository_status_reading_guide_numbered, name, current, total)
            else -> localized.getString(R.string.iptv_repository_status_reading_guide, name)
        }
    }

    private fun matchingGuideMessage(name: String, current: Int, total: Int): String =
        if (total > 1) statusText(R.string.iptv_repository_status_matching_guide_numbered, name, current, total)
        else statusText(R.string.iptv_repository_status_matching_guide, name)

    private fun downloadProgressMessage(label: (Context) -> String, read: Long, total: Long?): String {
        val localized = context.withAppLocale()
        return if (total != null) localized.getString(R.string.iptv_repository_status_download_progress_total,
            label(localized), statusSizeLabel(localized, read), statusSizeLabel(localized, total))
        else localized.getString(R.string.iptv_repository_status_download_progress,
            label(localized), statusSizeLabel(localized, read))
    }

    /** UI-only sizes: leave [sizeLabel] unchanged for logs and reports. */
    private fun statusSizeLabel(localized: Context, bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> localized.getString(R.string.iptv_repository_status_size_gb, bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> localized.getString(R.string.iptv_repository_status_size_mb, bytes / (1024.0 * 1024))
        else -> localized.getString(R.string.iptv_repository_status_size_kb, bytes / 1024)
    }

    /** The detailed notice only; the persisted/diagnostic error above stays unchanged. */
    private fun playlistNoticeError(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> statusText(R.string.iptv_repository_status_unknown_host_address,
            e.message?.substringAfter("\"")?.substringBefore("\"") ?: statusText(R.string.iptv_repository_status_address))
        is java.net.SocketTimeoutException -> statusText(R.string.iptv_repository_status_provider_timeout)
        else -> e.message ?: e.javaClass.simpleName
    }

    /** What went wrong with a download, in plain words (for the pill). */
    private fun plainDownloadError(e: Throwable): String = when {
        isStorageFull(e) -> statusText(R.string.iptv_repository_status_storage_full_short)
        else -> plainNetworkError(e)
    }

    private fun plainNetworkError(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> statusText(R.string.iptv_repository_status_unknown_host_short)
        is java.net.SocketTimeoutException -> statusText(R.string.iptv_repository_status_timeout_short)
        else -> e.message?.takeIf { it.isNotBlank() } ?: statusText(R.string.iptv_repository_status_generic_error)
    }

    /** The device ran out of storage (the database or a file couldn't be written). */
    private fun isStorageFull(e: Throwable): Boolean {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth++ < 8) {
            if (t is android.database.sqlite.SQLiteFullException) return true
            val m = t.message.orEmpty()
            if ("ENOSPC" in m || "No space left" in m || "SQLITE_FULL" in m || "database or disk is full" in m) return true
            t = t.cause
        }
        return false
    }

    private data class EpgTarget(
        val fileId: String,
        val sourceId: String?,
        val name: String,
        val url: String,
        val userAgent: String,
        /** A playlist's own (built-in) guide: that playlist. */
        val playlistId: String? = null,
        /** How far this guide's listings are moved (its own time shift), in ms. */
        val shiftMs: Long = 0L,
        /** No user agent typed in for it (or its playlist): turned away, it's asked again as a media player. */
        val autoAgent: Boolean = false,
        /** Other playlists whose own (built-in) guide is this same one. */
        val alsoFor: Set<String> = emptySet()
    )

    /** Each guide file's time shift (ms), and each playlist's built-in guide shift, as last collected. */
    @Volatile private var targetShifts: Map<String, Long> = emptyMap()
    @Volatile private var targetsCollected = false

    /** A guide that was deleted or switched off: a channel given it is matched automatically. */
    fun guideIsGone(sourceId: String): Boolean = targetsCollected && sourceId !in targetShifts
    @Volatile private var playlistGuideShifts: Map<String, Long> = emptyMap()

    /**
     * A built-in guide several playlists share is stored once, with the first one's time shift.
     * Guide file id -> how much further the others' channels are moved (ms), by playlist.
     */
    @Volatile private var sharedGuideShifts: Map<String, Map<String, Long>> = emptyMap()

    private fun sharedShift(guideId: String, playlistId: String): Long = sharedGuideShifts[guideId]?.get(playlistId) ?: 0L

    /** [sharedGuideShifts] as the fingerprint sees them (null when there are none: older stamps stay valid). */
    private fun sharedShiftStamp(): String? = sharedGuideShifts.takeIf { it.isNotEmpty() }?.toSortedMap()?.entries
        ?.joinToString(";") { (id, m) -> id + "=" + m.toSortedMap().entries.joinToString(",") { "${it.key}:${it.value}" } }?.hashCode()?.toString()

    /**
     * How far a channel's stored listings were moved: the time shift of the guide it's matched to
     * (or given in Assign EPG; its playlist's own guide when it has none) plus the playlist's
     * tvg-shift for it. Catch-up takes this back off: the archive goes by the guide's own times.
     */
    fun guideShiftMs(channel: LiveChannel, overrides: Map<String, EpgAssignment>): Long {
        // A guide picked for this spot alone wins; otherwise the original's guide (picked or automatic).
        val base = ChannelPlacement.baseKeyOf(channel.key)
        val picked = (overrides[channel.key] ?: overrides[base])?.takeIf { it.isNone || it.sourceId in targetShifts }
        val a = picked?.takeUnless { it.isNone } ?: _autoMatches.value[channel.key] ?: _autoMatches.value[base]
        val source = a?.let { targetShifts[it.sourceId] } ?: playlistGuideShifts[channel.sourceId] ?: 0L
        return source + (a?.let { sharedShift(it.sourceId, channel.sourceId) } ?: 0L) + channel.tvgShiftMinutes * 60_000L
    }

    private fun List<EpgProgram>.shiftedBy(ms: Long): List<EpgProgram> =
        if (ms == 0L || isEmpty()) this else map { it.copy(startMs = it.startMs + ms, stopMs = it.stopMs + ms) }

    /** Named EPG sources first (they win on conflicts), then EPG URLs embedded in playlists. */
    private suspend fun collectEpgTargets(): List<EpgTarget> {
        // The old one-for-everything time shifts, moved onto each playlist and guide (once).
        if (runCatching { prefs.moveTimeShiftsToSources() }.getOrDefault(false)) {
            LIVE_REPORT.add("Time shifts: the old Guide / Catch-Up Time Shift moved onto each playlist and guide")
        }
        val targets = mutableListOf<EpgTarget>()
        // Guide link -> the playlists that bring it as their own (built-in) guide.
        val ownersByUrl = HashMap<String, MutableSet<String>>()
        // A guide added on its own from the same server as a playlist (often that playlist's own
        // guide link) is asked for with that playlist's user agent, like the playlist itself:
        // some servers answer a different user agent with a different (or empty) guide.
        val allPlaylists = prefs.currentPlaylists()
        fun hostOf(u: String) = runCatching { java.net.URI(u.trim()).host?.lowercase() }.getOrNull()
        prefs.currentEpgSources().filter { it.enabled && it.url.isNotBlank() }.forEach { src ->
            val host = hostOf(src.url)
            val borrowed = if (src.userAgent.isNotBlank()) "" else allPlaylists.firstOrNull { pl ->
                pl.effectiveUserAgent.isNotBlank() && host != null &&
                    hostOf(if (pl.isXtream) pl.xtreamBase() else pl.url) == host
            }?.effectiveUserAgent.orEmpty()
            // Its own user agent first, then its playlist's, then the one that worked last time.
            val ua = src.userAgent.ifBlank { borrowed }.ifBlank { src.fallbackUserAgent }
            targets += EpgTarget(src.id, src.id, src.name, src.url, ua, shiftMs = src.shiftMinutes * 60_000L,
                autoAgent = src.userAgent.isBlank() && borrowed.isBlank())
        }
        val playlists = prefs.currentPlaylists().filter { it.liveEnabled && it.useEmbeddedEpg }
        for (pl in playlists) {
            if (pl.isAddon) {
                // The add-on's own guide, when its list has one (Stremio's native EPG).
                if (addonGuideFile(pl.id).exists()) {
                    targets += EpgTarget("auto_addon_${pl.id}", null, statusText(R.string.iptv_repository_built_in_guide_name, pl.name), "addon:${pl.id}", "",
                        playlistId = pl.id, shiftMs = pl.guideShiftMinutes * 60_000L)
                }
                continue
            }
            if (pl.isStalker) {
                val identity = pl.stalkerConfig?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.configIdentity(it) } ?: "invalid"
                targets += EpgTarget("auto_stalker_${pl.id}_$identity", null, statusText(R.string.iptv_repository_built_in_guide_name, pl.name), "stalker:${pl.id}", "",
                    playlistId = pl.id, shiftMs = pl.guideShiftMinutes * 60_000L)
                continue
            }
            val urls = mutableListOf<String>()
            pl.xtreamEpgUrl()?.let { urls += it }
            urls += embeddedEpgUrls[pl.id].orEmpty()
            urls.distinctBy { guideKey(it) }.forEach { link ->
                // The same guide as one already in the list (even written differently): that one
                // is this playlist's built-in guide too, so it isn't downloaded and read twice.
                val existing = targets.firstOrNull { !it.url.startsWith("stalker:") && !it.url.startsWith("addon:") && it.url.isNotBlank() && guideKey(it.url) == guideKey(link) }
                val url = existing?.url ?: link
                ownersByUrl.getOrPut(url) { HashSet() } += pl.id
                if (existing != null && existing.playlistId != pl.id) {
                    targets[targets.indexOf(existing)] = existing.copy(alsoFor = existing.alsoFor + pl.id)
                }
                if (existing == null) {
                    targets += EpgTarget(
                        "auto_" + sha1(url), null, statusText(R.string.iptv_repository_built_in_guide_name, pl.name), url, pl.effectiveUserAgent,
                        playlistId = pl.id, shiftMs = pl.guideShiftMinutes * 60_000L,
                        autoAgent = pl.userAgent.isBlank()
                    )
                }
            }
        }
        // Channels matched by hand to a built-in guide on an older phone version carry the phone's
        // old name for it: read as this TV's name, so they keep their guide after syncing.
        prefs.setGuideIdAliases(targets.filter { it.sourceId == null && it.fileId.startsWith("auto_") && !it.url.startsWith("stalker:") && !it.url.startsWith("addon:") }
            .associate { oldPhoneGuideId(it.url) to it.fileId })
        // Which playlists each guide is for (each playlist's Guides switches). A playlist's own
        // built-in guide is always on for it (its "Load built-in guide" switch decides that).
        val live = allPlaylists.filter { it.liveEnabled }
        val users = HashMap<String, Set<String>>()
        for (t in targets) {
            val owners = if (t.url.startsWith("stalker:") || t.url.startsWith("addon:")) setOfNotNull(t.playlistId) else ownersByUrl[t.url].orEmpty()
            val key = t.sourceId ?: t.playlistId?.let { PlaylistSource.builtInGuideKey(it) }
            users[t.fileId] = live.filter { it.id in owners || key == null || key !in it.guidesOff }.mapTo(HashSet()) { it.id }
        }
        // A guide no playlist uses isn't downloaded or read (only when there are playlists to use one).
        if (live.isNotEmpty()) targets.removeAll { users[it.fileId].isNullOrEmpty() }
        val everyone = live.mapTo(HashSet()) { it.id }
        guideUsers = users.filter { (id, set) -> set != everyone && targets.any { it.fileId == id } }
        targetShifts = targets.associate { it.fileId to it.shiftMs }
        targetsCollected = true
        playlistGuideShifts = allPlaylists.associate { it.id to it.guideShiftMinutes * 60_000L }
        // Not for a guide added on its own: that one has a time shift of its own.
        sharedGuideShifts = targets.filter { it.sourceId == null && it.alsoFor.isNotEmpty() }.associate { t ->
            t.fileId to t.alsoFor.associateWith { (playlistGuideShifts[it] ?: 0L) - t.shiftMs }.filterValues { it != 0L }
        }.filterValues { it.isNotEmpty() }
        return targets
    }

    /**
     * What makes two guide links the same guide: one Xtream login's xmltv.php (on any of the
     * provider's addresses), or the same address written differently (http/https, letter case,
     * order of the parts after "?").
     */
    private fun guideKey(link: String): String {
        val u = link.trim().toHttpUrlOrNull() ?: return link.trim()
        val user = u.queryParameter("username")
        val pass = u.queryParameter("password")
        if (u.encodedPath.endsWith("xmltv.php", ignoreCase = true) && !user.isNullOrBlank() && !pass.isNullOrBlank()) return "xmltv|$user|$pass"
        val params = u.queryParameterNames.flatMap { k -> u.queryParameterValues(k).map { "$k=$it" } }.sorted().joinToString("&")
        val port = if (u.port != okhttp3.HttpUrl.defaultPort(u.scheme)) ":${u.port}" else ""
        return "${u.host.lowercase()}$port${u.encodedPath}?$params"
    }

    /**
     * Guide file id -> the playlists it's switched on for, for guides that aren't on for every
     * playlist (as last collected). A guide not listed here is used by every playlist.
     */
    @Volatile private var guideUsers: Map<String, Set<String>> = emptyMap()

    /** Whether channels of playlist [playlistId] may get their listings from guide file [fileId]. */
    private fun guideFor(fileId: String, playlistId: String): Boolean =
        guideUsers[fileId]?.let { playlistId in it } ?: true

    /** The guides' per-playlist switches as the fingerprint sees them (null when every guide is on for every playlist: older stamps stay valid). */
    private fun guideUsersStamp(): String? {
        val g = guideUsers
        if (g.isEmpty()) return null
        return g.toSortedMap().entries.joinToString(";") { (id, set) -> id + "=" + set.sorted().joinToString(",") }.hashCode().toString()
    }

    private val embeddedEpgUrls = HashMap<String, List<String>>()

    /** Playlists that bring a guide of their own (Xtream and Stalker logins, M3U links whose header names one, add-on lists with a guide). */
    fun playlistsWithOwnGuide(playlists: List<PlaylistSource>): Set<String> =
        playlists.filter { it.isXtream || it.isStalker || !embeddedEpgUrls[it.id].isNullOrEmpty() || (it.isAddon && addonGuideFile(it.id).exists()) }.mapTo(HashSet()) { it.id }

    /** Channel key → stream link from an out-of-date saved channel list (see [loadSavedChannels]). */
    private var previousLinks: Map<String, String> = emptyMap()

    /**
     * A channel renamed in the playlist (by the provider or a playlist editor) gets a new key.
     * This moves favorites, hidden channels, groups you made, renames, guide choices and so on
     * over to it (see [RenamedChannels]). [before]: each channel's stream link before the
     * playlists were read again, null when there's no earlier list. Without one, any channel can
     * be the match, so that's only done once per TV (for channels renamed before this existed).
     */
    private suspend fun carryOverRenamedChannels(before: Map<String, String>?, now: List<LiveChannel>) {
        runCatching {
            if (now.isEmpty()) return
            val firstTime = !prefs.renamedChannelsChecked()
            if (before == null && !firstTime) return
            val current = now.mapTo(HashSet(now.size * 2)) { it.key }
            val lost = prefs.channelKeysInUse().filter { it !in current }
            val moves = RenamedChannels.match(lost, now, before.orEmpty(), onlyNew = !firstTime)
            if (moves.isNotEmpty()) {
                prefs.moveChannelKeys(moves)
                LIVE_REPORT.add("Renamed channels: settings moved over for ${moves.size}")
            }
            if (firstTime) prefs.setRenamedChannelsChecked()
        }.onFailure { Log.w(TAG, "Carrying settings over to renamed channels failed", it) }
    }

    /** "Adding channels from …" for playlists just added, or null when none were. */
    private fun addingMessage(names: List<String>): String? = when (names.size) {
        0 -> null
        1 -> statusText(R.string.iptv_repository_status_adding_playlist, names[0])
        else -> context.withAppLocale().resources.getQuantityString(R.plurals.iptv_repository_status_adding_playlists, names.size, names.size)
    }

    private class ChannelEntryFailure(cause: Throwable) : RuntimeException(cause)

    /**
     * Makes one channel list from every playlist that's on (numbers carry on from one playlist
     * to the next). Only playlists that changed are read again: the others' channels are taken
     * from the list already there (or the saved one), so turning a playlist off reads nothing
     * and turning one on reads just that one. [fixedMessage]: shown for the whole read instead
     * of naming each playlist, so adding a playlist doesn't look like the others are loading again.
     */
    private suspend fun buildChannels(fixedMessage: String? = null) = withContext(BackgroundWork.cpu()) {
        val saved = reusable
        reusable = null
        val oldChannels = _channels.value.takeIf { it.isNotEmpty() } ?: saved?.channels.orEmpty()
        val before = (oldChannels.takeIf { it.isNotEmpty() }?.associate { it.key to it.url } ?: previousLinks)
            .takeIf { it.isNotEmpty() }
        previousLinks = emptyMap()
        // What can be reused: channels by playlist, with the fingerprint part they were read with.
        val (reuseFrom, reuseSegments) = if (_channels.value.isNotEmpty()) _channels.value to builtSegments
        else (saved?.channels.orEmpty()) to (saved?.segments.orEmpty())
        val oldBySource = reuseFrom.groupBy { it.sourceId }
        val playlists = prefs.currentPlaylists().filter { it.liveEnabled }
        val multi = playlists.size > 1
        val out = ArrayList<LiveChannel>()
        val usedKeys = HashSet<String>()
        // In playlist order, like [channelsFingerprint], so the saved list matches it next time.
        val segments = LinkedHashMap<String, String>()
        playlists.forEach { segments[it.id] = playlistSegment(it) }
        var counter = 1
        var read = 0
        val toRead = playlists.count { reuseSegments[it.id] != segments[it.id] || oldBySource[it.id] == null }
        for (pl in playlists) {
            val file = playlistFile(pl.id)
            if (!file.exists()) continue
            if (pl.isStalker) {
                val expectedIdentity = pl.stalkerConfig?.let { com.nuvio.tv.livetv.stalker.StalkerGateway.configIdentity(it) }
                val savedIdentity = runCatching { openMaybeGzip(file).bufferedReader().use { reader ->
                    reader.readLine(); reader.readLine()?.removePrefix("#NUVIO-STALKER-CONFIG:")
                } }.getOrNull()
                if (expectedIdentity == null || savedIdentity != expectedIdentity) continue
            }
            val segment = segments.getValue(pl.id)
            val old = oldBySource[pl.id]
            if (reuseSegments[pl.id] == segment && old != null) {
                // Unchanged: same channels; only numbers (they carry on from the playlists
                // before it) and group ids (prefixed when there's more than one playlist) follow.
                for (c in old) {
                    val number = if (c.autoNumber) counter else c.number
                    counter = maxOf(counter, number) + 1
                    usedKeys += c.key
                    val groupId = if (multi) "${pl.id}::${c.group}" else c.group
                    out += if (number == c.number && groupId == c.groupId) c else c.copy(number = number, groupId = groupId)
                }
                continue
            }
            read++
            if (fixedMessage == null) setStatus(loading = true, message = readingChannelsMessage(pl.name, read, toRead))
            val firstNumber = counter
            val firstChannel = out.size
            val tail = PlaylistChannelTail(out, usedKeys, firstNumber)
            // Classify each link once, before its entry is built. The whole-playlist ratio is
            // known only at EOF; a bit per unmarked channel lets us remove strays afterward.
            var vodLinks = 0
            var liveLinks = 0
            var unmarkedLinks = 0
            var linkKind = PlaylistLinks.Kind.UNMARKED
            val skipVod: ((String) -> Boolean)? = if (pl.isStalker || pl.isAddon) null else { url ->
                linkKind = PlaylistLinks.classify(url)
                (linkKind == PlaylistLinks.Kind.VOD).also { if (it) vodLinks++ }
            }
            // The playlist's own User-Agent: one shared copy for every channel with no headers of its own.
            val playlistAgent = pl.effectiveUserAgent
            val agentOnly = if (playlistAgent.isNotBlank()) mapOf("User-Agent" to playlistAgent) else emptyMap()
            val parsed = runCatching {
                openMaybeGzip(file).reader(Charsets.UTF_8).buffered(64 * 1024).use { reader ->
                    M3uParser.read(reader, skipVod, context.withAppLocale().getString(R.string.iptv_channel_fallback)) { e ->
                        try {
                            if (!pl.isStalker && !pl.isAddon) {
                                if (linkKind == PlaylistLinks.Kind.LIVE) liveLinks++ else {
                                    unmarkedLinks++
                                    tail.unmarkedEntry()
                                }
                            }
                            val portalRef = if (pl.isStalker) decodeStalkerEntry(e.url) ?: return@read else null
                            val groupTitle = if (portalRef != null && e.group?.startsWith("stalker-group:") == true) {
                                runCatching { String(android.util.Base64.decode(e.group.removePrefix("stalker-group:"), android.util.Base64.NO_WRAP), Charsets.UTF_8) }.getOrDefault(statusText(R.string.iptv_repository_uncategorized))
                            } else e.group?.ifBlank { null } ?: statusText(R.string.iptv_repository_uncategorized)
                            val baseKey = if (portalRef != null) "${pl.id}|stalker|${portalRef.providerId.encodeURLParameter()}" else "${pl.id}|${e.tvgId ?: ""}|${e.name}"
                            var key = baseKey
                            var n = 2
                            while (!usedKeys.add(key)) { key = "$baseKey#${n++}" }
                            val number = e.chno ?: counter
                            counter = maxOf(counter, number) + 1
                            val headers = if (playlistAgent.isNotBlank() && "User-Agent" !in e.headers) {
                                if (e.headers.isEmpty()) agentOnly else e.headers + ("User-Agent" to playlistAgent)
                            } else e.headers
                            out += LiveChannel(
                                key = key,
                                sourceId = pl.id,
                                sourceName = pl.name,
                                name = e.name,
                                tvgId = portalRef?.providerId ?: e.tvgId,
                                tvgName = if (portalRef != null) e.name else e.tvgName,
                                logo = e.logo,
                                groupId = if (multi) "${pl.id}::$groupTitle" else groupTitle,
                                // Names stay exactly as the playlist has them (the playlist is shown, if you want
                                // it, with "Group by playlist").
                                group = groupTitle,
                                number = number,
                                url = if (portalRef != null) "stalker:${pl.id}:${portalRef.providerId}" else pl.m3uStreamLink(e.url),
                                headers = headers,
                                catchup = e.catchup,
                                drm = e.drm,
                                tvgShiftMinutes = e.tvgShiftMinutes,
                                autoNumber = e.chno == null,
                                stalkerRef = portalRef,
                                guideLanguage = e.guideLanguage
                            )
                        } catch (failure: Throwable) {
                            // Conversion used to run after parsing, outside its recoverable failure
                            // handler. Keep that distinction instead of swallowing a build failure.
                            throw ChannelEntryFailure(failure)
                        }
                    }
                }
            }
            parsed.exceptionOrNull()?.let { failure ->
                if (failure is ChannelEntryFailure) throw failure.cause!!
                Log.w(TAG, "Parse ${pl.name} failed", failure)
            }
            if (parsed.isFailure) {
                tail.rollback()
                counter = firstNumber
                continue
            }
            embeddedEpgUrls[pl.id] = parsed.getOrThrow()
            val hideStrays = !pl.isStalker && !pl.isAddon && prefs.currentSettings().hideStrayEntries &&
                isMarkedPlaylist(liveLinks + vodLinks, unmarkedLinks)
            if (hideStrays) counter = tail.removeStrays(counter) { EPISODE_NAME.containsMatchIn(it) }
            val strays = tail.removed
            if (strays > 0) LIVE_REPORT.add("${pl.name}: left out $strays stray entr${if (strays == 1) "y" else "ies"} (episode-named, no live/movie/series link)")
            val lineup = xtreamLineupFile(pl)
            if (lineup != null && lineup.exists()) {
                val curated = try {
                    openMaybeGzip(lineup).reader(Charsets.UTF_8).buffered(64 * 1024).use { reader ->
                        XtreamLineup.apply(reader, out.subList(firstChannel, out.size), pl, multi, firstNumber)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    LIVE_REPORT.add(statusText(R.string.iptv_repository_xtream_lineup_failed, pl.name))
                    null
                }
                if (curated != null) {
                    if (curated.channels.isEmpty()) {
                        val message = statusText(R.string.iptv_repository_xtream_lineup_no_matches, pl.name)
                        LIVE_REPORT.add(message)
                        LiveTvNotice.show(message)
                    } else {
                        tail.rollback()
                        out.addAll(curated.channels)
                        for (channel in curated.channels) usedKeys += channel.key
                        counter = curated.nextNumber
                        LIVE_REPORT.add("M3U lineup for \"${pl.name}\": ${curated.channels.size} matched, ${curated.unmatched} unmatched")
                    }
                }
            }
            val channelCount = out.size - firstChannel
            prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(channelCount = channelCount) else it } }
        }
        loadGroupOrder()
        builtSegments = segments
        if (read < playlists.size) LIVE_REPORT.add("Channel list: read $read playlist(s), kept ${playlists.size - read} unchanged")
        // A playlist switched off while the channels were being read: leave its channels out
        // (it was already taken out of the guide, and this would have put it back).
        val stillOn = prefs.currentPlaylists().filter { it.liveEnabled }.mapTo(HashSet()) { it.id }
        val kept = if (out.all { it.sourceId in stillOn }) out else out.filter { it.sourceId in stillOn }
        _channels.value = kept
        carryOverRenamedChannels(before, kept)
        // Copies converted before their playlist was read again get their saved order back too.
        runCatching { prefs.convertCopiesToPlacements(kept) }
    }

    private suspend fun buildPrograms(settings: LiveTvSettings, targets: List<EpgTarget>, forceRead: Boolean = false) {
        val t0 = System.currentTimeMillis()
        guideSkippedForMemory = false
        BackgroundWork.guideBuilding.value = true
        try { BackgroundWork.heavy { buildProgramsInner(settings, targets, forceRead) } } finally {
            BackgroundWork.guideBuilding.value = false
            // Also when the update stopped early and never got as far as storing the match.
            guideDb.clearUpSoon()
        }
        LIVE_REPORT.add("Guide matched and stored: ${_programs.value.size} channels in ${System.currentTimeMillis() - t0} ms")
        runCatching { if (guideSkippedForMemory) guideLeftOutFile.writeText("") else guideLeftOutFile.delete() }
        if (guideSkippedForMemory) scheduleSkippedGuideRetry()
    }

    /**
     * There while the stored guide lacks one left out for memory. Its fingerprint is the same either
     * way, so after a restart the guide passed for complete and the missing one was never tried again.
     */
    private val guideLeftOutFile get() = File(baseDir, "guide_left_out")

    /** A guide was left out because memory was nearly full (its earlier listings stay in use). */
    @Volatile private var guideSkippedForMemory = false
    private var skippedGuideRetry: kotlinx.coroutines.Job? = null

    /**
     * Tries the left-out guide again a little later, quietly, instead of waiting for the next
     * scheduled update: memory is usually free again once the update that ran short has finished.
     * Waits while something plays and while other heavy work runs; gives up after three tries.
     */
    private fun scheduleSkippedGuideRetry() {
        if (skippedGuideRetry?.isActive == true) return
        skippedGuideRetry = scope.launch(BackgroundWork.quietUpdate) {
            var tries = 0
            while (guideSkippedForMemory && tries++ < 3) {
                delay(2 * 60_000L)
                BackgroundWork.awaitIdle()
                BackgroundWork.awaitNoHeavy()
                mutex.withLock {
                    if (!guideSkippedForMemory) return@withLock
                    LIVE_REPORT.add("Guide: trying the guide left out for memory again (try $tries of 3)")
                    routineRun = true
                    try { buildPrograms(prefs.currentSettings(), collectEpgTargets()) }
                    finally {
                        routineRun = false
                        _status.value = _status.value.copy(loading = false, message = null)
                    }
                }
            }
        }
    }

    /**
     * Matches the guides to the channels and stores the result.
     *
     * Each guide file's listings are kept in the guide database under the guide channel they
     * belong to, and playlist channels only point at a guide channel. So a guide file that hasn't
     * changed since it was last read isn't read again (only the matching is done again, which
     * takes moments), and nothing is copied: before, every update read every guide file from
     * start to finish, stored it, copied it out per playlist channel and deleted the first copy,
     * even when only one playlist or one guide had changed.
     * [forceRead]: read every guide file again for Full EPG Scan or recovery.
     */
    private suspend fun buildProgramsInner(settings: LiveTvSettings, targets: List<EpgTarget>, forceRead: Boolean = false) = withContext(BackgroundWork.cpu()) {
        val automatic = BackgroundWork.isAutomaticUpdate()
        val paceParser = automatic && com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier
        val all = _channels.value
        if (all.isEmpty()) {
            rangeMutex.withLock {
                guideShowing.incrementAndGet()
                rangeBusy.set(0)
                guideRangeCache.clear()
                guideNowNext.clear()
                fullRangeChannels.clear()
                _programs.value = emptyMap()
                storedGuideMode.value = false
            }
            return@withContext
        }
        // Channels no profile shows (hidden, or in a hidden group, in every profile) get no
        // listings: nobody sees them, and big providers' hidden groups made the guide database
        // many times bigger than what's watched. Showing them again reads their listings back.
        val hidden = prefs.currentHiddenEverywhere()
        val skipped = HashSet<String>()
        val shownChannels = all.filter { c -> (!hidden.hides(c.key, c.groupId)).also { shown -> if (!shown) skipped += c.key } }
        // The same guide files that were just refused (see "kept the stored guide" below): reading
        // them again would only be refused again, so the stored guide stays without the work.
        if (!forceRead) readGuideCollapse()?.let { (fp, _) ->
            if (fp == guideFingerprint(settings, targets)) {
                LIVE_REPORT.add("Guide: same guide files as the read that was kept back; stored guide stays")
                return@withContext
            }
        }
        LIVE_REPORT.add(
            "Guide matching: ${shownChannels.size} of ${all.size} channels shown somewhere" +
                " (${shownChannels.count { !it.tvgId.isNullOrBlank() }} with a tvg-id)"
        )
        // Copy spots with a guide picked for that spot alone join the matching as channels
        // of their own, so their listings are stored under the spot's tag. Spots without
        // their own guide read the original's listings and need nothing here.
        val userNow = prefs.userState.first()
        // Built only when a copy spot has a guide of its own (a map of every channel otherwise).
        val byBaseKey by lazy { shownChannels.associateBy { it.key } }
        // Taken from the picks themselves: those are shared by every profile, while the copies
        // are each profile's own, and the stored guide is the same one for all of them.
        val spotChannels = buildList {
            userNow.epgOverrides.keys.forEach { spot ->
                if (ChannelPlacement.isPlacement(spot)) {
                    byBaseKey[ChannelPlacement.baseKeyOf(spot)]?.let { base ->
                        add(base.copy(key = spot, groupId = ChannelPlacement.groupOf(spot) ?: base.groupId))
                    }
                }
            }
        }
        val channels = if (spotChannels.isEmpty()) shownChannels else shownChannels + spotChannels
        // Which playlist the channels come from (so "171,518 channels" can be told apart: one huge
        // playlist, or several), and how full the app's memory is to begin with.
        run {
            val counts = all.groupingBy { it.sourceId }.eachCount()
            LIVE_REPORT.add("Playlists: " + counts.entries.sortedByDescending { it.value }.joinToString { "${it.key.take(12)} ${it.value}" })
            val rt = Runtime.getRuntime()
            LIVE_REPORT.add("Memory before matching: ${(rt.totalMemory() - rt.freeMemory()) / 1048576} of ${rt.maxMemory() / 1048576} MB")
        }
        val now = System.currentTimeMillis()
        val windowStart = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
        val futureMs = settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
        val windowEnd = now + futureMs

        // Hand-picked guides (long-press > Change EPG) win over automatic matching.
        // Only the hand-picked keys are looked up (not a set of every channel's key).
        val overrides = userNow.epgOverrides.let { picked ->
            if (picked.isEmpty()) emptyMap()
            else {
                val present = HashSet<String>()
                channels.forEach { if (it.key in picked) present += it.key }
                // A pick from a guide that was deleted or switched off can't show anything: the
                // channel is matched automatically until that guide is back.
                val guides = targets.mapTo(HashSet()) { it.fileId }
                picked.filter { (key, a) -> key in present && (a.isNone || a.sourceId in guides) }
            }
        }

        val nameMatchers = GuideNameMatchers()
        val byTvgId = HashMap<String, List<LiveChannel>>()
        val byName = HashMap<String, List<LiveChannel>>()
        fun addToIndex(index: MutableMap<String, List<LiveChannel>>, key: String, channel: LiveChannel) {
            // Most IDs and names belong to one channel. Only allocate a growable array for aliases.
            when (val matches = index[key]) {
                null -> index[key] = listOf(channel)
                is ArrayList -> matches.add(channel)
                else -> index[key] = ArrayList<LiveChannel>(matches.size + 1).apply {
                    addAll(matches)
                    add(channel)
                }
            }
        }
        // No guide can use these indexes when this setup has no EPG sources.
        // Add-on lists with guide matching switched off: their channels only get listings that
        // were picked by hand (they have no guide ids, so name matching is all they'd get).
        val noNameMatch = nameMatchOff()
        if (targets.isNotEmpty()) channels.forEach { c ->
            if (c.key in overrides) return@forEach
            // An add-on channel's own id: its list's own guide (when it has one) lists it under that.
            val addonId = if (c.tvgId.isNullOrBlank()) AddonChannels.channelId(c.url) else null
            if (addonId != null) {
                addToIndex(byTvgId, addonId.lowercase(), c)
                // Guide matching off: only the add-on's own guide (by id), no matching by name.
                if (c.sourceId in noNameMatch) return@forEach
                val tvgKey = normalize(c.tvgName ?: "", nameMatchers)
                if (tvgKey.isNotEmpty()) addToIndex(byName, tvgKey, c)
                if (c.name != c.tvgName) normalize(c.name, nameMatchers).takeIf { it.isNotEmpty() && it != tvgKey }
                    ?.let { addToIndex(byName, it, c) }
                return@forEach
            }
            if (c.sourceId in noNameMatch) return@forEach
            c.tvgId?.lowercase()?.let { addToIndex(byTvgId, it, c) }
            // Each channel goes into a name's list once, even when its names read the same.
            val tvgKey = normalize(c.tvgName ?: "", nameMatchers)
            if (tvgKey.isNotEmpty()) addToIndex(byName, tvgKey, c)
            val nameKey = if (c.name == c.tvgName) tvgKey else normalize(c.name, nameMatchers)
            if (nameKey.isNotEmpty() && nameKey != tvgKey) addToIndex(byName, nameKey, c)
            // The tvg-id read as a name ("GloboSP.br" ~ a guide channel called "Globo SP").
            c.tvgId?.let { idName(it, nameMatchers) }?.takeIf { it.length >= 3 && it != tvgKey && it != nameKey }?.let { k ->
                addToIndex(byName, k, c)
            }
        }
        if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
            val rt = Runtime.getRuntime()
            LIVE_REPORT.add("Guide matching: indexed ${byTvgId.size} ids and ${byName.size} names; " +
                "Java heap ${(rt.totalMemory() - rt.freeMemory()) / 1048576} MB")
        }

        // What an earlier run left when it was interrupted (the app closed mid-update) is marked for
        // clearing up; the deleting itself happens in the background, after the guide is on screen.
        guideDb.tidy()

        /**
         * One guide file as far as matching goes: its channel list, what's known about each guide
         * channel kept from it, and which of its guide channels the playlist channels could use.
         */
        class GuideRead(
            val target: EpgTarget,
            val order: Int,
            val entries: List<EpgChannelEntry>,
            val meta: Map<String, EpgDatabase.StagedMeta>,
            val idHits: Map<String, Collection<LiveChannel>>,
            val nameHits: Map<String, Collection<LiveChannel>>,
            val reused: Boolean,
            val matchStamp: String?,
            /** Logos of the guide channels kept after [slim] (the full channel list is let go). */
            val icons: Map<String, String> = emptyMap()
        )
        /**
         * Once a guide's report is written, only what picking between guides needs is kept from
         * it: the counts and logos of the guide channels that matched or were picked by hand. Its
         * whole channel list (tens of thousands of names and logo links on big guides) used to
         * stay in memory while the next guide was read, which left the second guide no room.
         */
        fun slim(read: GuideRead): GuideRead {
            val needed = HashSet<String>((read.idHits.size + read.nameHits.size) * 2 + 16)
            needed += read.idHits.keys
            needed += read.nameHits.keys
            overrides.values.forEach { if (it.sourceId == read.target.fileId) needed += it.xmltvId }
            val icons = HashMap<String, String>()
            read.entries.forEach { e -> if (e.id in needed) e.icon?.takeIf { it.isNotBlank() }?.let { icons[e.id] = it } }
            val meta = HashMap<String, EpgDatabase.StagedMeta>(needed.size * 2)
            needed.forEach { id -> read.meta[id]?.let { meta[id] = it } }
            return GuideRead(read.target, read.order, emptyList(), meta, read.idHits, read.nameHits, read.reused, read.matchStamp, icons)
        }
        val windowStamp = guideWindowStamp(settings)

        // A guide that shrank was taken after being refused twice: the whole match shrinks with it.
        var shrunkAccepted = false

        /** How far through each guide file it is, so a big guide doesn't look frozen. */
        fun showProgress(target: EpgTarget, order: Int, file: File): (Long) -> Unit {
            val fileSize = file.length().coerceAtLeast(1L)
            var shownAt = 0L
            return { bytes ->
                val at = System.currentTimeMillis()
                if (at - shownAt > 750) {
                    shownAt = at
                    setStatus(loading = true, message = readingGuideMessage(target.name, order + 1, targets.size, (bytes * 100 / fileSize).coerceIn(0, 99)))
                }
            }
        }

        /**
         * Stores the listings of guide channels [ids], which weren't stored when [old] was read (only counted, or not wanted then),
         * from the same file: the rest of what's stored from that guide is left as it is. Null when
         * the file has changed since or can't be read through: then all of it has to be read again.
         */
        fun readMissing(old: GuideRead, ids: Set<String>): GuideRead? {
            val target = old.target
            val file = epgFile(target.fileId)
            val stamp = targetStamp(target) + windowStamp
            fun unchanged() = old.matchStamp == "$stamp|${file.lastModified()}"
            if (!unchanged()) return null
            val writer = runCatching { guideDb.startSource(target.fileId, only = ids) }
                .onFailure { Log.w(TAG, "Couldn't start storing ${target.name}", it) }.getOrNull() ?: return null
            setStatus(loading = true, message = readingGuideMessage(target.name, old.order + 1, targets.size))
            val meta = runCatching {
                val parsed = openMaybeGzip(file, showProgress(target, old.order, file)).use { input ->
                    XmltvParser.parse(
                        input, windowStart - target.shiftMs, windowEnd - target.shiftMs,
                        onPrograms = { xid, list -> writer.add(xid, cleanListings(list).shiftedBy(target.shiftMs), { isPlaceholder(it) }) },
                        selectLater = { it.id in ids },
                        selectChannels = { ids }
                    )
                }
                check(parsed.error == null && unchanged()) { "The guide file changed or is broken" }
                writer.finish(stamp, emptyList(), ids, keepFrom = windowStart, isPlaceholder = { isPlaceholder(it) })
            }.onFailure {
                writer.abort()
                Log.w(TAG, "Reading ${target.name}'s missing channels failed", it)
            }.getOrNull() ?: return null
            LIVE_REPORT.add("Guide recovery: read ${ids.size} of ${old.meta.size} channels")
            return GuideRead(target, old.order, emptyList(), old.meta + meta, old.idHits, old.nameHits, old.reused, old.matchStamp, old.icons)
        }

        /**
         * A guide file's listings, in the guide database: used as they are when the file was
         * already read in and nothing it depends on has changed, otherwise read in now. Not a
         * suspending function on purpose: a read is written in one go, on one thread.
         * [force]: read the file even if its stored copy looks up to date.
         */
        fun readGuide(order: Int, target: EpgTarget, force: Boolean, previous: GuideRead? = null, ahead: GuideAhead? = null): GuideRead? {
            val file = epgFile(target.fileId)
            val src = target.fileId
            val stamp = targetStamp(target) + windowStamp
            val pinnedIds = overrides.values.filter { it.sourceId == target.fileId }.mapTo(HashSet()) { it.xmltvId }
            // Keep references to index lists, even when several names match.
            // Legacy files can have only their length in contentStamp.
            val fileVersion = "$stamp|${file.lastModified()}"
            var matchStamp: String? = null
            val idHits = HashMap<String, Collection<LiveChannel>>()
            val nameHits = HashMap<String, Collection<LiveChannel>>()
            val matchedNames = HashSet<String>()
            fun matchEntry(id: String, names: List<String>) {
                byTvgId[id.lowercase()]?.let { addHit(idHits, id, it) }
                // Names match only within the same country: "AT| TV1" isn't Bulgaria's "TV1.bg".
                val theirs = guideCountry(id, nameMatchers)
                matchedNames.clear()
                fun matchName(key: String) {
                    val candidates = byName[key] ?: return
                    if (!matchedNames.add(key)) return
                    val ok = sameCountry(candidates, theirs)
                    if (ok.isNotEmpty()) addHit(nameHits, id, ok)
                }
                names.forEach { matchName(normalize(it, nameMatchers)) }
                matchName(normalize(id, nameMatchers))
                matchName(idName(id, nameMatchers))
            }
            // A guide with no channel list: a guide channel is wanted when a playlist channel could
            // use it (the same id / name test the matching uses) or it's picked by hand.
            fun wantedUnlisted(id: String): Boolean =
                byTvgId.containsKey(id.lowercase()) || byName.containsKey(normalize(id, nameMatchers)) || byName.containsKey(idName(id, nameMatchers)) || id in pinnedIds
            fun done(entries: List<EpgChannelEntry>, meta: Map<String, EpgDatabase.StagedMeta>, reused: Boolean): GuideRead {
                if (idHits.isEmpty() && nameHits.isEmpty()) {
                    // Guide had no <channel> list before programs: match program channel ids directly.
                    meta.keys.forEach { id ->
                        byTvgId[id.lowercase()]?.let { addHit(idHits, id, it) }
                        (byName[normalize(id, nameMatchers)] ?: byName[idName(id, nameMatchers)])?.let { l ->
                            val ok = sameCountry(l, guideCountry(id, nameMatchers))
                            if (ok.isNotEmpty()) addHit(nameHits, id, ok)
                        }
                    }
                }
                return GuideRead(target, order, entries, meta, idHits, nameHits, reused, matchStamp)
            }
            /**
             * The guide channels wanted from a guide whose shows came before any channel list:
             * every channel id it mentions that a playlist channel could use, plus hand-picked ones.
             */
            fun wantedUnlistedFrom(ids: Collection<String>): Set<String> = ids.filterTo(HashSet()) { wantedUnlisted(it) } + pinnedIds
            /**
             * The stored copy's channel list, and the guide channels wanted from it now: worked out
             * exactly the way a read of the file works them out (from the channels it lists before
             * its first show, which also fills in the matches; or by id alone when it lists none).
             */
            fun stored(state: EpgDatabase.SourceState): Pair<List<EpgChannelEntry>, Set<String>>? {
                val list = runCatching { guideDb.sourceChannels(src) }.getOrNull() ?: return null
                val entries = list.map { (id, names, icon) -> EpgChannelEntry(id, names, icon) }
                idHits.clear(); nameHits.clear()
                val wanted = if (state.listed > 0) {
                    for (i in 0 until minOf(entries.size, state.listed)) {
                        val entry = entries[i]
                        matchEntry(entry.id, entry.names)
                    }
                    idHits.keys + nameHits.keys + pinnedIds
                } else {
                    val extra = runCatching { guideDb.sourceExtraIds(src) }.getOrNull() ?: return null
                    wantedUnlistedFrom(entries.map { it.id } + extra)
                }
                return entries to wanted
            }
            /** Reading the file didn't work out: what was stored from it before is kept in use. */
            fun fallBack(): GuideRead? {
                if (previous != null) return previous
                matchStamp = null
                val state = runCatching { guideDb.sourceState(src) }.getOrNull() ?: return null
                val (entries, _) = stored(state) ?: return null
                LIVE_REPORT.add("Guide \"${target.name}\": kept the listings stored from it before")
                return done(entries, state.meta, reused = true)
            }

            if (!file.exists()) {
                LIVE_REPORT.add("Guide \"${target.name}\": no file downloaded yet")
                return fallBack()
            }
            val before = runCatching { guideDb.sourceState(src) }.getOrNull()
            if (!force) {
                val state = before
                if (state != null && state.stamp == stamp) {
                    // The file had more days than were kept, and that was a while ago: reading it
                    // again brings the later days in (the days kept count from when it's read).
                    val old = laterDaysDue(state, futureMs, now)
                    val got = if (old) null else stored(state)
                    if (got != null) {
                        val (entries, wanted) = got
                        val missing = wanted.count { it !in state.meta }
                        if (missing == 0) {
                            LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, used the listings stored before (${state.meta.count { it.value.count > 0 }} guide channels)")
                            if (state.listed > 0) matchStamp = fileVersion
                            return done(entries, state.meta, reused = true)
                        }
                        // Only those are read from the file: what's stored from it stays as it is.
                        if (state.listed > 0) {
                            matchStamp = fileVersion
                            val more = wanted.filterTo(HashSet()) { it !in state.meta }
                            readMissing(done(entries, state.meta, reused = true), more)?.let { filled ->
                                LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, read only the $missing more of its channels needed now")
                                return done(entries, filled.meta, reused = false)
                            }
                            matchStamp = null
                        }
                        LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, but $missing more of its channels are needed now: reading it again")
                    } else if (old) {
                        LIVE_REPORT.add("Guide \"${target.name}\": file unchanged, read again for its later days")
                    }
                    idHits.clear(); nameHits.clear()
                }
            }

            // Memory nearly full (a huge playlist): reading another guide would freeze the
            // app, so it's left for later and the report says so.
            if (order > 0 && previous == null) {
                val rt = Runtime.getRuntime()
                fun used() = rt.totalMemory() - rt.freeMemory()
                if (used() > rt.maxMemory() * 0.85) System.gc()
                if (used() > rt.maxMemory() * 0.85) {
                    LIVE_REPORT.add("Guide \"${target.name}\" skipped: memory nearly full (${used() / 1048576} of ${rt.maxMemory() / 1048576} MB)")
                    guideSkippedForMemory = true
                    // Its listings from before stay in use: nothing to see, so nothing said during
                    // an automatic update. With nothing kept from it, it's always said.
                    val kept = fallBack()
                    setStatus(loading = true, message = statusText(R.string.iptv_repository_status_guide_memory_skipped, target.name), loud = kept == null)
                    return kept
                }
            }
            setStatus(loading = true, message = readingGuideMessage(target.name, order + 1, targets.size))
            val readStart = System.currentTimeMillis()
            // Waited for before the writer opens its transaction, so nothing else waits on it.
            val early = ahead?.takeIf { it.await() }
            if (ahead != null && early == null) LIVE_REPORT.add("Guide \"${target.name}\": reading ahead didn't finish (${ahead.failure ?: "file gone"})")
            if (com.nuvio.tv.BuildConfig.IS_DEBUG_BUILD) {
                LIVE_REPORT.add("Guide \"${target.name}\": starting XMLTV staging")
            }
            val writer = runCatching { guideDb.startSource(src) { !somethingPlaying() } }
                .onFailure { Log.w(TAG, "Couldn't start storing ${target.name}", it) }.getOrNull()
            if (writer == null) { LIVE_REPORT.add("Guide \"${target.name}\": couldn't be stored"); return fallBack() }
            var selected: Set<String>? = null
            val selectedLater = HashSet<String>()
            var listed = 0
            // Guide channels no playlist channel used last time (another guide was the better
            // pick): their shows are only counted, not stored, so they aren't written and deleted
            // again at every update. If one becomes the pick, the file is read once more for it.
            val countOnly: Set<String> =
                if (force || before == null) emptySet()
                else before.meta.filterValues { !it.hasRows && it.count > 0 }.keys - pinnedIds
            var batches = 0
            // With room to spare the file is read on a second thread while its shows are stored
            // here. The matching below then runs on that thread; nothing else touches it until
            // the read is over.
            val overlap = roomForSecondTask()
            val parsed = runCatching {
                GuideOverlap.run(overlap, { store ->
                    // No channel list in this guide: keep only shows for channels the matching
                    // can use (the same id / name test) or picked by hand.
                    val keepUnlisted: (String) -> Boolean = { id -> wantedUnlisted(id) }
                    // A channel listed after the first show is matched as it's read.
                    val selectLater: (XmltvChannel) -> Boolean = { c ->
                        matchEntry(c.id, c.displayNames)
                        listed++
                        (c.id in idHits || c.id in nameHits || c.id in pinnedIds).also { if (it) selectedLater += c.id }
                    }
                    val selectChannels: (Map<String, XmltvChannel>) -> Set<String>? = { xmlChannels ->
                        // Recovery reads the same file with the same playlist indexes. A
                        // changed file or a guide without a channel list must match afresh.
                        if (previous != null && previous.matchStamp == fileVersion && xmlChannels.isNotEmpty() &&
                            xmlChannels.keys.containsAll(previous.idHits.keys) &&
                            xmlChannels.keys.containsAll(previous.nameHits.keys)
                        ) {
                            idHits.putAll(previous.idHits)
                            nameHits.putAll(previous.nameHits)
                            LIVE_REPORT.add("Guide recovery: reused channel matches")
                        } else {
                            xmlChannels.values.forEach { matchEntry(it.id, it.displayNames) }
                        }
                        if (xmlChannels.isEmpty()) null
                        else (idHits.keys + nameHits.keys + pinnedIds).also { selected = it; listed = xmlChannels.size }
                    }
                    // Already read while the guide before it was stored: the same calls, from that.
                    early?.replay(keepUnlisted, store, selectLater, selectChannels)
                        ?: openMaybeGzip(file, showProgress(target, order, file)).use { input ->
                            XmltvParser.parse(
                                // The hours kept, in the file's own times: its shows are moved by the
                                // guide's time shift only after this.
                                input, windowStart - target.shiftMs, windowEnd - target.shiftMs,
                                keepUnlisted = keepUnlisted,
                                // Each channel's shows go to the database as soon as they're read, with
                                // this guide's own time shift applied as they're stored.
                                onPrograms = store,
                                selectLater = selectLater,
                                selectChannels = selectChannels
                            )
                        }
                }, { xid, list ->
                    // The staging writer owns this thread. Yield a short timeslice without
                    // suspending its transaction or delaying playback/visible guide reads.
                    if (paceParser && ++batches % 64 == 0 && !manualQueued.value && BackgroundWork.remoteInputActive()) {
                        Thread.sleep(4)
                    }
                    writer.add(xid, cleanListings(list).shiftedBy(target.shiftMs), { isPlaceholder(it) }, keepRows = xid !in countOnly)
                }, mayReadAhead = { !somethingPlaying() })
            }.onFailure {
                writer.abort()
                Log.w(TAG, "EPG parse ${target.name} failed", it)
                if (isStorageFull(it)) {
                    LIVE_REPORT.add("Guide \"${target.name}\": storage full while storing it (${runCatching { baseDir.usableSpace / 1048576 }.getOrDefault(-1)} MB free); kept the listings from before")
                    LiveTvNotice.show(statusText(R.string.iptv_repository_status_guide_update_failed, target.name, statusText(R.string.iptv_repository_status_storage_full_short)))
                    return fallBack()
                }
                val start = runCatching {
                    openMaybeGzip(file).use { inp -> String(inp.readNBytesCompat(120), Charsets.UTF_8) }
                }.getOrDefault("").replace(Regex("\\s+"), " ").trim()
                LIVE_REPORT.add("Guide \"${target.name}\" couldn't be read (${it.message?.take(140) ?: it.javaClass.simpleName}); ${file.length() / 1024} KB starting \"$start\"")
            }.getOrNull()?.also {
                if (early != null) LIVE_REPORT.add("Guide \"${target.name}\": read ahead")
                LIVE_REPORT.add("Guide \"${target.name}\": " + (if (overlap) "read while storing" else "read and stored in turn") +
                    ": reading ${it.timing.readMs} ms, storing ${it.timing.storeMs} ms, together ${it.timing.totalMs} ms")
            }?.value
                // What was read ahead couldn't be used: the file itself is read, the usual way.
                ?: return if (early != null) readGuide(order, target, force, previous) else fallBack()
            parsed.error?.let { err ->
                LIVE_REPORT.add("Guide \"${target.name}\" is broken at $err. Kept what was read before that.")
            }
            // Finishing replaces the listings stored from this guide, so a copy that lost most of the
            // channels using it (still being filled in at the provider) has to be refused here: the
            // check on the whole match further down comes after the good listings are gone.
            if (before != null && before.meta.values.any { it.hasRows && it.lastStop > now }) {
                val matched = _autoMatches.value
                val users = channels.filter { c ->
                    c.key !in overrides && c.sourceId !in noNameMatch && guideFor(src, c.sourceId) && matched[c.key]?.sourceId == src
                }
                if (users.size >= MIN_GUIDE_FOR_COLLAPSE_CHECK) {
                    val served = HashSet<String>()
                    listOf(idHits, nameHits).forEach { hits ->
                        hits.forEach { (xid, chans) -> if (writer.found(xid) > 0) chans.forEach { served += it.key } }
                    }
                    val left = users.count { c -> c.key in served || matched[c.key]?.let { writer.found(it.xmltvId) > 0 } == true }
                    if (left * 2 >= users.size) clearGuideShrunk(src)
                    else {
                        // Counted once per download, like the check on the whole match.
                        val last = readGuideShrunk(src)
                        val seen = if (last?.first == stamp) last.second else (last?.second ?: 0) + 1
                        writeGuideShrunk(src, stamp, seen)
                        if (seen < GUIDE_COLLAPSE_ACCEPT_AFTER) {
                            writer.abort()
                            LIVE_REPORT.add("Guide \"${target.name}\": the new copy has listings for $left of the ${users.size} channels using it " +
                                "(probably still being filled in; seen $seen time(s)); kept the stored one")
                            return fallBack()
                        }
                        LIVE_REPORT.add("Guide \"${target.name}\": listings for $left of ${users.size} channels in $seen downloads in a row, so the smaller guide is used")
                        shrunkAccepted = true
                    }
                }
            }
            val entries = if (parsed.channels.isNotEmpty()) {
                parsed.channels.values.map { EpgChannelEntry(it.id, it.displayNames, it.icon) }
            } else {
                // No channel list: every channel the shows mention (kept or not), for Change EPG.
                parsed.programChannelIds.map { EpgChannelEntry(it, emptyList(), null) }
            }
            // Every guide channel this read looked for, with or without shows in the days kept: the
            // next update works out the same list from the stored copy, so the file isn't read
            // again just for a guide channel that has nothing.
            val listedIds = entries.mapTo(HashSet()) { it.id }
            val extraIds = if (selected == null) parsed.programChannelIds.filter { it !in listedIds } else emptyList()
            val kept = selected?.let { it + selectedLater } ?: wantedUnlistedFrom(listedIds + extraIds)
            // A guide file broken part-way (cut off, bad characters) is still used for what it has,
            // but not when the listings stored from it before reach further ahead: a short broken
            // copy then replaced a good one, leaving channels with empty guides for days.
            if (parsed.error != null && before != null) {
                val (newCount, newLast) = writer.progress()
                val oldLast = before.meta.values.maxOfOrNull { if (it.hasRows) it.lastStop else 0L } ?: 0L
                val oldCount = before.meta.values.sumOf { if (it.hasRows) it.count.toLong() else 0L }
                if (oldLast > now && oldLast > newLast && newCount < oldCount) {
                    writer.abort()
                    LIVE_REPORT.add("Guide \"${target.name}\": the new copy is broken and has less in it ($newCount listings) than the one stored before ($oldCount); kept the stored one")
                    return fallBack()
                }
            }
            val meta = runCatching { writer.finish(stamp, entries.map { Triple(it.id, it.names, it.icon) }, kept, listed, extraIds, keepFrom = windowStart,
                movedBy = before?.let { target.shiftMs - stampShiftMs(it.stamp) } ?: 0L, isPlaceholder = { isPlaceholder(it) }) }
                .onFailure {
                    writer.abort(); Log.w(TAG, "Couldn't store ${target.name}", it)
                    if (isStorageFull(it)) {
                        LIVE_REPORT.add("Guide \"${target.name}\": storage full while saving it; kept the listings from before")
                        LiveTvNotice.show(statusText(R.string.iptv_repository_status_guide_update_failed, target.name, statusText(R.string.iptv_repository_status_storage_full_short)))
                    }
                }
                .getOrNull() ?: run { LIVE_REPORT.add("Guide \"${target.name}\": couldn't be stored"); return fallBack() }
            LIVE_REPORT.add(
                "Guide \"${target.name}\": read and stored in ${(System.currentTimeMillis() - readStart) / 1000} s " +
                    "(${meta.values.sumOf { if (it.hasRows) it.count else 0 }} listings" +
                    (if (countOnly.isEmpty()) ")" else ", ${meta.values.sumOf { if (it.hasRows) 0 else it.count }} more not needed)")
            )
            if (listed > 0 && parsed.error == null) matchStamp = fileVersion
            return done(entries, meta, reused = false)
        }

        /** Whether guide [target]'s file will be read (rather than its stored listings used). */
        fun needsRead(target: EpgTarget): Boolean {
            if (!epgFile(target.fileId).exists()) return false
            if (forceRead) return true
            val state = runCatching { guideDb.sourceState(target.fileId) }.getOrNull() ?: return true
            return state.stamp != targetStamp(target) + windowStamp || laterDaysDue(state, futureMs, now)
        }
        /**
         * Starts reading [target]'s file while the guide before it is stored, when there's room
         * for that here and on disk. It keeps more channels than the matching may want.
         */
        fun startAhead(target: EpgTarget): GuideAhead? = runCatching {
            val file = epgFile(target.fileId)
            if (!needsRead(target)) return null
            fun skip(why: String): GuideAhead? {
                LIVE_REPORT.add("Guide \"${target.name}\": not read ahead: $why")
                return null
            }
            if (!roomForSecondTask()) return skip(if (somethingPlaying()) "something is playing" else "not enough free memory")
            aheadDir.mkdirs()
            if (aheadDir.usableSpace < AHEAD_FREE_BYTES + file.length() * 10) return skip("too little storage")
            val pinned = overrides.values.filter { it.sourceId == target.fileId }.mapTo(HashSet()) { it.xmltvId }
            // Its own matchers: the ones above are in use on the reading thread.
            val matchers = GuideNameMatchers()
            fun wants(id: String): Boolean =
                byTvgId.containsKey(id.lowercase()) || byName.containsKey(normalize(id, matchers)) || byName.containsKey(idName(id, matchers)) || id in pinned
            GuideAhead.start(
                File(aheadDir, "next-${target.fileId.hashCode()}"), { openMaybeGzip(file) },
                windowStart - target.shiftMs, windowEnd - target.shiftMs,
                keepChannel = { c -> wants(c.id) || c.displayNames.any { byName.containsKey(normalize(it, matchers)) } },
                keepUnlisted = { id -> wants(id) },
                mayContinue = {
                    val rt = Runtime.getRuntime()
                    !somethingPlaying() && rt.totalMemory() - rt.freeMemory() < rt.maxMemory() * 0.85
                },
            )
        }.onFailure {
            LIVE_REPORT.add("Guide \"${target.name}\": not read ahead: couldn't start (${it.javaClass.simpleName})")
        }.getOrNull()

        aheadDir.deleteRecursively()
        val reads = LinkedHashMap<String, GuideRead>()
        val early = HashMap<String, GuideAhead>()
        try {
            for ((order, target) in targets.withIndex()) {
                if (automatic) BackgroundWork.awaitRemoteIdle(manualQueued)
                val mine = early[target.fileId]
                // One guide is read ahead at a time: this one's is finished before the next starts.
                mine?.await()
                targets.getOrNull(order + 1)?.let { next ->
                    if (mine != null || needsRead(target)) startAhead(next)?.let { early[next.fileId] = it }
                }
                val read = readGuide(order, target, force = forceRead, ahead = mine)
                early.remove(target.fileId)?.discard()
                // Old listings normally wait for the next guide's store. Where storage is short that
                // leaves no room to read a guide ahead, so they're removed before going on.
                val coming = targets.drop(order + 1).filter { needsRead(it) }
                if (coming.isNotEmpty() && freeStorage() <
                    SHORT_STORAGE_BYTES + coming.maxOf { epgFile(it.fileId).length() } * 10 + guideDb.fileBytes()
                ) {
                    LIVE_REPORT.add("Guide: storage is short, removing the old listings before going on")
                    runCatching { guideDb.clearUpNow() }
                }
                if (read == null) continue
                reads[target.fileId] = read
                val meta = read.meta
                val entries = read.entries
                setStatus(loading = true, message = matchingGuideMessage(target.name, order + 1, targets.size))
                // How far ahead this guide's listings actually go (the file's own last show), so a
                // guide that stops early can be told apart from the app cutting it short.
                run {
                    val lastStop = meta.values.maxOfOrNull { it.lastStop } ?: 0L
                    // A guide whose listings have all run out: the next download asks for the whole
                    // file (not "only if changed"), in case a cache keeps answering "not changed".
                    if (lastStop in 1 until System.currentTimeMillis()) {
                        val file = epgFile(target.fileId)
                        runCatching { File(file.parentFile, file.name + ".meta").delete() }
                    }
                    if (lastStop > 0) {
                        val fmt = java.text.SimpleDateFormat("EEE d MMM, h:mm a", java.util.Locale.getDefault())
                        val hours = ((lastStop - System.currentTimeMillis()) / HOUR).coerceAtLeast(0)
                        LIVE_REPORT.add(
                            "Guide \"${target.name}\": listings until ${fmt.format(java.util.Date(lastStop))} " +
                                "(about $hours hours ahead; set to ${settings.epgFutureDays} days)"
                        )
                    }
                }
                var count = 0
                read.idHits.keys.forEach { id -> count += meta[id]?.count?.coerceAtLeast(0) ?: 0 }
                read.nameHits.keys.forEach { id -> count += meta[id]?.count?.coerceAtLeast(0) ?: 0 }
                // What this guide matched, and when it's nothing, a few ids from each side, so a
                // "0 programs matched" can be told apart: ids that don't line up, a guide with no
                // listings for these days, or no channels left to match.
                run {
                    val rt = Runtime.getRuntime()
                    LIVE_REPORT.add("  memory after \"${target.name}\": ${(rt.totalMemory() - rt.freeMemory()) / 1048576} of ${rt.maxMemory() / 1048576} MB")
                }
                var mergedNames = 0
                var largestNameMatch = 0
                val matchedChannels = HashSet<String>().also { keys ->
                    read.idHits.values.forEach { l -> l.forEach { keys += it.key } }
                    read.nameHits.values.forEach { matches ->
                        if (matches is MergedHits) mergedNames++
                        largestNameMatch = maxOf(largestNameMatch, matches.size)
                        matches.forEach { keys += it.key }
                    }
                }.size
                LIVE_REPORT.add(
                    "Guide \"${target.name}\": ${entries.size} guide channels, ${meta.count { it.value.count > 0 }} with listings kept; " +
                        "matched ${read.idHits.size} by id, ${read.nameHits.size} by name → $matchedChannels channels, $count listings"
                )
                LIVE_REPORT.add("Guide name matching: $mergedNames merged ids, largest candidate count $largestNameMatch (including overlaps)")
                // Most of the guide left unmatched: a few names from each side, so it's clear why.
                if (count > 0 && entries.size >= 20 && read.idHits.size + read.nameHits.size < entries.size / 5) {
                    val hit = read.idHits.keys + read.nameHits.keys
                    val guideSide = entries.filter { it.id !in hit }.take(4).joinToString { e -> e.id + (e.names.firstOrNull()?.let { " ($it)" } ?: "") }
                    val ourSide = channels.filter { it.tvgId?.isNotBlank() == true }.take(4).joinToString { "${it.tvgId} (${it.name})" }
                    LIVE_REPORT.add("Guide \"${target.name}\" mostly unmatched: guide has [$guideSide], playlist has [$ourSide]")
                }
                if (count == 0) {
                    val guideIds = entries.take(3).joinToString { it.id }
                    val ourIds = channels.mapNotNull { it.tvgId?.takeIf { id -> id.isNotBlank() } }.take(3).joinToString()
                    val totalListings = meta.values.sumOf { it.count }
                    LIVE_REPORT.add(
                        "Guide \"${target.name}\" matched nothing: guide ids like [$guideIds], playlist tvg-ids like [$ourIds], " +
                            "$totalListings listings in the guide between ${settings.epgPastHours} h ago and ${settings.epgFutureDays} days ahead"
                    )
                }
                if (target.sourceId != null) {
                    prefs.updateEpgSources { l -> l.map { if (it.id == target.sourceId) it.copy(programCount = count) else it } }
                }
                reads[target.fileId] = slim(read)
            }
        } finally {
            early.values.forEach { it.discard() }
        }

        // Every guide is looked at; each channel keeps its best candidate:
        //   1. real listings beat placeholder listings ("Programming", "No information", …)
        //   2. a tvg-id match beats a name match
        //   3. then the one that goes further ahead, then the earlier guide in the list
        // so a guide full of placeholders can't hide real listings from another guide.
        data class Candidate(val score: Long, val sourceId: String, val xmltvId: String, val kind: Int = 0, val lastStop: Long = 0L, val stored: Boolean = true)
        /**
         * [storedOnly]: leave out guide channels whose listings aren't stored (only counted).
         *
         * A guide channel whose listings were only counted costs a second read of its whole file,
         * so it's taken only when it's really better than the best stored one: real listings
         * against placeholders, a tvg-id match against a name match, or at least half a day
         * longer by the clock (or the stored one ends within six hours). The half-day lines of [guideRank] move with the time of day, so
         * two guides ending a few hours apart swapped places at about every update, and three
         * guide files were read twice each time.
         */
        fun choose(storedOnly: Boolean = false): HashMap<String, Candidate> {
            val best = HashMap<String, Candidate>()
            val bestStored = HashMap<String, Candidate>()
            for (read in reads.values) {
                fun offer(xmlId: String, chans: Collection<LiveChannel>, idMatch: Boolean) {
                    val m = read.meta[xmlId] ?: return
                    if (m.count <= 0 || (storedOnly && !m.hasRows)) return
                    val real = m.placeholders * 10 < m.count * 8
                    // Higher is better; then more days ahead, then the guide's position.
                    val score = guideRank(real, idMatch, m.lastStop, read.order)
                    val kind = (if (real) 2 else 0) + (if (idMatch) 1 else 0)
                    chans.forEach { c ->
                        if (!guideFor(read.target.fileId, c.sourceId)) return@forEach // switched off for its playlist
                        val cur = best[c.key]
                        if (cur == null || score > cur.score) best[c.key] = Candidate(score, read.target.fileId, xmlId, kind, m.lastStop, m.hasRows)
                        if (m.hasRows) {
                            val kept = bestStored[c.key]
                            if (kept == null || score > kept.score) bestStored[c.key] = Candidate(score, read.target.fileId, xmlId, kind, m.lastStop)
                        }
                    }
                }
                read.idHits.forEach { (xmlId, chans) -> offer(xmlId, chans, idMatch = true) }
                read.nameHits.forEach { (xmlId, chans) -> offer(xmlId, chans, idMatch = false) }
            }
            // A stored guide that's about to run out isn't held on to.
            val soon = System.currentTimeMillis() + 6 * HOUR
            bestStored.forEach { (key, kept) ->
                val pick = best[key] ?: return@forEach
                if (!pick.stored && pick.kind == kept.kind && kept.lastStop > soon && pick.lastStop - kept.lastStop < 12 * HOUR) best[key] = kept
            }
            return best
        }
        var best = choose()
        // A guide channel that's now the pick (or picked by hand) but whose listings weren't kept,
        // because no channel used it last time: its guide file is read once more to get them.
        run {
            val again = LinkedHashMap<String, MutableSet<String>>()
            fun check(src: String, xid: String) {
                val m = reads[src]?.meta?.get(xid) ?: return
                if (!m.hasRows && m.count > 0) again.getOrPut(src) { HashSet() } += xid
            }
            best.values.forEach { check(it.sourceId, it.xmltvId) }
            overrides.values.forEach { if (!it.isNone) check(it.sourceId, it.xmltvId) }
            if (again.isNotEmpty()) {
                best.clear()
                val heap = Runtime.getRuntime()
                fun usedBytes() = heap.totalMemory() - heap.freeMemory()
                again.forEach { (src, ids) ->
                    val old = reads[src] ?: return@forEach
                    LIVE_REPORT.add("Guide \"${old.target.name}\": read again, ${ids.size} channel(s) use listings from it that weren't kept")
                    // This can be the first (or only) guide. Keep the published guide intact
                    // and use the existing bounded retry instead of rebuilding under pressure.
                    if (usedBytes() > heap.maxMemory() * 0.85) System.gc()
                    val startMb = usedBytes() / 1048576
                    if (usedBytes() > heap.maxMemory() * 0.85) {
                        guideSkippedForMemory = true
                        LIVE_REPORT.add("Guide recovery deferred: $startMb MB used")
                        return@withContext
                    }
                    val filled = readMissing(old, ids)
                    if (filled != null) reads[src] = filled
                    else readGuide(old.order, old.target, force = true, previous = old)?.let {
                        if (it !== old) reads[src] = slim(it)
                    }
                    LIVE_REPORT.add("Guide recovery: heap $startMb to ${usedBytes() / 1048576} MB")
                }
                // One that couldn't be read again has nothing to show: the next best guide is used.
                best = choose(storedOnly = true)
            }
        }

        val auto = HashMap<String, EpgAssignment>()
        best.forEach { (key, c) -> auto[key] = EpgAssignment(c.sourceId, c.xmltvId) }
        best.clear()
        // Unassigned in Assign EPG: no guide for these channels, automatic match included.
        val unassigned = overrides.filterValues { it.isNone }.keys
        unassigned.forEach { key -> auto.remove(key) }
        // A re-read must never leave the guide worse off than it was. A provider's guide file
        // that's still being filled in matches almost nothing, and storing that replaced a guide
        // that worked (and the next update read the same half-empty file again). So when this
        // read loses more than half of the channels the stored guide had, it's not stored and the
        // working guide stays. Only channels still in the playlists, matched automatically, from
        // a guide that's still on for them, are counted, so deleting channels or playlists or
        // switching a guide off never trips it. A guide that really did shrink is taken on the
        // third update in a row that finds it the same way.
        run {
            val sourceOf = channels.associate { it.key to it.sourceId }
            val liveFiles = reads.keys
            // Add-on lists with name matching switched off lose their name matches on purpose.
            val nameOff = nameMatchOff()
            val before = _autoMatches.value.count { (key, m) ->
                val src = sourceOf[key]
                src != null && src !in nameOff && key !in overrides && m.sourceId in liveFiles && guideFor(m.sourceId, src)
            }
            val after = auto.keys.count { key -> key !in overrides && sourceOf[key].let { it != null && it !in nameOff } }
            if (!shrunkAccepted && before >= MIN_GUIDE_FOR_COLLAPSE_CHECK && after * 2 < before) {
                // Counted once per new guide download (the fingerprint holds each guide file's
                // stamp), not once per app start that reads the same file again.
                val fp = guideFingerprint(settings, targets)
                val last = readGuideCollapse()
                val seen = if (last?.first == fp) last.second else (last?.second ?: 0) + 1
                if (seen < GUIDE_COLLAPSE_ACCEPT_AFTER) {
                    writeGuideCollapse(fp, seen)
                    LIVE_REPORT.add(
                        "Guide: kept the stored guide — this read matched $after channels against the $before it had " +
                            "(the guide file is probably still being filled in; seen $seen time(s))"
                    )
                    return@withContext
                }
                LIVE_REPORT.add("Guide: matched $after channels against $before in $seen guide downloads in a row, so the smaller guide is used")
            }
            clearGuideCollapse()
        }
        _autoMatches.value = auto
        // Assign EPG's lists: only kept in memory while a picker that shows them is open.
        // (Read back from the stored guide: the guides' full channel lists aren't kept during matching.)
        if (listsWanted) runCatching { sourceListsFromDb(targets) }
            .onFailure { Log.w(TAG, "Couldn't get the guides' channel lists", it) }
            .getOrNull()?.let { if (listsWanted) _epgSources.value = it }
        // Each channel's logo in the guide it's matched to (or assigned), for playlists that
        // prefer the guide's logos, and for channels whose playlist has none.
        val iconsBySource = reads.values.associate { read -> read.target.fileId to read.icons }
        val logos = HashMap<String, String>()
        auto.forEach { (key, a) -> iconsBySource[a.sourceId]?.get(a.xmltvId)?.let { logos[key] = it } }
        overrides.forEach { (key, a) -> iconsBySource[a.sourceId]?.get(a.xmltvId)?.let { logos[key] = it } }
        // Matching is done: its indexes and the guides' read results are let go before the guide
        // is stored and read back.
        val readCount = reads.size
        val reusedCount = reads.values.count { it.reused }
        reads.clear()
        byTvgId.clear()
        byName.clear()
        _epgLogos.value = logos
        saveEpgLogos(logos)
        epgDetailsPending = false
        // The guide shown: each channel pointed at its guide channel (the automatic pick, or the
        // hand-picked one), with the playlist's tvg-shift for it. Nothing is copied.
        val tvgShifts = channels.filter { it.tvgShiftMinutes != 0 }.associate { it.key to it.tvgShiftMinutes * 60_000L }
        if (tvgShifts.isNotEmpty()) LIVE_REPORT.add("Guide: ${tvgShifts.size} channels moved by the playlist's tvg-shift")
        val links = HashMap<String, EpgDatabase.GuideLink>(auto.size + overrides.size)
        // (Every channel key starts with its playlist's id and "|".)
        fun shiftFor(key: String, guideId: String): Long = (tvgShifts[key] ?: 0L) + sharedShift(guideId, key.substringBefore('|'))
        auto.forEach { (key, a) -> links[key] = EpgDatabase.GuideLink(a.sourceId, a.xmltvId, shiftFor(key, a.sourceId)) }
        overrides.forEach { (key, a) -> if (!a.isNone) links[key] = EpgDatabase.GuideLink(a.sourceId, a.xmltvId, shiftFor(key, a.sourceId)) }
        val storeStart = System.currentTimeMillis()
        val stored = runCatching {
            val fp = guideFingerprint(settings, targets)
            guideDb.applyGuide(fp, links, auto, guideParts(settings, targets, fp), targets.map { it.fileId })
        }.onFailure { Log.w(TAG, "Couldn't store the guide", it) }.isSuccess
        LIVE_REPORT.add(
            "Guide: ${links.size} channels pointed at their guide in ${System.currentTimeMillis() - storeStart} ms" +
                " ($reusedCount of $readCount guide files used as stored, ${readCount - reusedCount} read)"
        )
        if (stored) {
            // Rebuilding the persistent guide must not implicitly expand the display cache.
            val at = guideClock()
            val window = if (windowedGuide || PlaybackMemory.compact.value) null else runCatching { guideDb.nowNext(at) }
                .onFailure { Log.w(TAG, "Couldn't read the guide back", it) }.getOrDefault(emptyMap())
            val visibleGuide = readVisibleGuide()
            rangeMutex.withLock {
                // A stored guide still being put on screen from before this update is dropped.
                guideShowing.incrementAndGet()
                rangeBusy.set(0)
                guideRangeCache.clear()
                guideNowNext.clear()
                val defer = window == null || PlaybackMemory.compact.value
                partialGuide.value = defer
                if (!defer) guideNowNext.record(mappedGuideKeys(), window.orEmpty(), at)
                fullRangeChannels.clear()
                replaceGuideBase(if (defer) emptyMap() else window.orEmpty(), visibleGuide)
            }
            lightPrograms = true
            browseRangeJob?.cancel()
            fullRangeJob.getAndSet(null)?.cancel()
            guideInDb = true
            storedGuideMode.value = true
            _guideGeneration.value++
            saveSkipped(skipped)
            if (skipped.isNotEmpty()) LIVE_REPORT.add("Guide: ${skipped.size} hidden channels left out")
            scheduleCompact()
        } else {
            // Not stored: what was on screen before stays until the next update.
            LIVE_REPORT.add("Guide couldn't be stored: the guide stays as it was until the next update")
        }
    }

    /** One matching pass owns these mutable matchers. Android allocates native ICU state for
     * each new Matcher, so allocating one per name can fill the native heap on large guides. */
    internal class GuideNameMatchers {
        private val matchers = HashMap<Regex, java.util.regex.Matcher>()

        fun match(pattern: Regex, input: String): java.util.regex.Matcher =
            matchers.getOrPut(pattern) { pattern.toPattern().matcher("") }.reset(input)
    }

    // Both consumers deduplicate by channel key (a set for reporting, strict best score
    // for assignment). Visiting an overlapping channel twice costs less memory than retaining
    // a LinkedHashSet entry for every channel under every matching XMLTV id.
    internal class MergedHits(first: Collection<LiveChannel>) : AbstractCollection<LiveChannel>() {
        val parts = arrayListOf(first)
        override val size: Int get() = parts.sumOf { it.size }
        override fun iterator(): Iterator<LiveChannel> = parts.asSequence().flatten().iterator()
    }

    // Mixed-country name buckets (e.g. US + UK + CA channels sharing a name) previously
    // copied a new ArrayList per guide id. Keep a lightweight view over the index bucket.
    internal class CountryFilteredHits(
        private val backing: Collection<LiveChannel>,
        private val area: String,
        override val size: Int,
    ) : AbstractCollection<LiveChannel>() {
        fun sameView(other: CountryFilteredHits): Boolean =
            backing === other.backing && area == other.area

        override fun iterator(): Iterator<LiveChannel> =
            backing.asSequence().filter { acceptsCountry(it, area) }.iterator()
    }

    /** The last guide read that was kept back for losing most of its channels: its fingerprint and how many downloads in a row did. */
    private fun readGuideCollapse(): Pair<String, Int>? = runCatching {
        val lines = File(baseDir, GUIDE_COLLAPSE_FILE).takeIf { it.exists() }?.readLines() ?: return null
        lines[0] to lines[1].trim().toInt()
    }.getOrNull()

    private fun writeGuideCollapse(fingerprint: String, count: Int) {
        runCatching { File(baseDir, GUIDE_COLLAPSE_FILE).writeText(fingerprint + "\n" + count) }
    }

    private fun clearGuideCollapse() {
        runCatching { File(baseDir, GUIDE_COLLAPSE_FILE).delete() }
    }

    /** The same for one guide file [src]: the stamp of the copy last refused, and how many downloads in a row were. */
    private fun guideShrunkFile(src: String) = File(baseDir, "$GUIDE_COLLAPSE_FILE-${sha1(src)}")

    private fun readGuideShrunk(src: String): Pair<String, Int>? = runCatching {
        val lines = guideShrunkFile(src).takeIf { it.exists() }?.readLines() ?: return null
        lines[0] to lines[1].trim().toInt()
    }.getOrNull()

    private fun writeGuideShrunk(src: String, stamp: String, count: Int) {
        runCatching { guideShrunkFile(src).writeText(stamp + "\n" + count) }
    }

    private fun clearGuideShrunk(src: String) {
        runCatching { guideShrunkFile(src).delete() }
    }

    /**
     * How good a guide's listings for a channel are, higher is better: real listings over
     * placeholders, then a tvg-id match over a name match, then the one that goes further ahead
     * (in half-days, so a few hours either way don't count), and only then the guide higher in
     * the list. Before, the guide higher in the list won even with a day of listings against
     * another guide's week, so the same provider showed "until Saturday" on one TV and "until
     * Monday" on another depending on the order of their guides.
     */
    private fun guideRank(real: Boolean, idMatch: Boolean, listings: List<EpgProgram>, order: Int): Long =
        guideRank(real, idMatch, listings.maxOfOrNull { it.stopMs } ?: 0L, order)

    private fun guideRank(real: Boolean, idMatch: Boolean, lastStop: Long, order: Int): Long {
        val halfDaysAhead = ((lastStop - System.currentTimeMillis()).coerceAtLeast(0L) / (12 * HOUR)).coerceAtMost(999L)
        return (if (real) 4_000_000L else 0L) + (if (idMatch) 2_000_000L else 0L) + halfDaysAhead * 1_000L - order
    }

    /**
     * Some guides add a long placeholder ("Programming", "No information") that overlaps the real
     * listings for the same time. Keep the real ones wherever they overlap.
     */
    private fun cleanListings(list: List<EpgProgram>): List<EpgProgram> {
        if (list.size < 2) return list
        val real = list.filter { !isPlaceholder(it.title) }
        val kept = if (real.isEmpty() || real.size == list.size) list else {
            // The real shows' time spans, merged into separate stretches, so each placeholder is
            // checked against them with a quick search (every placeholder against every real show
            // took minutes on big guides).
            val spans = ArrayList<LongArray>()
            for (r in real.sortedBy { it.startMs }) {
                val last = spans.lastOrNull()
                if (last != null && r.startMs <= last[1]) { if (r.stopMs > last[1]) last[1] = r.stopMs }
                else spans += longArrayOf(r.startMs, r.stopMs)
            }
            fun overlapsReal(p: EpgProgram): Boolean {
                var lo = 0; var hi = spans.size - 1; var idx = -1
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    if (spans[mid][0] < p.stopMs) { idx = mid; lo = mid + 1 } else hi = mid - 1
                }
                return idx >= 0 && spans[idx][1] > p.startMs
            }
            list.filter { p -> !isPlaceholder(p.title) || !overlapsReal(p) }
        }
        return resolveOverlaps(kept)
    }

    /**
     * Makes sure only one program covers any moment. When a long entry (often a "Programming"
     * filler) runs across later shows, it's cut off where the next show starts. Otherwise the
     * filler, having started earlier, is what counts as "on now" even while a real show is airing.
     */
    private fun resolveOverlaps(list: List<EpgProgram>): List<EpgProgram> {
        val sorted = list.sortedWith(compareBy<EpgProgram>({ it.startMs }, { isPlaceholder(it.title) }, { it.stopMs - it.startMs }))
        val out = ArrayList<EpgProgram>(sorted.size)
        for (p in sorted) {
            val last = out.lastOrNull()
            if (last != null && last.stopMs > p.startMs) {
                if (last.startMs == p.startMs) continue // same start: keep the one sorted first
                out[out.lastIndex] = last.copy(stopMs = p.startMs)
            }
            if (p.stopMs > p.startMs) out += p
        }
        return out
    }

    /** True when (almost) everything in a channel's listings is a placeholder. */
    private fun isPlaceholderListing(list: List<EpgProgram>): Boolean {
        val placeholders = list.count { isPlaceholder(it.title) }
        return placeholders * 10 >= list.size * 8
    }

    // Guides repeat the same few titles a million times: each is checked once.
    private val placeholderCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun isPlaceholder(title: String): Boolean {
        if (placeholderCache.size > 50_000) placeholderCache.clear()
        return placeholderCache.getOrPut(title) { PLACEHOLDER_TITLES.matches(title.trim().lowercase()) }
    }

    /**
     * Assign EPG changes applied straight to the stored guide instead of reading every guide
     * file again (which took as long as a full guide update, just to change one channel):
     *  - Unassign: the channel's listings are simply dropped. Nothing is read.
     *  - A guide channel picked by hand: only that one guide file is read, for just that channel.
     *  - Back to automatic: the guides' channel lists (already in memory, the ones Assign EPG
     *    shows) say which guide channels could match; only the guides that have one are read,
     *    for just those channels, and the best is picked the same way a full update picks.
     * Only if those lists aren't loaded yet does it fall back to reading every guide.
     * [changes]: channel key -> its new assignment (null = back to automatic).
     */
    fun applyEpgChanges(changes: Map<String, EpgAssignment?>) {
        if (changes.isEmpty()) return
        scope.launch {
            withManualLock {
                val quick = runCatching { applyEpgChangesQuick(changes) }
                    .onFailure { Log.w(TAG, "Quick EPG change failed; full re-match", it) }
                    .getOrDefault(false)
                if (!quick) {
                    LIVE_REPORT.add("Assign EPG: guide channel lists not ready, so every guide was read")
                    setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_guide))
                    buildPrograms(prefs.currentSettings(), collectEpgTargets())
                }
                _status.value = LiveTvStatus(loading = false, loadedOnce = true)
            }
        }
    }

    private suspend fun applyEpgChangesQuick(changes: Map<String, EpgAssignment?>): Boolean = withContext(Dispatchers.IO) {
        val settings = prefs.currentSettings()
        val targets = collectEpgTargets()
        val now = System.currentTimeMillis()
        val windowStart = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
        val windowEnd = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
        val assigned = changes.filterValues { it != null && !it.isNone && !it.isAutomatic }.mapValues { it.value!! }

        // Back to automatic: possible matches, from the guides' channel lists.
        data class Cand(val order: Int, val sourceId: String, val xmltvId: String, val idMatch: Boolean)
        val autoBack = changes.filterValues { it == null || it.isAutomatic }.keys
        val cands = HashMap<String, MutableList<Cand>>()
        if (autoBack.isNotEmpty()) {
            val lists = sourceListsFromDb(targets)
            if (lists.isEmpty()) return@withContext false
            // A copied channel is matched like its original, under its own key.
            val copies = changes.filterValues { it?.isAutomatic == true }.keys.groupBy { ChannelPlacement.baseKeyOf(it) }
            val chans = _channels.value.filter { it.key in autoBack } +
                (if (copies.isEmpty()) emptyList() else _channels.value.flatMap { c -> copies[c.key].orEmpty().map { c.copy(key = it) } })
            val noNameMatch = nameMatchOff()
            targets.forEachIndexed { order, t ->
                val list = lists.firstOrNull { it.sourceId == t.fileId } ?: return@forEachIndexed
                chans.forEach { c ->
                    if (!guideFor(t.fileId, c.sourceId)) return@forEach // switched off for its playlist
                    val tvg = (c.tvgId?.takeIf { it.isNotBlank() } ?: AddonChannels.channelId(c.url))?.lowercase()
                    val names = listOfNotNull(c.tvgName, c.name).map { normalize(it) }.filter { it.isNotEmpty() }.toSet()
                    list.channels.forEach { e ->
                        val idMatch = tvg != null && e.id.lowercase() == tvg
                        val nameMatch = !idMatch && names.isNotEmpty() && quickNameMatchAllowed(c, e.id, noNameMatch) &&
                            (e.names + e.id).any { normalize(it) in names }
                        if (idMatch || nameMatch) cands.getOrPut(c.key) { ArrayList() } += Cand(order, t.fileId, e.id, idMatch)
                    }
                }
            }
        }

        // Each guide file read once, for just the channels needed from it.
        val wantedBySource = HashMap<String, MutableSet<String>>()
        assigned.values.forEach { wantedBySource.getOrPut(it.sourceId) { HashSet() } += it.xmltvId }
        cands.values.flatten().forEach { wantedBySource.getOrPut(it.sourceId) { HashSet() } += it.xmltvId }
        val programsBySource = HashMap<String, Map<String, List<EpgProgram>>>()
        val iconsBySource = HashMap<String, Map<String, String>>()
        for ((sourceId, wanted) in wantedBySource) {
            val target = targets.firstOrNull { it.fileId == sourceId } ?: continue
            val file = epgFile(target.fileId)
            if (!file.exists()) continue
            setStatus(loading = true, message = readingGuideMessage(target.name))
            val parsed = openMaybeGzip(file).use { input ->
                XmltvParser.parse(input, windowStart - target.shiftMs, windowEnd - target.shiftMs) { wanted }
            }
            programsBySource[sourceId] = if (target.shiftMs == 0L) parsed.programs
                else parsed.programs.mapValues { (_, l) -> l.shiftedBy(target.shiftMs) }
            iconsBySource[sourceId] = parsed.channels.mapNotNull { (id, ch) -> ch.icon?.takeIf { it.isNotBlank() }?.let { id to it } }.toMap()
        }

        val newPrograms = HashMap<String, List<EpgProgram>>()
        val newIcons = HashMap<String, String>()
        // For the stored guide: which guide channel each changed channel points at now, and those
        // guide channels' shows (in the guide's own times), in case they aren't stored yet.
        val newLinks = HashMap<String, EpgDatabase.GuideLink>()
        val newListings = HashMap<String, List<EpgProgram>>()
        val tvgShiftOf = _channels.value.filter { it.tvgShiftMinutes != 0 }
            .associate { it.key to it.tvgShiftMinutes * 60_000L }
        fun shiftFor(key: String, guideId: String): Long =
            (tvgShiftOf[key] ?: tvgShiftOf[ChannelPlacement.baseKeyOf(key)] ?: 0L) + sharedShift(guideId, key.substringBefore('|'))
        assigned.forEach { (key, a) ->
            val listings = cleanListings(programsBySource[a.sourceId]?.get(a.xmltvId).orEmpty())
            newPrograms[key] = listings.shiftedBy(shiftFor(key, a.sourceId))
            newLinks[key] = EpgDatabase.GuideLink(a.sourceId, a.xmltvId, shiftFor(key, a.sourceId))
            newListings[a.sourceId + "\u0000" + a.xmltvId] = listings
            iconsBySource[a.sourceId]?.get(a.xmltvId)?.let { newIcons[key] = it }
        }
        // Automatic: the same choice a full update makes (real listings first, then a tvg-id
        // match over a name match, then the guide higher in the list).
        val newAuto = HashMap<String, EpgAssignment>()
        cands.forEach { (key, list) ->
            var bestScore = Long.MIN_VALUE
            var best: Pair<Cand, List<EpgProgram>>? = null
            list.forEach { c ->
                val listings = cleanListings(programsBySource[c.sourceId]?.get(c.xmltvId).orEmpty())
                if (listings.isEmpty()) return@forEach
                val score = guideRank(!isPlaceholderListing(listings), c.idMatch, listings, c.order)
                if (score > bestScore) { bestScore = score; best = c to listings }
            }
            best?.let { (c, listings) ->
                newPrograms[key] = listings.shiftedBy(shiftFor(key, c.sourceId))
                newLinks[key] = EpgDatabase.GuideLink(c.sourceId, c.xmltvId, shiftFor(key, c.sourceId))
                newListings[c.sourceId + "\u0000" + c.xmltvId] = listings
                newAuto[key] = EpgAssignment(c.sourceId, c.xmltvId)
                iconsBySource[c.sourceId]?.get(c.xmltvId)?.let { newIcons[key] = it }
            }
        }

        val changed = changes.keys
        // Stored guide first (when the guide is kept in the database), then what's on screen.
        val rereadBase = guideInDb && !windowedGuide && rangeBusy.get() != 0 && !PlaybackMemory.compact.value
        val at = System.currentTimeMillis() - settings.epgOffsetMinutes * 60_000L
        val token = rangeMutex.withLock {
            // No old-assignment cursor may republish rows after this remap or mark them covered.
            val token = guideShowing.incrementAndGet()
            rangeBusy.set(if (rereadBase) token else 0)
            browseRangeJob?.cancel()
            fullRangeJob.getAndSet(null)?.cancel()
            if (guideInDb) {
                val fp = guideFingerprint(settings, targets)
                guideDb.setChannels(fp, changed, newLinks, newListings, { isPlaceholder(it) }, newAuto, guideParts(settings, targets, fp))
            }
            val wanted = if (windowedGuide && partialGuide.value) {
                changed.filter { it in _programs.value || it in guideViewport.keys }
            } else changed.toList()
            val remapped = when {
                !guideInDb -> newPrograms
                PlaybackMemory.compact.value || wanted.isEmpty() -> emptyMap()
                else -> guideDb.nowNext(at, channels = wanted)
            }
            _programs.value = HashMap(_programs.value).apply {
                changed.forEach { remove(it) }
                remapped.forEach { (k, list) ->
                    if (list.isNotEmpty()) put(k, list)
                }
            }
            guideRangeCache.removeAll(changed)
            guideNowNext.removeAll(changed)
            if (guideInDb && !PlaybackMemory.compact.value && wanted.isNotEmpty()) {
                guideNowNext.record(guideDb.mappedChannels(wanted), remapped, at)
            }
            fullRangeChannels.removeAll(changed)
            token
        }
        _autoMatches.value = (_autoMatches.value - changed) + newAuto
        _guideGeneration.value++
        if (rereadBase) scope.launch(BackgroundWork.reads) {
          try {
            // A remap during startup invalidated its unfinished bulk read. Finish populating
            // every channel's now/next, keeping the current guide visible meanwhile.
            val keys = liveGuideKeys()
            val queryAt = guideClock()
            val request = rangeMutex.withLock {
                if (token != guideShowing.get()) return@launch
                guideNowNext.request(keys, queryAt)
            }
            val got = browsingNowNext(queryAt, keys, generation = token) ?: return@launch
            rangeMutex.withLock {
                if (token != guideShowing.get()) return@withLock
                guideNowNext.retainKeys(keys)
                guideNowNext.record(request, got)
                publishGuideBase(guideNowNext.programs())
            }
          } finally {
            if (rangeBusy.compareAndSet(token, 0)) {
                pendingRange?.let { (f, t) -> pendingRange = null; ensureRange(f, t) }
            }
          }
        }
        val logos = HashMap(_epgLogos.value).apply { changed.forEach { remove(it) }; putAll(newIcons) }
        _epgLogos.value = logos
        saveEpgLogos(logos)
        // Keep the "already used" marks in Assign EPG up to date.
        val used = (assigned.values + newAuto.values).groupBy({ it.sourceId }, { it.xmltvId })
        if (used.isNotEmpty()) {
            _epgSources.value = _epgSources.value.map { s ->
                used[s.sourceId]?.let { ids -> s.copy(usedIds = s.usedIds + ids) } ?: s
            }
        }
        LIVE_REPORT.add(
            "Assign EPG: ${changed.size} channel(s) updated, " +
                (if (programsBySource.isEmpty()) "no guide read" else "read ${programsBySource.size} of ${targets.size} guide(s)")
        )
        true
    }

    fun rematchEpg() {
        scope.launch {
            withManualLock {
                setStatus(loading = true, message = statusText(R.string.iptv_repository_status_updating_guide))
                buildPrograms(prefs.currentSettings(), collectEpgTargets())
                _status.value = LiveTvStatus(loading = false, loadedOnce = true)
            }
        }
    }

    // ---------------------------------------------------------------- IO helpers

    private fun playlistFile(id: String) = File(playlistDir, "$id.m3u")

    // A changed URL must never resolve through the previous URL's cached file or HTTP validators.
    private fun xtreamLineupFile(source: PlaylistSource): File? = source.lineupM3uUrl
        ?.takeIf { source.isXtream && it.isNotBlank() }
        ?.let { File(playlistDir, "${source.id}-lineup-${sha1(it)}.m3u") }
    /** An Xtream login's group names in the provider's order (see [PlaylistGroupOrder]). */
    private fun groupOrderFile(id: String) = File(playlistDir, "$id.groups")
    /** Present for an add-on list that brings its own guide (found when the list is read). */
    private fun addonGuideFile(id: String) = File(playlistDir, "$id.addonguide")

    /** The providers' own group order, for the guide's group list. */
    private suspend fun loadGroupOrder() {
        PlaylistGroupOrder.ranks = runCatching {
            val playlists = prefs.currentPlaylists().filter { it.liveEnabled }
            val multi = playlists.size > 1
            val ranks = HashMap<String, Int>()
            for (pl in playlists) {
                // Curated groups follow the order of the channels in their M3U.
                if (xtreamLineupFile(pl)?.isFile == true) continue
                val f = groupOrderFile(pl.id)
                if (!f.exists()) continue
                f.readLines().filter { it.isNotBlank() }.forEachIndexed { i, name ->
                    ranks.putIfAbsent(if (multi) "${pl.id}::$name" else name, i)
                }
            }
            ranks
        }.getOrDefault(emptyMap())
    }
    private fun epgFile(id: String) = File(epgDir, "$id.xml")

    /**
     * Downloads [url] to [target]. Returns false when nothing changed: the server said "not
     * modified" (we send the ETag / Last-Modified from last time), or the new file is identical.
     * Unchanged files skip the re-reading and re-matching that follows a download.
     */
    private suspend fun download(
        url: String,
        target: File,
        userAgent: String,
        progressLabel: ((Context) -> String)? = null,
        /** Ask for the whole file, not "only if changed" (Update now: a cache that wrongly
         *  answers "not changed" otherwise keeps an old guide forever). */
        full: Boolean = false,
        /** Name for the Start-Up Report line saying what came back (guides only). */
        reportAs: String? = null,
        /** M3U links: refuse (with [NotAPlaylistException]) a reply that is clearly not a
         *  channel list, like a video or web page, or a "forbidden" answer, without saving it. */
        checkPlaylist: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        require(url.isNotBlank()) { "No URL set" }
        target.parentFile?.mkdirs()
        val meta = File(target.parentFile, target.name + ".meta")
        val (etag, lastModified) = if (!full && target.exists() && meta.exists()) {
            meta.readLines().let { it.getOrNull(0).orEmpty() to it.getOrNull(1).orEmpty() }
        } else "" to ""
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent.ifBlank { DEFAULT_UA })
            .apply {
                if (etag.isNotBlank()) header("If-None-Match", etag)
                if (lastModified.isNotBlank()) header("If-Modified-Since", lastModified)
            }
            .build()
        (if (reportAs != null) guideHttp else http).newCall(request).execute().use { response ->
            if (response.code == 304 && target.exists()) {
                DownloadContent.touch(target) // checked again after the usual interval
                reportAs?.let { LIVE_REPORT.add("Guide \"$it\": server said not changed since last time; kept the copy we have") }
                return@withContext false
            }
            if (checkPlaylist && (response.code == 403 || response.code == 406)) {
                throw NotAPlaylistException("an error (${httpError(response.code)})")
            }
            if (!response.isSuccessful) throw HttpStatusException(response.code, httpError(response.code))
            val body = response.body ?: error(statusText(R.string.iptv_repository_empty_response))
            val tmp = File(target.parentFile, target.name + ".tmp")
            // With a label: how much has come in so far, so a big download doesn't look frozen.
            val total = body.contentLength().takeIf { it > 0 }
            var downloadedDecoded: String? = null
            // A download cut off part-way (connection lost, storage full) must not leave its
            // half-written file behind: guides are often 50–200 MB. The copy from before stays.
            try {
                body.byteStream().use { raw ->
                    // Saved zipped: guide files (XMLTV) and big playlists shrink to about a tenth,
                    // and plain guides of several hundred MB made the app take up close to 1 GB.
                    // Ones that already arrive zipped (.xml.gz) are kept as they are.
                    val input = BufferedInputStream(raw, 64 * 1024)
                    if (checkPlaylist) notAPlaylist(input)?.let { throw NotAPlaylistException(it) }
                    input.mark(2)
                    val alreadyZipped = input.read() == 0x1f && input.read() == 0x8b
                    input.reset()
                    // Plain responses are already passing through the copy loop: remember
                    // decoded content without unzipping the saved copy again afterward.
                    val decodedDigest = if (alreadyZipped) null else MessageDigest.getInstance("MD5")
                    val fileOut = tmp.outputStream()
                    (if (alreadyZipped) fileOut else fastGzip(fileOut)).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var read = 0L
                        var shownAt = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            decodedDigest?.update(buf, 0, n)
                            read += n
                            if (progressLabel != null) {
                                val now = System.currentTimeMillis()
                                if (now - shownAt > 750) {
                                    shownAt = now
                                    setStatus(loading = true, message = downloadProgressMessage(progressLabel, read, total))
                                }
                            }
                        }
                    }
                    downloadedDecoded = decodedDigest?.let { DownloadContent.fingerprint(it) }
                }
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
            if (tmp.length() == 0L) {
                tmp.delete()
                error(statusText(R.string.iptv_repository_empty_response))
            }
            val comparison = try { DownloadContent.compare(target, tmp, downloadedDecoded) }
            catch (error: Throwable) { tmp.delete(); throw error }
            fun rememberResponse() { runCatching {
                meta.writeText(response.header("ETag").orEmpty() + "\n" + response.header("Last-Modified").orEmpty())
            } }
            val serverDate = response.header("Last-Modified")?.let { " (server's date: $it)" }.orEmpty()
            if (comparison.same) {
                tmp.delete()
                if (comparison.decodedFingerprint != null && DownloadContent.cached(target) == null) {
                    DownloadContent.remember(target, comparison.decodedFingerprint)
                }
                DownloadContent.touch(target)
                rememberResponse()
                reportAs?.let { LIVE_REPORT.add("Guide \"$it\": downloaded ${sizeLabel(target.length())} zipped, same as the copy we had$serverDate") }
                return@withContext false
            }
            reportAs?.let { LIVE_REPORT.add("Guide \"$it\": downloaded, new copy ${sizeLabel(tmp.length())} zipped$serverDate") }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            markChanged(target)
            DownloadContent.remember(target, comparison.decodedFingerprint)
            rememberResponse()
            true
        }
    }

    /** An M3U link answered with something other than channels; [what] says what came back. */
    private class NotAPlaylistException(val what: String) : Exception(what)

    /** The server answered with an error code (same message as before, the code kept for retries). */
    private class HttpStatusException(val code: Int, message: String) : IllegalStateException(message)

    /**
     * Downloads a guide. With no user agent typed in for it (or its playlist): if the server
     * turns the app's default (browser-style) user agent away, as some guide providers do to keep
     * out web scrapers (often with a 404), it's asked again as a media player (VLC), like other
     * IPTV apps. The one that worked is remembered for that guide on this TV.
     */
    private suspend fun downloadGuide(target: EpgTarget, file: File, full: Boolean): Boolean {
        // A guide file sent from a phone: the new file (when one came) becomes this guide's copy.
        if (GuideUploads.isUpload(target.url)) {
            GuideUploads.init(context.filesDir)
            val pending = GuideUploads.pending(GuideUploads.idOf(target.url))
            if (pending != null) {
                file.delete()
                if (!pending.renameTo(file)) { pending.copyTo(file, overwrite = true); pending.delete() }
                markChanged(file)
                LIVE_REPORT.add("Guide \"${target.name}\": the file sent from the phone (${sizeLabel(file.length())} zipped) is in")
                return true
            }
            if (file.exists()) return false
            error(context.getString(R.string.iptv_guide_file_other_device))
        }
        val label: (Context) -> String = { localized -> localized.getString(R.string.iptv_repository_status_downloading_guide_label, target.name) }
        if (!target.autoAgent) return download(target.url, file, target.userAgent, progressLabel = label, full = full, reportAs = target.name)
        val first = target.userAgent.ifBlank { DEFAULT_UA }
        val second = if (first == PLAYER_UA) DEFAULT_UA else PLAYER_UA
        fun nameOf(ua: String) = if (ua == PLAYER_UA) "a media-player user agent (VLC)" else "the app's default user agent"
        val refused = try {
            return download(target.url, file, first, progressLabel = label, full = full, reportAs = target.name)
        } catch (e: HttpStatusException) {
            if (e.code !in GUIDE_AGENT_RETRY_CODES) throw e
            e
        }
        LIVE_REPORT.add("Guide \"${target.name}\": ${nameOf(first)} got HTTP ${refused.code}; trying ${nameOf(second)}")
        val changed = try {
            download(target.url, file, second, progressLabel = label, full = true, reportAs = target.name)
        } catch (e: HttpStatusException) {
            throw HttpStatusException(e.code, httpError(e.code) + ". " + statusText(R.string.iptv_repository_guide_user_agent_hint))
        }
        LIVE_REPORT.add("Guide \"${target.name}\": loaded with ${nameOf(second)}" + if (target.sourceId != null) "; using it for this guide from now on" else "")
        target.sourceId?.let { id ->
            val remember = if (second == DEFAULT_UA) "" else second
            prefs.updateEpgSources { list -> list.map { if (it.id == id) it.copy(fallbackUserAgent = remember) else it } }
        }
        return changed
    }

    /**
     * Downloads an M3U link. With no user agent set for it: if the link answers the app's
     * default (browser-style) user agent with a video, web page or "forbidden" instead of
     * channels, it's asked again as a media player (VLC), like other IPTV apps. The one that
     * worked is remembered for this playlist (and used for its channels and guide), and
     * checked again the same way whenever it stops working.
     */
    private suspend fun downloadM3u(
        pl: PlaylistSource,
        file: File,
        /** Update now / a newly added or edited playlist: ask for the whole file, not "only if
         *  changed". A server or cache that wrongly answers "not changed" otherwise keeps an old
         *  copy of the playlist (groups removed at the provider stay) however often it's updated. */
        full: Boolean = false
    ): Boolean {
        val label: (Context) -> String = { localized -> localized.getString(R.string.iptv_repository_status_downloading_playlist_label, pl.name) }
        val url = pl.resolvedUrl()
        if (pl.userAgent.isNotBlank()) {
            return try {
                download(url, file, pl.userAgent, progressLabel = label, full = full, checkPlaylist = true)
            } catch (e: NotAPlaylistException) {
                error(statusText(R.string.iptv_repository_not_a_playlist, e.what))
            }
        }
        val first = pl.fallbackUserAgent.ifBlank { DEFAULT_UA }
        val second = if (first == DEFAULT_UA) PLAYER_UA else DEFAULT_UA
        fun nameOf(ua: String) = if (ua == DEFAULT_UA) "the app's default user agent" else "a media-player user agent (VLC)"
        val firstProblem = try {
            return download(url, file, first, progressLabel = label, full = full, checkPlaylist = true)
        } catch (e: NotAPlaylistException) {
            e.what
        }
        LIVE_REPORT.add("Playlist \"${pl.name}\": ${nameOf(first)} got $firstProblem, not channels; trying ${nameOf(second)}")
        val changed = try {
            download(url, file, second, progressLabel = label, full = true, checkPlaylist = true)
        } catch (e: NotAPlaylistException) {
            error(statusText(R.string.iptv_repository_not_a_playlist, firstProblem))
        }
        val remember = if (second == DEFAULT_UA) "" else second
        prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(fallbackUserAgent = remember) else it } }
        LIVE_REPORT.add("Playlist \"${pl.name}\": loaded with ${nameOf(second)}; using it for this playlist from now on")
        // Its channels' user agent changed too, so they're rebuilt even if the list is the same.
        return changed || remember != pl.fallbackUserAgent
    }

    /**
     * Looks at the start of a download (left unread) and says what it is when it's clearly not
     * an M3U: a video or other binary file, or a web page. Anything else, including lists
     * without the usual header, is let through as before.
     */
    private fun notAPlaylist(input: BufferedInputStream): String? {
        val peekSize = 16 * 1024
        input.mark(peekSize + 1)
        val raw = ByteArray(peekSize)
        var n = 0
        while (n < peekSize) {
            val r = input.read(raw, n, peekSize - n)
            if (r < 0) break
            n += r
        }
        input.reset()
        if (n == 0) return null // empty: reported as an empty response as before
        var bytes = raw.copyOf(n)
        if (n >= 2 && (bytes[0].toInt() and 0xff) == 0x1f && (bytes[1].toInt() and 0xff) == 0x8b) {
            // Zipped: look at what's inside (as much as unzips from the part we have).
            val out = java.io.ByteArrayOutputStream()
            runCatching {
                java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(bytes)).use { z ->
                    val buf = ByteArray(4096)
                    while (out.size() < peekSize) {
                        val r = z.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                    }
                }
            }
            bytes = out.toByteArray()
            if (bytes.isEmpty()) return null
        }
        val text = String(bytes, Charsets.UTF_8)
        if (text.contains("#EXTM3U", ignoreCase = true) || text.contains("#EXTINF", ignoreCase = true)) return null
        val binary = bytes.take(1024).any { val c = it.toInt() and 0xff; c == 0 || c < 0x09 }
        if (binary) return statusText(R.string.iptv_repository_not_a_playlist_video)
        if (text.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("<")) return statusText(R.string.iptv_repository_not_a_playlist_web_page)
        return null
    }

    /**
     * When a downloaded file last really changed. The saved channel list and guide are checked
     * against this, not the file's date: the date is also bumped every time an update finds
     * nothing new, which used to make every restart re-read all playlists and guides.
     */
    private fun stampFile(f: File) = File(f.parentFile, f.name + ".stamp")

    private fun contentStamp(f: File): String =
        runCatching { stampFile(f).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: "${f.length()}"

    private fun markChanged(f: File) {
        runCatching {
            val previous = stampFile(f).takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: 0L
            stampFile(f).writeText(maxOf(System.currentTimeMillis(), previous + 1).toString())
        }
    }

    /**
     * Same content once unzipped. A saved copy is zipped to save space after each update, so a
     * fresh plain download never matched it byte for byte: a playlist that hadn't changed at all
     * was reported as "new content" at every start, redoing every guide and the Sports search.
     */
    private fun sameDecoded(a: File, b: File): Boolean = runCatching {
        fun digest(f: File): ByteArray {
            val md = java.security.MessageDigest.getInstance("MD5")
            openMaybeGzip(f).use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest()
        }
        digest(a).contentEquals(digest(b))
    }.getOrDefault(false)

    // ---------------------------------------------------------------- Xtream Codes API

    /**
     * Loads an Xtream login through the Xtream API (player_api.php), the way TiviMate does:
     * account check, categories, then live streams, written out as an M3U file so the rest of
     * Live TV treats it like any playlist. Much lighter for the provider than the one-shot
     * get.php playlist, which many panels time out on (HTTP 502) or switch off. Falls back to
     * get.php if the API isn't available.
     */
    private suspend fun ensureCurrentStalker(source: PlaylistSource) {
        stalker.assertCurrent(source)
    }

    private fun decodeStalkerEntry(value: String): com.nuvio.stalker.StalkerStreamRef? {
        if (!value.startsWith("stalker-ref:")) return null
        return runCatching { com.nuvio.stalker.StalkerStreamRef.decode(String(android.util.Base64.decode(
            value.removePrefix("stalker-ref:"), android.util.Base64.NO_WRAP), Charsets.UTF_8)) }.getOrNull()
    }

    /** A complete catalogue is obtained before replacing the last usable private cache. */
    private suspend fun downloadStalker(pl: PlaylistSource, file: File) {
        val client = stalker.client(pl)
        val groups = client.liveGroups().associate { it.id to it.name }
        val channels = client.liveChannels()
        val identity = com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        fun attr(value: String) = value.replace('"', '\'').replace('\n', ' ').replace('\r', ' ')
        try {
            java.util.zip.GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { out ->
                out.appendLine("#EXTM3U")
                out.appendLine("#NUVIO-STALKER-CONFIG:" + identity)
                for (c in channels) {
                    val group = groups[c.groupId] ?: statusText(R.string.iptv_repository_uncategorized)
                    val encodedGroup = "stalker-group:" + android.util.Base64.encodeToString(group.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                    val encoded = android.util.Base64.encodeToString(c.stream.copy(sourceIdentity = identity).encode().toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                    out.append("#EXTINF:-1 tvg-id=\"").append(attr(c.id)).append("\" tvg-name=\"").append(attr(c.name))
                        .append("\" tvg-logo=\"").append(attr(c.logo.orEmpty())).append("\" group-title=\"")
                        .append(encodedGroup).append('"')
                    c.number?.toIntOrNull()?.takeIf { it > 0 }?.let { out.append(" tvg-chno=\"").append(it.toString()).append('"') }
                    if (c.archiveEnabled) out.append(" catchup=\"stalker\" catchup-days=\"").append(c.archiveDays.coerceAtLeast(1).toString()).append('"')
                    out.append(',').append(c.name.replace('\n', ' ').replace('\r', ' ')).append('\n').append("stalker-ref:").append(encoded).append('\n')
                }
            }
            prefs.withCurrentPlaylist(pl) {
                if (!tmp.renameTo(file)) throw java.io.IOException("Could not save the Stalker channel cache.")
                groupOrderFile(pl.id).writeText(groups.values.joinToString("\n") { it.replace('\n', ' ').replace('\r', ' ') })
            }
        } finally { tmp.delete() }
    }

    /** Feed portal guide data through the same storage, assignment and time-shift pipeline as XMLTV. */
    private suspend fun downloadStalkerGuide(pl: PlaylistSource, file: File, settings: LiveTvSettings): Boolean {
        val client = stalker.client(pl)
        val identity = com.nuvio.tv.livetv.stalker.StalkerGateway.identity(pl)
        val channels = _channels.value.filter { it.sourceId == pl.id && it.stalkerRef != null }
        if (channels.isEmpty()) return false
        val ids = channels.mapTo(HashSet()) { it.stalkerRef!!.providerId }
        val now = System.currentTimeMillis()
        val from = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
        val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24L * HOUR
        // A portal added as the first source: no guide has made the folder yet.
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        val time = java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val stampDate = java.util.Date(0L)
        fun timestamp(ms: Long): String { stampDate.time = ms; return time.format(stampDate) }
        try {
            java.util.zip.GZIPOutputStream(tmp.outputStream()).use { output ->
                val xml = android.util.Xml.newSerializer().apply { setOutput(output, "UTF-8") }
                fun text(tag: String, value: String?) { if (!value.isNullOrBlank()) { xml.startTag(null, tag); xml.text(value); xml.endTag(null, tag) } }
                xml.startDocument("UTF-8", true); xml.startTag(null, "tv")
                for (channel in channels) {
                    xml.startTag(null, "channel"); xml.attribute(null, "id", channel.stalkerRef!!.providerId)
                    text("display-name", channel.name); xml.endTag(null, "channel")
                }
                val populated = client.streamUsableGuide(settings.epgPastHours, settings.epgFutureDays,
                    accept = { p -> p.channelId in ids && p.stopMillis > from && p.startMillis < to &&
                        p.title.isNotBlank() && !(p.description.isNullOrBlank() && isPlaceholderTitle(p.title)) },
                    report = { LIVE_REPORT.add(it) }
                ) { p ->
                    xml.startTag(null, "programme"); xml.attribute(null, "channel", p.channelId)
                    xml.attribute(null, "start", timestamp(p.startMillis))
                    xml.attribute(null, "stop", timestamp(p.stopMillis))
                    p.archiveProgramId?.let { programmeId ->
                        xml.attribute(null, "stalker-id", programmeId)
                        xml.attribute(null, "stalker-source", identity)
                    }
                    text("title", p.title); text("desc", p.description); text("category", p.category)
                    xml.endTag(null, "programme")
                }
                if (!populated) {
                    LIVE_REPORT.add("Stalker guide: no usable listings. " +
                        if (file.exists()) "Kept the saved guide." else "No saved guide yet.")
                    return false
                }
                xml.endTag(null, "tv"); xml.endDocument(); xml.flush()
            }
            ensureCurrentStalker(pl)
            val unchanged = file.exists() && sameDecoded(file, tmp)
            return prefs.withCurrentPlaylist(pl) {
                if (unchanged) { file.setLastModified(System.currentTimeMillis()); false }
                else {
                    if (!tmp.renameTo(file)) throw java.io.IOException("Could not save the Stalker guide cache.")
                    markChanged(file)
                    true
                }
            }
        } finally { tmp.delete() }
    }

    internal suspend fun downloadXtream(pl: PlaylistSource, target: File) = withContext(Dispatchers.IO) {
        require(pl.xtreamBase().isNotBlank()) { "No server set" }
        require(pl.xtreamUsername.isNotBlank() && pl.xtreamPassword.isNotBlank()) { "Username and password are required" }
        val api = pl.xtreamApiUrl()
        var categoriesFailed = false
        val apiResult = runCatching {
            // 1. Account
            val info = JSONObject(getText(api, pl.userAgent))
            // Which stream formats this account may use (some panels turn off .ts and only
            // allow .m3u8; asking for .ts then fails on every channel with "bad http status").
            allowedFormats = info.optJSONObject("user_info")?.optJSONArray("allowed_output_formats")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it).lowercase() }.toSet()
            } ?: emptySet()
            // Catch-up links are in the server's local time. When the server's time zone differs
            // from the TV's (say the server runs on UTC and the TV is in London in summer),
            // every replay started an hour off. Remember the server's zone for catch-up.
            // A server that names no time zone: worked out from its clock instead.
            ZoneFinder.fromServerInfo(info.optJSONObject("server_info"))?.let { (tz, _) ->
                if (tz != pl.serverTimezone) {
                    prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(serverTimezone = tz) else it } }
                }
                zoneCheckedAt[pl.id] = System.currentTimeMillis()
            }
            info.optJSONObject("user_info")?.let { ui ->
                accountOf(ui)?.let { saveAccount(pl, it) }
                noteDispatcharr(pl, ui)
                if (ui.optString("auth") == "0") throw XtreamLoginError(statusText(R.string.iptv_repository_xtream_login_failed))
                val status = ui.optString("status")
                if (status.isNotBlank() && !status.equals("Active", ignoreCase = true)) {
                    throw XtreamLoginError(statusText(R.string.iptv_repository_xtream_account_status, status))
                }
                ui.optString("exp_date").toLongOrNull()?.let { exp ->
                    if (exp > 0 && exp * 1000 < System.currentTimeMillis()) {
                        val date = java.text.DateFormat.getDateInstance().format(java.util.Date(exp * 1000))
                        throw XtreamLoginError(statusText(R.string.iptv_repository_xtream_account_expired, date))
                    }
                }
            } ?: if (info.has("user_info")) Unit else error(statusText(R.string.iptv_repository_not_xtream_response))

            // 2. Categories (in the provider's order, kept for the guide's group list). Hidden and
            // locked groups are known by name, so a failed request must not pass for "no categories".
            val (categories, categoryOrder) = try {
                readXtreamCategories { getText("$api&action=get_live_categories", pl.userAgent) }
            } catch (e: Exception) {
                categoriesFailed = true
                throw e
            }
            if (categoryOrder.isNotEmpty()) runCatching {
                groupOrderFile(pl.id).writeText(categoryOrder.joinToString("\n") { it.replace("\n", " ").replace("\"", "'").trim() })
            }

            // 3. Live streams, streamed straight into an M3U file
            writeXtreamPlaylist(pl, "$api&action=get_live_streams", categories, target)
        }
        val error = apiResult.exceptionOrNull() ?: return@withContext
        if (error is XtreamLoginError) throw error
        // A refused category request alone doesn't mean the login is refused.
        if (!categoriesFailed && error is HttpStatusException && (error.code == 401 || error.code == 403)) throw error
        Log.w(TAG, "Xtream API failed for ${pl.name}, trying get.php: ${error.message}")
        // Fallback: the classic one-shot playlist. If that fails too, report the API error.
        runCatching { download(pl.resolvedUrl(), target, pl.userAgent, checkPlaylist = true) }
            .onFailure {
                // With no saved list to protect, channels without their categories beat none.
                if (categoriesFailed && target.length() == 0L) {
                    writeXtreamPlaylist(pl, "$api&action=get_live_streams", emptyMap(), target)
                } else throw IllegalStateException(error.message ?: it.message)
            }
    }

    private class XtreamLoginError(message: String) : Exception(message)

    /** Stream formats the provider allows for the account being loaded (from user_info). */
    @Volatile private var allowedFormats: Set<String> = emptySet()

    private fun xtreamExtension(pl: PlaylistSource): String = when (pl.streamFormat) {
        "ts" -> "ts"
        "m3u8" -> "m3u8"
        // Auto: .ts unless the provider only allows HLS.
        else -> if (allowedFormats.isNotEmpty() && "ts" !in allowedFormats && "m3u8" in allowedFormats) "m3u8" else "ts"
    }

    /**
     * An add-on's channel list, saved like any playlist (zipped M3U). Its channels' links are
     * placeholders the add-on is asked about when a channel is tuned (see [AddonChannels]).
     * Written to a side file first, so a list cut off half-way leaves the saved one as it was.
     */
    /**
     * An add-on list's own guide (Stremio's native EPG), saved as a guide file like any other, so
     * storing, matching, Assign EPG and time shifts all work the same. Its channels are matched to
     * it by their add-on id. Days from the guide's past hours to its days ahead are asked for.
     */
    private suspend fun downloadAddonGuide(pl: PlaylistSource, file: File, settings: LiveTvSettings): Boolean {
        val now = System.currentTimeMillis()
        val from = now - settings.epgPastHours.coerceAtLeast(1) * HOUR
        val to = now + settings.epgFutureDays.coerceAtLeast(1) * 24 * HOUR
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            try {
                tmp.outputStream().use { AddonChannels.writeGuide(pl, from, to, it) }
            } catch (e: AddonChannels.AddonLinkException) {
                val moved = addonListMoved(pl) ?: throw e
                tmp.outputStream().use { AddonChannels.writeGuide(moved, from, to, it) }
            }
            val unchanged = file.exists() && sameDecoded(file, tmp)
            if (unchanged) { file.setLastModified(System.currentTimeMillis()); return false }
            if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true) }
            markChanged(file)
            return true
        } finally { tmp.delete() }
    }

    /**
     * An add-on list whose add-on changed (reinstalled with a new address, or the list's id
     * renamed): looked for in the saved add-on and the installed ones, and saved where it was
     * found, so the next updates (and other TVs through sync) use it. The playlist stays the same,
     * so its favorites, hidden groups and picked guides are kept. Null when it wasn't found.
     */
    private suspend fun addonListMoved(pl: PlaylistSource): PlaylistSource? {
        val installed = runCatching {
            dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, AddonListEntryPoint::class.java)
                .addonRepository().getInstalledAddons().first()
        }.getOrDefault(emptyList())
        val moved = runCatching { AddonChannels.relocate(pl, installed) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrNull() ?: return null
        val updated = pl.copy(url = moved.url, addonType = moved.type, addonCatalog = moved.catalog)
        prefs.updatePlaylists { list ->
            list.map { if (it.id == pl.id) it.copy(url = moved.url, addonType = moved.type, addonCatalog = moved.catalog) else it }
        }
        LIVE_REPORT.add("Add-on list \"${pl.name}\": the add-on changed; found the list again" +
            (if (moved.url != pl.url) " at the installed add-on's new address" else "") +
            (if (moved.catalog != pl.addonCatalog) " under its new id \"${moved.catalog}\"" else "") + " and saved it")
        return updated
    }

    private suspend fun downloadAddonList(pl: PlaylistSource, target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            val result = try {
                fastGzip(tmp.outputStream()).bufferedWriter().use { out -> AddonChannels.download(pl, out) }
            } catch (e: AddonChannels.AddonLinkException) {
                // The add-on changed (new address or list id): found again and saved, then read from there.
                val moved = addonListMoved(pl) ?: throw e
                fastGzip(tmp.outputStream()).bufferedWriter().use { out -> AddonChannels.download(moved, out) }
            }
            val order = result.order
            // Lists that bring their own guide (Stremio's native EPG) get it as their built-in guide.
            runCatching { if (result.guide) addonGuideFile(pl.id).writeText("1") else addonGuideFile(pl.id).delete() }
            if (order.isNotEmpty()) runCatching {
                groupOrderFile(pl.id).writeText(order.joinToString("\n") { it.replace('\n', ' ').replace('\r', ' ') })
            }
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    private fun writeXtreamPlaylist(pl: PlaylistSource, url: String, categories: Map<String, String>, target: File) {
        val ext = xtreamExtension(pl)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        val base = pl.xtreamBase()
        val user = java.net.URLEncoder.encode(pl.xtreamUsername.trim(), "UTF-8")
        val pass = java.net.URLEncoder.encode(pl.xtreamPassword.trim(), "UTF-8")
        var count = 0
        val request = Request.Builder().url(url).header("User-Agent", pl.userAgent.ifBlank { DEFAULT_UA }).build()
        // An import cut off part-way leaves nothing half-written behind (the saved list stays).
        try {
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw HttpStatusException(response.code, httpError(response.code))
                val body = response.body ?: error(statusText(R.string.iptv_repository_empty_response))
                // Written zipped straight away (like downloads), instead of saved plain and zipped
                // again afterwards, which read and wrote the whole list a second time.
                fastGzip(tmp.outputStream()).bufferedWriter().use { out ->
                    out.write("#EXTM3U\n")
                    android.util.JsonReader(body.charStream()).use { reader ->
                        // Most panels send a list; some send the channels keyed by number instead
                        // ({"0": {...}, "1": {...}}), which failed with "Expected BEGIN_ARRAY but was
                        // BEGIN_OBJECT". Both are read.
                        val keyed = reader.peek() == android.util.JsonToken.BEGIN_OBJECT
                        if (keyed) reader.beginObject() else reader.beginArray()
                        while (reader.hasNext()) {
                            if (keyed) {
                                reader.nextName()
                                if (reader.peek() != android.util.JsonToken.BEGIN_OBJECT) { reader.skipValue(); continue }
                            }
                            val f = HashMap<String, String>()
                            reader.beginObject()
                            while (reader.hasNext()) {
                                val name = reader.nextName()
                                when (reader.peek()) {
                                    android.util.JsonToken.STRING -> f[name] = reader.nextString()
                                    android.util.JsonToken.NUMBER -> f[name] = reader.nextString()
                                    android.util.JsonToken.BOOLEAN -> f[name] = reader.nextBoolean().toString()
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            val streamId = f["stream_id"]
                            if (streamId.isNullOrBlank()) continue
                            val title = (f["name"] ?: statusText(R.string.iptv_repository_unnamed_channel, streamId)).replace("\n", " ").trim()
                            val attrs = buildString {
                                fun attr(k: String, v: String?) {
                                    if (!v.isNullOrBlank()) append(" $k=\"${v.replace("\"", "'")}\"")
                                }
                                attr("tvg-id", f["epg_channel_id"])
                                attr("tvg-name", title)
                                attr("tvg-logo", f["stream_icon"])
                                attr("group-title", categories[f["category_id"]] ?: statusText(R.string.iptv_repository_uncategorized))
                                attr("tvg-chno", f["num"])
                                attr("tvg-language", sequenceOf("audio_language", "tvg_language", "language")
                                    .mapNotNull(f::get).firstOrNull { it.isNotBlank() }
                                    ?.take(256)?.replace('\n', ' ')?.replace('\r', ' '))
                                if (f["tv_archive"] == "1") {
                                    attr("catchup", "xc")
                                    attr("catchup-days", f["tv_archive_duration"]?.takeIf { it != "0" } ?: "1")
                                }
                            }
                            out.write("#EXTINF:-1$attrs,$title\n")
                            out.write("$base/live/$user/$pass/$streamId.$ext\n")
                            count++
                            if (count % 500 == 0) setStatus(loading = true, message = statusText(R.string.iptv_repository_status_loading_channels, pl.name, count))
                        }
                        if (keyed) reader.endObject() else reader.endArray()
                    }
                }
            }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        if (count == 0) {
            tmp.delete()
            error(statusText(R.string.iptv_repository_no_live_channels))
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * The server's time zone for catch-up, for playlists that don't know it yet. Tried in turn:
     * the zone the server reports (player_api.php), the gap between the server's clock and the
     * real time (same answer, for servers that don't name a zone), and the time zone written in
     * the provider's own guide (xmltv.php on the same server). The first answer is saved with
     * the playlist, so later replays don't ask again.
     *
     * The lookup runs on its own, so a caller that stops waiting (slow server) doesn't stop it:
     * the zone is still saved when the answer comes. A lookup that failed is tried again after
     * [ZONE_RETRY_MS].
     */
    suspend fun learnServerZone(channel: LiveChannel): String? {
        val pl = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId } ?: return null
        pl.serverTimezone.takeIf { it.isNotBlank() }?.let { return it }
        val failed = zoneFailedAt[pl.id]
        if (failed != null && System.currentTimeMillis() - failed < ZONE_RETRY_MS) return null
        return startZoneLookup(pl, channel.url).await()
    }

    /**
     * A time zone worked out from the server's clock or guide is a fixed offset, which goes wrong
     * when the clocks change: looked up again in the background, at most every [ZONE_RECHECK_MS].
     * Zones the server names (Europe/Amsterdam) follow the clock changes themselves; Xtream
     * logins re-read theirs on every playlist update anyway.
     */
    fun recheckServerZone(channel: LiveChannel) {
        scope.launch {
            val pl = prefs.currentPlaylists().firstOrNull { it.id == channel.sourceId } ?: return@launch
            if (!ZoneFinder.isWorkedOut(pl.serverTimezone)) return@launch
            val now = System.currentTimeMillis()
            val last = zoneCheckedAt.putIfAbsent(pl.id, now) ?: return@launch // first replay this session: just found or loaded
            if (now - last < ZONE_RECHECK_MS) return@launch
            zoneCheckedAt[pl.id] = now
            startZoneLookup(pl, channel.url)
        }
    }

    private fun startZoneLookup(pl: PlaylistSource, channelUrl: String): kotlinx.coroutines.Deferred<String?> =
        synchronized(zoneLookups) {
            zoneLookups[pl.id] ?: scope.async {
                try {
                    lookupServerZone(pl, channelUrl)
                } finally {
                    synchronized(zoneLookups) { zoneLookups.remove(pl.id) }
                }
            }.also { zoneLookups[pl.id] = it }
        }

    private suspend fun lookupServerZone(pl: PlaylistSource, channelUrl: String): String? {
        // Where to ask: an Xtream login's own server; for an M3U, the server its channel links point to.
        val (host, user, pass) = if (pl.isXtream) {
            Triple(pl.xtreamBase(), pl.xtreamUsername.trim(), pl.xtreamPassword.trim())
        } else {
            val m = Regex("""^(https?://[^?#\s]+?)/(?:live/)?([^/]+)/([^/]+)/(\d+)(\.[a-z0-9]+)?(\?.*)?$""", RegexOption.IGNORE_CASE)
                .find(channelUrl) ?: return null
            Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        }
        val ua = pl.effectiveUserAgent.ifBlank { DEFAULT_UA }
        val login = "username=" + java.net.URLEncoder.encode(user, "UTF-8") + "&password=" + java.net.URLEncoder.encode(pass, "UTF-8")
        val notes = ArrayList<String>()
        // 1 and 2: the server's account info (its time zone, else its clock).
        var found: Pair<String, String>? = runCatching {
            val info = JSONObject(getText("$host/player_api.php?$login", ua)).optJSONObject("server_info")
            ZoneFinder.fromServerInfo(info).also {
                if (it == null) notes += if (info == null) "server: no server details in its reply" else "server: names no time zone or clock"
            }
        }.getOrElse { notes += "server: " + zoneError(it); null }
        // 3: the provider's own guide, on the same server.
        if (found == null) {
            found = runCatching {
                ZoneFinder.fromGuide(firstBytes("$host/xmltv.php?$login", ua, GUIDE_PROBE_BYTES)).also {
                    if (it == null) notes += "guide: no times in the first part of it"
                }
            }.getOrElse { notes += "guide: " + zoneError(it); null }
        }
        // 4: a guide already downloaded for this provider (its file is on this box, so the server
        // can't refuse it): one on the provider's own site, an Xtream panel guide, or one named
        // after the playlist. Other guides (third-party sites) are written in their own zone.
        if (found == null) {
            found = runCatching { zoneFromAddedGuides(pl, listOf(host, pl.url, channelUrl)) }.getOrNull()
            if (found == null) notes += "added guides: none from this provider with a time zone in it"
        }
        if (found != null) {
            val (tz, how) = found
            LIVE_REPORT.add("Server time zone for \"${pl.name}\": $tz ($how)")
            zoneFailedAt.remove(pl.id)
            zoneCheckedAt[pl.id] = System.currentTimeMillis()
            prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(serverTimezone = tz) else it } }
            return tz
        }
        LIVE_REPORT.add("Server time zone for \"${pl.name}\": unknown (${notes.joinToString("; ")})")
        zoneFailedAt[pl.id] = System.currentTimeMillis()
        return null
    }

    /** Step 4 of [lookupServerZone]: the time zone written in a guide of this provider's already on this box. */
    private suspend fun zoneFromAddedGuides(pl: PlaylistSource, links: List<String>): Pair<String, String>? {
        fun site(link: String): String? = runCatching {
            java.net.URI(link.trim()).host?.lowercase()?.split('.')?.filter { it.isNotEmpty() }?.takeLast(2)?.joinToString(".")
        }.getOrNull()?.takeIf { it.contains('.') }
        val sites = links.mapNotNull { site(it) }.toSet()
        val name = normalize(pl.name)
        val guides = prefs.currentEpgSources().filter { it.enabled && it.url.isNotBlank() }.filter { g ->
            site(g.url) in sites || g.url.contains("xmltv.php", ignoreCase = true) ||
                (name.length >= 3 && normalize(g.name).contains(name))
        }
        for (g in guides) {
            val file = epgFile(g.id)
            if (!file.isFile) continue
            val text = withContext(Dispatchers.IO) {
                openMaybeGzip(file).use { String(it.readNBytesCompat(GUIDE_PROBE_BYTES), Charsets.UTF_8) }
            }
            ZoneFinder.fromGuide(text)?.let { (tz, _) -> return tz to "from the guide \"${g.name}\"" }
        }
        return null
    }

    /** Why a time zone lookup failed, in a few words for the Start-Up Report. */
    private fun zoneError(e: Throwable): String = when (e) {
        is org.json.JSONException -> "its reply wasn't the usual account details"
        is java.net.SocketTimeoutException -> "no answer in time"
        is java.net.UnknownHostException -> "server not found"
        is javax.net.ssl.SSLException -> "secure connection failed"
        is java.io.IOException -> e.message?.takeIf { it.isNotBlank() } ?: "connection failed"
        else -> e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
    }

    /** The start of a (possibly gzipped) download, as text: enough to read a guide's first times. */
    private fun firstBytes(url: String, userAgent: String, max: Int): String {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error(httpError(response.code))
            val body = response.body ?: error(statusText(R.string.iptv_repository_empty_response))
            var input: java.io.InputStream = java.io.BufferedInputStream(body.byteStream())
            input.mark(2)
            val b0 = input.read(); val b1 = input.read()
            input.reset()
            if (b0 == 0x1f && b1 == 0x8b) input = java.util.zip.GZIPInputStream(input)
            val buf = ByteArray(max)
            var n = 0
            while (n < max) {
                val r = input.read(buf, n, max - n)
                if (r < 0) break
                n += r
            }
            return String(buf, 0, n, Charsets.UTF_8)
        }
    }

    /** Xtream user_info → the account details worth showing. */
    private fun accountOf(ui: JSONObject): PlaylistAccount? {
        if (ui.optString("auth") == "0") return null
        val exp = ui.optString("exp_date").toLongOrNull()?.takeIf { it > 0 }?.times(1000) ?: 0L
        return PlaylistAccount(
            expiresAtMs = exp,
            status = ui.optString("status"),
            maxConnections = ui.connectionCount("max_connections") ?: 0,
            activeConnections = ui.connectionCount("active_cons") ?: 0,
            checkedAtMs = System.currentTimeMillis()
        )
    }

    /** Read account metadata without opening a stream or changing the saved playlist. */
    internal suspend fun readPlaylistConnectionUsage(source: PlaylistSource): PlaylistConnectionUsage? {
        val login = source.playlistAccountLogin() ?: return null
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(CONNECTION_USAGE_TIMEOUT_MS) {
                val call = try {
                    val request = Request.Builder().url(login.statusUrl())
                        .header("User-Agent", source.effectiveUserAgent.ifBlank { DEFAULT_UA })
                        .build()
                    http.newCall(request)
                } catch (_: IOException) {
                    return@withTimeoutOrNull null
                } catch (_: IllegalArgumentException) {
                    return@withTimeoutOrNull null
                }
                suspendCancellableCoroutine { continuation ->
                    continuation.invokeOnCancellation { call.cancel() }
                    call.enqueue(object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (continuation.isActive) continuation.resume(null)
                        }

                        override fun onResponse(call: Call, response: Response) {
                            val usage = response.readPlaylistConnectionUsage()
                            if (continuation.isActive) continuation.resume(usage)
                        }
                    })
                }
            }
        }
    }

    private fun Response.readPlaylistConnectionUsage(): PlaylistConnectionUsage? = try {
        use {
            if (!isSuccessful) return@use null
            val body = peekBody(MAX_CONNECTION_USAGE_BYTES + 1)
            if (body.contentLength() > MAX_CONNECTION_USAGE_BYTES) return@use null
            val userInfo = JSONObject(body.string()).optJSONObject("user_info") ?: return@use null
            playlistConnectionUsage(userInfo, System.currentTimeMillis())
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private suspend fun saveAccount(pl: PlaylistSource, a: PlaylistAccount) {
        prefs.setPlaylistAccount(pl.id, a)
        a.expiryLabel()?.let { LIVE_REPORT.add("Account for \"${pl.name}\": expires $it") }
        warnIfExpiring(pl.id, pl.name, a)
    }

    private val expiryWarned = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun warnIfExpiring(id: String, name: String, a: PlaylistAccount) {
        if (!a.expiringSoon() || !expiryWarned.add(id)) return
        val days = a.daysLeft() ?: return
        com.nuvio.tv.livetv.record.LiveTvNotice.show(
            when {
                a.expiresAtMs <= System.currentTimeMillis() -> statusText(R.string.iptv_repository_status_expired, name)
                days == 0L -> statusText(R.string.iptv_repository_status_expires_today, name)
                days == 1L -> statusText(R.string.iptv_repository_status_expires_tomorrow, name)
                else -> context.withAppLocale().resources.getQuantityString(R.plurals.iptv_repository_status_expires_days, days.toInt(), name, days)
            }
        )
    }

    /**
     * What an M3U playlist offers besides its channels. Its own movie and episode entries (read
     * into On Demand straight from the playlist), and, for playlists from an Xtream provider, the
     * account: the same server's player_api.php has the expiry date and connections, and fuller
     * movie and series details. The login comes from the link itself (…/get.php?username=…) or,
     * for short links that hide it, from the playlist's channel links (…/live/user/pass/123.ts);
     * one found in the channel links is only kept once the provider accepts it.
     */
    /** Remembers whether a playlist's server is Dispatcharr (from its Xtream login reply). */
    private suspend fun noteDispatcharr(pl: PlaylistSource, userInfo: JSONObject) {
        val isIt = PlaylistSource.isDispatcharrReply(userInfo)
        if (isIt == pl.dispatcharr) return
        prefs.updatePlaylists { list -> list.map { if (it.id == pl.id) it.copy(dispatcharr = isIt) else it } }
    }

    /** M3U playlists already looked at for movies, series and a login since the app started. */
    private val linkLoginChecked: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    private suspend fun refreshM3uAccount(pl: PlaylistSource) = withContext(Dispatchers.IO) {
        if (pl.hasCatalog) return@withContext
        val file = playlistFile(pl.id)
        val scan = if (file.exists()) scanPlaylistLinks(file) else null
        val hasVodEntries = scan?.second ?: pl.vodInPlaylist
        val login = pl.loginInLink() ?: scan?.first
        // The login kept for the channel links: the accepted one, the last accepted one when the
        // provider can't be asked right now, or none when the links no longer carry one.
        var kept: Triple<String, String, String>? =
            if (scan != null && scan.first == null) null
            else pl.linkServer.takeIf { it.isNotBlank() }?.let { Triple(it, pl.linkUsername, pl.linkPassword) }
        if (login != null) {
            val (server, user, pass) = login
            fun enc(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
            val ua = pl.effectiveUserAgent.ifBlank { DEFAULT_UA }
            val checked = runCatching {
                val ui = JSONObject(getText("$server/player_api.php?username=${enc(user)}&password=${enc(pass)}", ua)).optJSONObject("user_info")
                    ?: error("the provider's answer had no account details")
                if (ui.has("auth") && ui.optInt("auth", 1) == 0) error("the provider didn't accept the login")
                ui
            }
            checked.onSuccess { ui ->
                kept = login
                accountOf(ui)?.let { saveAccount(pl, it) }
                noteDispatcharr(pl, ui)
            }.onFailure { e ->
                LIVE_REPORT.add(
                    "Playlist \"${pl.name}\": couldn't check the Xtream login with ${server.substringAfter("://")} (${e.message ?: e.javaClass.simpleName})" +
                        if (hasVodEntries) "; movies and series come from the playlist itself" else ""
                )
            }
        }
        val keptNow = kept
        val loginChanged = (keptNow?.first ?: "") != pl.linkServer || (keptNow?.second ?: "") != pl.linkUsername || (keptNow?.third ?: "") != pl.linkPassword
        if (!loginChanged && hasVodEntries == pl.vodInPlaylist) return@withContext
        prefs.updatePlaylists { list ->
            list.map {
                if (it.id != pl.id) it
                else {
                    // Movies and series found for the first time: switched on, like a new Xtream
                    // login (playlists saved before On Demand existed had them off, which meant
                    // nothing for an M3U playlist until now). Not when the user switched them off.
                    val hadVod = it.vodInPlaylist || it.linkServer.isNotBlank() || it.loginInLink() != null
                    val hasVod = hasVodEntries || keptNow != null || it.loginInLink() != null
                    it.copy(
                        linkServer = keptNow?.first ?: "", linkUsername = keptNow?.second ?: "", linkPassword = keptNow?.third ?: "",
                        vodInPlaylist = hasVodEntries,
                        importVod = if (!hadVod && hasVod && !it.vodSwitchSet) true else it.importVod
                    )
                }
            }
        }
        if (loginChanged) LIVE_REPORT.add(
            if (keptNow == null) "Playlist \"${pl.name}\": no Xtream login in its links any more"
            else "Playlist \"${pl.name}\": Xtream login found in its links and accepted"
        )
        if (hasVodEntries != pl.vodInPlaylist) LIVE_REPORT.add(
            "Playlist \"${pl.name}\": " + if (hasVodEntries) "lists movies or episodes, added to On Demand" else "no longer lists movies or episodes"
        )
    }

    /**
     * Reads a playlist's links for two things: the Xtream login in its channel links (the first
     * ".../live/user/pass/123.ts", /movie/, /series/ or short ".../user/pass/123" link) and
     * whether it lists movies or episodes. Stops as soon as it has both.
     */
    private fun scanPlaylistLinks(file: File): Pair<Triple<String, String, String>?, Boolean>? = runCatching {
        var login: Triple<String, String, String>? = null
        var vod = false
        val loginMatcher = XTREAM_CHANNEL_LINK.toPattern().matcher("")
        openMaybeGzip(file).reader(Charsets.UTF_8).buffered(64 * 1024).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line[0] == '#') continue
                val link = line.substringBefore('|')
                if (!vod && isVodEntry(link)) vod = true
                if (login == null && loginMatcher.reset(link).matches()) {
                    fun dec(v: String) = runCatching { java.net.URLDecoder.decode(v.replace("+", "%2B"), "UTF-8") }.getOrDefault(v)
                    val server = PlaylistSource.cleanXtreamServer(loginMatcher.group(1).orEmpty())
                    val user = dec(loginMatcher.group(2).orEmpty())
                    val pass = dec(loginMatcher.group(3).orEmpty())
                    if (server.isNotBlank() && user.isNotBlank() && pass.isNotBlank()) login = Triple(server, user, pass)
                }
                if (vod && login != null) break
            }
        }
        login to vod
    }.getOrNull()

    private fun getText(url: String, userAgent: String): String {
        val request = Request.Builder().url(url).header("User-Agent", userAgent.ifBlank { DEFAULT_UA }).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code, httpError(response.code))
            return response.body?.string() ?: error(statusText(R.string.iptv_repository_empty_response))
        }
    }

    /** Plain-English reasons for the HTTP errors people actually hit. */
    private fun httpError(code: Int): String = when (code) {
        401, 403 -> statusText(R.string.iptv_repository_http_refused, code)
        404 -> statusText(R.string.iptv_repository_http_not_found)
        429 -> statusText(R.string.iptv_repository_http_too_many)
        // Not standard codes: Xtream panels use these when an account is over its connection
        // limit, expired, or blocked for the moment.
        456, 458, 461 -> statusText(R.string.iptv_repository_http_login_refused, code)
        502, 503, 504, 520, 521, 522, 523, 524 -> statusText(R.string.iptv_repository_http_server_error, code)
        884 -> statusText(R.string.iptv_repository_http_blocked)
        else -> "HTTP $code"
    }

    /** A zip stream at the fastest setting: a TV box's processor matters more than the last few MB. */
    private fun fastGzip(out: java.io.OutputStream): java.io.OutputStream =
        object : java.util.zip.GZIPOutputStream(java.io.BufferedOutputStream(out, 64 * 1024), 64 * 1024) {
            init { def.setLevel(java.util.zip.Deflater.BEST_SPEED) }
        }

    /**
     * Zips a saved guide or playlist that isn't zipped yet. Its "last changed" stamp is kept, so
     * this doesn't count as new content (the saved guide is read again once, as its size changed).
     */
    private fun zipInPlace(file: File) {
        runCatching {
            if (!file.exists() || file.length() < 1024 * 1024) return
            val zipped = file.inputStream().use { val a = it.read(); val b = it.read(); a == 0x1f && b == 0x8b }
            if (zipped) return
            val tmp = File(file.parentFile, file.name + ".zip.tmp")
            val decodedDigest = MessageDigest.getInstance("MD5")
            java.security.DigestInputStream(file.inputStream(), decodedDigest).use { input -> fastGzip(tmp.outputStream()).use { out -> input.copyTo(out, 64 * 1024) } }
            val modified = file.lastModified()
            if (!stampFile(file).exists()) markChanged(file)
            if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
            file.setLastModified(modified)
            DownloadContent.remember(file, DownloadContent.fingerprint(decodedDigest))
            LIVE_REPORT.add("Saved \"${file.name}\" zipped to save space")
        }.onFailure {
            runCatching { File(file.parentFile, file.name + ".zip.tmp").delete() }
            Log.w(TAG, "Couldn't zip ${file.name}", it)
        }
    }

    private fun openMaybeGzip(file: File, onProgress: ((Long) -> Unit)? = null): InputStream {
        val raw: InputStream = if (onProgress == null) file.inputStream() else ProgressInputStream(file.inputStream(), onProgress)
        val input = BufferedInputStream(raw, 64 * 1024)
        input.mark(2)
        val b1 = input.read()
        val b2 = input.read()
        input.reset()
        val decoded = if (b1 == 0x1f && b2 == 0x8b) BufferedInputStream(GZIPInputStream(input, 64 * 1024)) else input
        return if (file.name.endsWith(".xml") || file.name.endsWith(".m3u")) DownloadContent.observe(file, decoded) else decoded
    }

    private fun sizeLabel(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
        else -> "${bytes / 1024} KB"
    }

    /** Counts what's been read from a file, for "Reading guide… 45%". */
    private class ProgressInputStream(inner: InputStream, private val onProgress: (Long) -> Unit) : java.io.FilterInputStream(inner) {
        private var done = 0L
        override fun read(): Int = super.read().also { if (it >= 0) { done++; onProgress(done) } }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) { done += it; onProgress(done) } }
        override fun skip(n: Long): Long = super.skip(n).also { done += it }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    /** What phone versions before 2026-12-09 called a built-in guide (a 64-bit FNV-1a of its link). */
    private fun oldPhoneGuideId(url: String): String {
        var h = -3750763034362895579L
        for (ch in url) {
            h = h xor ch.code.toLong()
            h *= 1099511628211L
        }
        return "auto_" + h.toULong().toString(16).padStart(16, '0')
    }

    companion object {
        private const val CONNECTION_USAGE_TIMEOUT_MS = 4_000L
        private const val MAX_CONNECTION_USAGE_BYTES = 64L * 1024
        private const val TAG = "LiveTvRepository"
        /** A stored guide smaller than this isn't checked for a collapse (small guides change a lot). */
        /** Free disk wanted, beyond the guide file's own need, before reading it ahead. */
        private const val AHEAD_FREE_BYTES = 512L * 1024 * 1024
        private const val MIN_GUIDE_FOR_COLLAPSE_CHECK = 50
        /** A guide download that keeps losing most channels is taken on this many downloads in a row. */
        private const val GUIDE_COLLAPSE_ACCEPT_AFTER = 3
        private const val GUIDE_COLLAPSE_FILE = "guide_collapse_check"
        private const val HOUR = 60L * 60L * 1000L
        /** Free storage wanted, beyond what the next guide needs, before old listings may wait. */
        private const val SHORT_STORAGE_BYTES = 512L * 1024 * 1024
        /** A server time zone lookup that failed is tried again after this long. */
        private const val ZONE_RETRY_MS = 2L * 60L * 1000L
        /** A worked-out time zone (fixed offset) is looked up again after this long, in the background. */
        private const val ZONE_RECHECK_MS = 12L * 60L * 60L * 1000L
        /** How much of the provider's guide is read to find its time zone. */
        private const val GUIDE_PROBE_BYTES = 64 * 1024
        /** How often to look for playlists and guides past their update time while the app is open. */
        private const val STALE_CHECK_MS = 30L * 60L * 1000L
        /** Opening Live TV doesn't check again this soon after the last automatic check. */
        private const val RECHECK_GAP_MS = 5L * 60L * 1000L
        /** Extra guide hours read ahead, so the window moves along a few times a day, not constantly. */
        /** The most channels of one group whose listings are loaded for every day ahead. */
        private const val MAX_FULL_RANGE_CHANNELS = 400
        // 3: reparse saved XMLTV files once to recover language-tagged programme titles.
        private const val GUIDE_CACHE_VERSION = 4
        /**
         * A guide file that had more days than were kept is read again after this long even when
         * the file itself hasn't changed, so its later days come in (see buildProgramsInner).
         */
        private const val REUSE_MAX_AGE_MS = 20 * HOUR
        /** At least this long between two reads of the guides for their later days. */
        private const val LATER_DAYS_RETRY_MS = 6 * HOUR
        private const val MAX_SAVED_LISTINGS = 300_000
        /** Titles guides use when they have no real listing. */
        private val PLACEHOLDER_TITLES = Regex(
            """(programming|program|programme|no information|no info|no program information|no programme information|""" +
                """to be announced|tba|tbd|n/?a|off air|no data|no epg|not available|information not available|""" +
                """regular programming|scheduled programming|paid programming|coming soon|no program guide available)\.?"""
        )
        /** A movie or episode in an M3U (by its link), not a live channel. */
        /** An Xtream channel, movie or episode link, with the login in it. */
        private val XTREAM_CHANNEL_LINK = Regex(
            """^(https?://[^\s?#]+?)/(?:live/|movie/|series/)?([^/\s?#]+)/([^/\s?#]+)/\d+(?:\.[A-Za-z0-9]+)?(?:\?.*)?$""",
            RegexOption.IGNORE_CASE
        )

        fun isVodEntry(url: String): Boolean = PlaylistLinks.classify(url) == PlaylistLinks.Kind.VOD

        /** "S01E02", "S1 E2", "S01.E02": named like a series episode, not a channel. */
        private val EPISODE_NAME = Regex("""\bS\d{1,3}\s*[._-]?\s*E\d{1,4}\b""", RegexOption.IGNORE_CASE)

        /**
         * A playlist whose links say what each entry is (/live/, /movie/, /series/): at least 50
         * marked, and no more than 1 in 100 unmarked. Many providers' live links have no marker at
         * all, so the stray check only applies where nearly everything has one.
         */
        internal fun isMarkedPlaylist(marked: Int, unmarked: Int): Boolean =
            marked >= 50 && unmarked * 100 <= marked

        /**
         * A stray entry in a marked playlist: no marker in its link and named like an episode.
         * Providers' exports sometimes tack these on; they showed up as one-item Live TV groups
         * ("EURO Russian" with "RU | Telekanal S02 E02"). A marked live channel is never one.
         */
        internal fun isStrayEntry(e: M3uEntry): Boolean =
            !PlaylistLinks.hasLivePath(e.url) && EPISODE_NAME.containsMatchIn(e.name)

        /** "Programming", "No information", "To Be Announced"… (no real show to show a poster for). */
        fun isPlaceholderTitle(title: String): Boolean = PLACEHOLDER_TITLES.matches(title.trim().lowercase())

        const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        /** Tried for M3U links that don't send channels to [DEFAULT_UA] (see downloadM3u). */
        const val PLAYER_UA = "VLC/3.0.20 LibVLC/3.0.20"
        /** Answers a guide server gives a user agent it doesn't like (see downloadGuide). */
        private val GUIDE_AGENT_RETRY_CODES = setOf(401, 403, 404, 406, 451, 884)

        private val qualityTokens = Regex("""\b(fhd|uhd|hd|sd|4k|8k|hevc|h265|h264|1080p|720p|backup|raw|\d{2,3}\s?fps)\b""")
        private val prefixToken = Regex("""^[a-z]{2,3}\s*[:|]\s*""")
        private val leadingSymbols = Regex("""^[^\p{L}\p{N}\[(|]+""")
        private val bracketed = Regex("""\[.*?]|\(.*?\)""")

        private val countryEnd = Regex("""(\.(com|co|net|tv))?\.[a-z]{2}$""", RegexOption.IGNORE_CASE)

        /** A guide or tvg-id as a name: "GloboSP.br" -> "globosp". */
        internal fun idName(id: String, matchers: GuideNameMatchers? = null): String =
            normalize(countryEnd.matcher(id.trim(), matchers).replaceAll(""), matchers)

        /**
         * Country codes a guide id or a channel's tag can name, as the area they belong to. Places
         * whose providers often mix each other's channels under one tag share an area (Germany,
         * Austria and Switzerland; the UK and Ireland; the US and Canada; Australia and New
         * Zealand), so only clearly different countries are told apart. Codes that are just as
         * often a language (EN, ES, AR, PT…) aren't here: those never block a match.
         */
        private val COUNTRY_AREA: Map<String, String> = buildMap {
            listOf("de", "at", "ch").forEach { put(it, "dach") }
            listOf("uk", "gb", "ie").forEach { put(it, "ukie") }
            listOf("us", "ca").forEach { put(it, "usca") }
            listOf("au", "nz").forEach { put(it, "aunz") }
            listOf("fr", "it", "nl", "be", "pl", "bg", "ro", "hu", "gr", "tr", "se", "no", "dk", "fi", "cz", "sk",
                "hr", "rs", "si", "ba", "mk", "al", "ua", "lt", "lv", "ee", "in", "pk", "br", "mx", "il", "za")
                .forEach { put(it, it) }
        }
        private val guideCountryRx = Regex("""\.([a-z]{2})(?:@.*)?$""", RegexOption.IGNORE_CASE)
        private val tagCountryRx = Regex("""^\s*[\[(]?([A-Za-z]{2})[\])]?\s*[|:\-]""")

        /** "TV1.bg" -> Bulgaria's area; null when the id names no country (or a language-like code). */
        internal fun guideCountry(id: String, matchers: GuideNameMatchers? = null): String? {
            val match = guideCountryRx.matcher(id.trim(), matchers)
            return if (match.find()) match.group(1)?.lowercase()?.let { COUNTRY_AREA[it] } else null
        }

        /** "AT| TV1 HD" (or a group "AT | Sport") -> Austria's area; null when it doesn't say. */
        internal fun channelCountry(c: LiveChannel): String? =
            channelCountryTag(c.name) ?: channelCountryTag(c.group)

        private fun channelCountryTag(text: String): String? {
            // Fast path for ASCII tags. Android's regex also recognizes Unicode whitespace.
            fun readUnicodeTag() = tagCountryRx.find(text)?.groupValues?.get(1)?.lowercase()?.let { COUNTRY_AREA[it] }
            val spaces = " \t\n\r\u000B\u000C"
            var at = 0
            while (at < text.length && text[at] in spaces) at++
            if (at < text.length && text[at].code >= 128) return readUnicodeTag()
            if (at < text.length && text[at] in "[(") at++
            if (text.length - at < 3) return null
            val start = at
            val first = text[at++]
            val second = text[at++]
            val firstIsLetter = first in 'A'..'Z' || first in 'a'..'z'
            val secondIsLetter = second in 'A'..'Z' || second in 'a'..'z'
            if (!firstIsLetter || !secondIsLetter) return null
            if (at < text.length && text[at] in "])") at++
            while (at < text.length && text[at] in spaces) at++
            if (at < text.length && text[at].code >= 128) return readUnicodeTag()
            return if (at < text.length && text[at] in "|:-") COUNTRY_AREA[text.substring(start, start + 2).lowercase()] else null
        }

        private fun sameHitCollection(a: Collection<LiveChannel>, b: Collection<LiveChannel>): Boolean =
            a === b || (a is CountryFilteredHits && b is CountryFilteredHits && a.sameView(b))

        internal fun addHit(hits: HashMap<String, Collection<LiveChannel>>, id: String, chans: Collection<LiveChannel>) {
            if (chans.isEmpty()) return
            val cur = hits[id]
            when {
                cur == null -> hits[id] = chans
                sameHitCollection(cur, chans) -> Unit
                cur is MergedHits -> if (cur.parts.none { sameHitCollection(it, chans) }) cur.parts.add(chans)
                else -> hits[id] = MergedHits(cur).apply { parts.add(chans) }
            }
        }

        internal fun acceptsCountry(channel: LiveChannel, area: String): Boolean =
            channelCountry(channel).let { it == null || it == area }

        /** [list] without the channels that clearly belong to another country than [area]. */
        internal fun sameCountry(list: Collection<LiveChannel>, area: String?): Collection<LiveChannel> {
            if (area == null || list.isEmpty()) return list
            var matching = 0
            for (c in list) if (acceptsCountry(c, area)) matching++
            return when (matching) {
                0 -> emptyList()
                list.size -> list
                else -> CountryFilteredHits(list, area, matching)
            }
        }

        /** The full match's rules for matching by name: not switched off for the list, and not another country's. */
        internal fun quickNameMatchAllowed(channel: LiveChannel, guideId: String, noNameMatch: Set<String>): Boolean =
            channel.sourceId !in noNameMatch && guideCountry(guideId).let { it == null || acceptsCountry(channel, it) }

        private fun Regex.matcher(input: String, matchers: GuideNameMatchers?): java.util.regex.Matcher =
            matchers?.match(this, input) ?: toPattern().matcher(input)

        internal fun normalize(name: String, matchers: GuideNameMatchers? = null): String {
            if (name.isEmpty()) return name
            // Common guide names have no prefix punctuation, brackets or stylized characters.
            if (name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == ' ' }) {
                return qualityTokens.matcher(name.lowercase(), matchers).replaceAll("").replace(" ", "")
            }
            // Fancy letters read as plain ones ("ᴿᴬᵂ ⁶⁰ᶠᵖˢ" is "RAW 60fps", so it's dropped like the
            // plain words are), and emoji or symbols in front ("📺 TV: A&E") don't hide the tag.
            val plain = if (name.all { it.code < 0x80 }) name else com.nuvio.tv.livetv.ui.ChannelNameSort.foldFancy(name)
            var n = plain.lowercase().trim()
            n = leadingSymbols.matcher(n, matchers).replaceAll("")
            n = prefixToken.matcher(n, matchers).replaceAll("")
            n = bracketed.matcher(n, matchers).replaceAll(" ")
            n = qualityTokens.matcher(n, matchers).replaceAll(" ")
            return n.filter { it.isLetterOrDigit() }
        }
    }
}

/** Up to [n] bytes from the start of a stream (InputStream.readNBytes needs Android 13). */
private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val buf = ByteArray(n)
    var total = 0
    while (total < n) {
        val r = read(buf, total, n - total)
        if (r < 0) break
        total += r
    }
    return buf.copyOf(total)
}

/** Category names by id, and the names in the provider's order. Throws when the request fails. */
internal fun readXtreamCategories(fetch: () -> String): Pair<Map<String, String>, List<String>> {
    val categories = HashMap<String, String>()
    val order = ArrayList<String>()
    val arr = org.json.JSONArray(fetch())
    for (i in 0 until arr.length()) {
        val c = arr.optJSONObject(i) ?: continue
        categories[c.optString("category_id")] = c.optString("category_name")
        c.optString("category_name").ifBlank { null }?.let { order += it }
    }
    return categories to order
}
