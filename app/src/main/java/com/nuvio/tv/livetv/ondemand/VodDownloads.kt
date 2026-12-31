package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.nuvio.stalker.StalkerPlaybackLocator
import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import com.nuvio.tv.core.debrid.DirectDebridResolver
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.livetv.data.ForkDns
import com.nuvio.tv.livetv.data.ForkHttp
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.parental.ParentalControls
import com.nuvio.tv.livetv.stalker.StalkerGateway
import com.nuvio.tv.livetv.stalker.StalkerPlayback
import com.nuvio.vpn.android.VpnHttpClient
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@EntryPoint
@InstallIn(SingletonComponent::class)
interface VodDownloadsEntryPoint { fun vodDownloads(): VodDownloads }

fun vodDownloads(context: Context): VodDownloads =
    EntryPointAccessors.fromApplication(context.applicationContext, VodDownloadsEntryPoint::class.java).vodDownloads()

/**
 * This download with the poster worked out for it. An episode whose saved poster was really its
 * own picture keeps that picture for its row in the show's folder.
 */
internal fun VodDownload.withPoster(shown: String?): VodDownload =
    if (shown == null || shown == poster) this
    else copy(poster = shown, still = still ?: poster?.takeIf { series })

internal data class VodDownloadSize(val bytes: Long, val estimated: Boolean)

/** Downloads being moved to another folder or drive: what's moving now and how far along. */
data class VodMoveProgress(
    val to: String,
    val title: String,
    val done: Int,
    val count: Int,
    val bytes: Long,
    val total: Long,
    val stopping: Boolean = false,
)

/** The id a NuTube video's download is kept under. */
internal fun videoUid(videoId: String) = "youtube:$videoId"

/** The id a Music song's download is kept under. */
internal fun songUid(videoId: String) = "song:$videoId"

/** A saved download ready to play. [contentId] null: played without saving its place. */
data class VodDownloadPlay(
    val uri: Uri,
    val title: String,
    val contentId: String?,
    val contentType: String,
    val contentName: String,
    val videoId: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val poster: String?,
)

/**
 * Saved download files handed to the player, so it plays them as local files (no VPN wait, the
 * player that can read them) even though they're played as a movie or episode to save their place.
 */
object VodDownloadPlayback {
    private val saved = ConcurrentHashMap.newKeySet<String>()
    fun mark(uri: Uri) { if (saved.size > 500) saved.clear(); saved.add(uri.toString()) }
    fun isSaved(url: String): Boolean = url in saved
}

@Singleton
class VodDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: VodDownloadStore,
    private val repository: OnDemandRepository,
    private val prefs: LiveTvPreferences,
    private val profiles: ProfileManager,
    private val stalker: StalkerGateway,
    private val directDebrid: DirectDebridResolver,
    private val layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    private val metaRepository: com.nuvio.tv.domain.repository.MetaRepository,
) {
    private val io = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private fun text(@androidx.annotation.StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)
    @Volatile private var loaded = false
    private val transferLock = Mutex()
    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val visibleLists = ConcurrentHashMap<Int, StateFlow<List<VodDownload>>>()
    private val calls by lazy {
        VpnHttpClient.wrap(ForkHttp.builder().dns(ForkDns.provider)
            .followRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build())
    }

    fun entries(profileId: Int): StateFlow<List<VodDownload>> = visibleLists.getOrPut(profileId) {
        combine(store.entries(), prefs.userState, prefs.settings, profiles.activeProfileId) { items, user, settings, active ->
            if (active == profileId) items.filter { visible(it.playlist, it.category, user, ParentalControls.enabled(settings)) }
            else emptyList()
        }.stateIn(io, SharingStarted.WhileSubscribed(5_000L, 0L), emptyList())
    }.also { load(profileId) }
    /** Playlist id -> its name, for the Downloads page. */
    val playlistNames: kotlinx.coroutines.flow.Flow<Map<String, String>> =
        prefs.playlists.map { list -> list.associate { it.id to it.name } }

    /** Your poster provider's pattern (Settings › Layout › custom posters), as On Demand cards use it. */
    private val posterPattern = combine(layoutPrefs.customPosterUrlPattern, layoutPrefs.customPosterEnabledScreens) { pattern, screens ->
        com.nuvio.tv.core.poster.patternForScreen(pattern, com.nuvio.tv.core.poster.CustomPosterScreen.HOME, screens)
    }
    /** A download's title as On Demand knows it (null for catalog downloads or a title that's gone), and its match. */
    private data class PosterSource(val item: VodItem?, val matched: com.nuvio.tv.domain.model.MetaPreview?)
    private val posterSources = ConcurrentHashMap<String, PosterSource>()
    /** Show id -> its poster ("" when it couldn't be found), looked up once per session. */
    private val showPosters = ConcurrentHashMap<String, String>()

    /**
     * Episodes saved from add-on sources by earlier versions kept the episode's picture as their
     * poster (no separate still). Their show's real poster, from the title's details.
     */
    private suspend fun showPoster(row: SavedVod): String? {
        if (row.catalog == null || !row.view.series || row.view.still != null) return null
        val id = row.metaId ?: catalogPosterId(row.uid) ?: return null
        showPosters[id]?.let { return it.ifBlank { null } }
        val found = withTimeoutOrNull(15_000L) {
            runCatching {
                metaRepository.getMetaFromAllAddons(type = "series", id = id)
                    .first { it !is com.nuvio.tv.core.network.NetworkResult.Loading }
            }.getOrNull()
        }
        val poster = (found as? com.nuvio.tv.core.network.NetworkResult.Success)?.data?.poster?.takeIf { it.isNotBlank() }
        // A timeout or failure is tried again next time; a title with no poster isn't.
        if (found != null) showPosters[id] = poster.orEmpty()
        return poster
    }

    /**
     * Download id -> the poster to show: your poster provider's (as on On Demand cards), else
     * what the download saved, else the matched title's poster. Missing ids show the saved one.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun posters(profileId: Int): kotlinx.coroutines.flow.Flow<Map<String, String>> =
        combine(entries(profileId), posterPattern) { list, pattern -> list.map { it.id }.toSet() to pattern }
            .distinctUntilChanged()
            .mapLatest { (ids, pattern) -> resolvePosters(profileId, ids, pattern) }

    /** Look up each title once (episodes of one show share it), then keep it for the session. */
    private suspend fun loadPosterSources(rows: List<SavedVod>) {
        val missing = rows.filter { it.catalog == null && !posterSources.containsKey(it.uid) }.map { it.uid }.distinct()
        if (missing.isEmpty()) return
        val items = missing.mapNotNull { uid -> runCatching { repository.itemByUid(uid) }.getOrNull() }
        val matches = runCatching { repository.savedMatches(items) }.getOrDefault(emptyMap())
        val byUid = items.associateBy { it.uid }
        missing.forEach { uid -> posterSources[uid] = PosterSource(byUid[uid], matches[uid]?.first?.meta) }
    }

    /**
     * What Home's Downloaded row shows above a download's card: the title's real id (for Home's
     * TMDB and addon look-ups, as On Demand cards get) and the matched title's own artwork and
     * description, shown right away.
     */
    data class DownloadTitle(val realId: String?, val background: String?, val logo: String?, val description: String?)

    /** Download id -> its title's details, for Home's Downloaded row. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun titles(profileId: Int): kotlinx.coroutines.flow.Flow<Map<String, DownloadTitle>> =
        entries(profileId).map { list -> list.map { it.id }.toSet() }
            .distinctUntilChanged()
            .mapLatest { ids -> resolveTitles(profileId, ids) }

    private suspend fun resolveTitles(profileId: Int, ids: Set<String>): Map<String, DownloadTitle> =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) return@withContext emptyMap()
            val rows = runCatching { store.read().items }.getOrDefault(emptyList()).filter { it.view.id in ids }
            loadPosterSources(rows)
            rows.associate { row ->
                row.view.id to if (row.catalog != null) {
                    DownloadTitle(row.metaId ?: catalogPosterId(row.uid), null, null, null)
                } else {
                    val src = posterSources[row.uid]
                    val m = src?.matched
                    DownloadTitle(
                        realId = src?.item?.let { VodHomeIds.posterId(it, m) },
                        background = m?.background?.takeIf { it.isNotBlank() },
                        logo = m?.logo?.takeIf { it.isNotBlank() },
                        description = m?.description?.takeIf { it.isNotBlank() }
                    )
                }
            }
        }

    private suspend fun resolvePosters(profileId: Int, ids: Set<String>, pattern: String): Map<String, String> =
        withContext(Dispatchers.IO) {
            if (ids.isEmpty()) return@withContext emptyMap()
            val rows = runCatching { store.read().items }.getOrDefault(emptyList()).filter { it.view.id in ids }
            loadPosterSources(rows)
            rows.mapNotNull { row ->
                val v = row.view
                val custom = if (pattern.isBlank()) null else if (row.catalog != null) {
                    catalogPosterId(row.uid)?.let { id ->
                        com.nuvio.tv.core.poster.CustomPosterUrlResolver.resolve(
                            pattern = pattern,
                            ids = com.nuvio.tv.core.poster.CustomPosterUrlResolver.extractIds(id),
                            type = if (v.series) "series" else "movie",
                            shape = "poster"
                        )
                    }
                } else posterSources[row.uid]?.let { src ->
                    src.item?.let { VodHomeIds.customPoster(it, src.matched, pattern) }
                }
                val poster = custom ?: showPoster(row) ?: v.poster ?: posterSources[row.uid]?.matched?.poster?.takeIf { it.isNotBlank() }
                poster?.let { v.id to it }
            }.toMap()
        }

    /**
     * What the Downloads page shows for a movie (Modern look): its backdrop and logo, the description, genres, how
     * long it runs, its rating, director and cast. From the matched title (On Demand downloads, plus the playlist's own
     * plot and length), filled out with the full title from your add-ons when it has a real id. Kept for the session.
     */
    data class DownloadDetails(
        val background: String?,
        val logo: String?,
        val description: String?,
        val genres: List<String>,
        val runtime: String?,
        val rating: String?,
        val release: String?,
        val director: List<String>,
        val cast: List<String>,
        /** Episode descriptions from your add-ons, by "season:episode" (shows only). */
        val episodes: Map<String, String> = emptyMap(),
    )
    private val detailCache = ConcurrentHashMap<String, DownloadDetails>()

    suspend fun details(downloadId: String): DownloadDetails? = withContext(Dispatchers.IO) {
        detailCache[downloadId]?.let { return@withContext it }
        val row = runCatching { store.read().items }.getOrDefault(emptyList()).firstOrNull { it.view.id == downloadId }
            ?: return@withContext null
        loadPosterSources(listOf(row))
        val src = posterSources[row.uid]
        val matched = src?.matched
        val item = src?.item
        val id = if (row.catalog != null) row.metaId ?: catalogPosterId(row.uid) else item?.let { VodHomeIds.posterId(it, matched) }
        val full = id?.let { metaId ->
            val got = withTimeoutOrNull(15_000L) {
                runCatching {
                    metaRepository.getMetaFromAllAddons(type = if (row.view.series) "series" else "movie", id = metaId)
                        .first { it !is com.nuvio.tv.core.network.NetworkResult.Loading }
                }.getOrNull()
            }
            (got as? com.nuvio.tv.core.network.NetworkResult.Success)?.data
        }
        fun String?.real() = this?.takeIf { it.isNotBlank() }
        val minutes = item?.providerDurationSeconds?.takeIf { it > 0 }?.let { "${it / 60} min" }
        val found = DownloadDetails(
            background = full?.background.real() ?: matched?.background.real() ?: full?.landscapePoster.real(),
            logo = full?.logo.real() ?: matched?.logo.real(),
            description = full?.description.real() ?: matched?.description.real() ?: item?.providerPlot.real(),
            genres = full?.genres?.takeIf { it.isNotEmpty() } ?: matched?.genres.orEmpty().ifEmpty { listOfNotNull(item?.genre.real()) },
            runtime = full?.runtime.real() ?: matched?.runtime.real() ?: minutes,
            rating = (full?.imdbRating ?: matched?.imdbRating)?.takeIf { it > 0f }?.let { String.format(java.util.Locale.US, "%.1f", it) } ?: item?.rating.real(),
            release = full?.releaseInfo.real() ?: matched?.releaseInfo.real(),
            director = full?.director.orEmpty().ifEmpty { matched?.director.orEmpty() },
            cast = full?.cast.orEmpty(),
            episodes = full?.videos.orEmpty().mapNotNull { v ->
                val about = v.overview.real()
                if (about != null && v.season != null && v.episode != null) "${v.season}:${v.episode}" to about else null
            }.toMap(),
        )
        // A failed add-on look-up (no full title) is tried again next time; what was found is kept.
        if (full != null || id == null) detailCache[downloadId] = found
        found
    }

    /** A catalog download's title id ("tt123", "tmdb:456") from its video id ("tt123:1:2"). */
    private fun catalogPosterId(videoId: String): String? = when {
        videoId.startsWith("tt") -> videoId.substringBefore(':')
        videoId.startsWith("tmdb:") -> "tmdb:" + videoId.removePrefix("tmdb:").substringBefore(':')
        else -> null
    }?.takeIf { it.length > 2 && it != "tmdb:" }

    fun folder(profileId: Int): StateFlow<VodDownloadFolder?> = store.folder().also { load(profileId) }

    /** NuTube videos' own folder; null while they go where every other download goes. */
    fun videoFolder(profileId: Int): StateFlow<VodDownloadFolder?> = store.videoFolder().also { load(profileId) }

    /** Where a new NuTube video will be saved (its own folder, else the download folder), null when neither is set. */
    suspend fun currentVideoFolder(profileId: Int): VodDownloadFolder? = withContext(Dispatchers.IO) {
        if (current(profileId)) store.read().videoDestination else null
    }

    /** Music songs' own folder; null while they go where every other download goes. */
    fun songFolder(profileId: Int): StateFlow<VodDownloadFolder?> = store.songFolder().also { load(profileId) }

    /** Where a new Music song will be saved (its own folder, else the download folder), null when neither is set. */
    suspend fun currentSongFolder(profileId: Int): VodDownloadFolder? = withContext(Dispatchers.IO) {
        if (current(profileId)) store.read().songDestination else null
    }

    /** Saves Music songs in [folder] from now on; null puts them back with every other download. */
    suspend fun chooseSongFolder(profileId: Int, folder: VodDownloadFolder?): Boolean = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext false
        try {
            if (folder != null) VodDownloadFiles(context, folder.id).checkWritable()
            store.edit { it.copy(songFolder = folder) }
            true
        } catch (_: Exception) { false }
    }

    /** Saves NuTube videos in [folder] from now on; null puts them back with every other download. */
    suspend fun chooseVideoFolder(profileId: Int, folder: VodDownloadFolder?): Boolean = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext false
        try {
            if (folder != null) VodDownloadFiles(context, folder.id).checkWritable()
            store.edit { it.copy(videoFolder = folder) }
            true
        } catch (_: Exception) { false }
    }
    suspend fun currentFolder(profileId: Int): VodDownloadFolder? = withContext(Dispatchers.IO) {
        if (current(profileId)) store.read().folder else null
    }

    /** Reads the TV's downloads once and picks up any left unfinished (by any profile). */
    private fun load(profile: Int) {
        if (!loaded) { loaded = true; io.launch {
            try {
                val lib = store.read()
                if (lib.items.any { it.view.status in pending }) start(profile)
            } catch (_: Exception) { loaded = false }
        } }
    }

    suspend fun chooseFolder(profileId: Int, id: String, label: String): Boolean = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext false
        try {
            VodDownloadFiles(context, id).checkWritable()
            store.edit { it.copy(folder = VodDownloadFolder(id, label)) }
            true
        } catch (_: Exception) { false }
    }

    suspend fun enqueue(profileId: Int, item: VodItem, episode: VodEpisode? = null): String? = withContext(Dispatchers.IO) {
        try {
            if (!current(profileId) || !canSave(item)) return@withContext text(R.string.iptv_od_dl_unavailable)
            if ((item.kind == VodKind.SERIES) != (episode != null)) return@withContext text(R.string.iptv_od_err_choose_episode)
            if (episode != null && episode.playlistId.isNotEmpty() && episode.playlistId != item.playlistId)
                return@withContext text(R.string.iptv_od_err_episode_playlist)
            val folder = store.read().folder ?: return@withContext text(R.string.iptv_od_err_choose_folder)
            val title = if (episode == null) item.name else "${item.name} · S${episode.season} E${episode.episode} · ${episode.title}"
            val view = VodDownload(UUID.randomUUID().toString(), title, folderLabel = folder.label,
                playlist = item.playlistId, category = category(item),
                show = item.name, season = episode?.season, episode = episode?.episode,
                episodeName = episode?.title.orEmpty(), poster = item.icon?.takeIf { it.isNotBlank() },
                still = episode?.image?.takeIf { it.isNotBlank() }, year = item.year,
                series = episode != null, addedMs = System.currentTimeMillis())
            queue(profileId, SavedVod(view, item.uid, episode?.id, episode?.season, episode?.episode, folder))
            null
        } catch (e: CancellationException) { throw e }
        catch (e: VodDownloadError) { e.displayMessage(context) }
        catch (_: Exception) { text(R.string.iptv_od_err_queue) }
    }

    internal suspend fun enqueue(profileId: Int, pick: CatalogDownloadPick): String? = withContext(Dispatchers.IO) {
        try {
            if (!current(profileId) || pick.videoId.isBlank()) return@withContext text(R.string.iptv_od_dl_unavailable)
            val source = catalogDownloadSource(pick.stream) ?: return@withContext text(R.string.iptv_od_err_direct_only)
            if (source is CatalogDownloadSource.Resolved && !directDebrid.shouldResolveToPlayableStream(source.stream()))
                return@withContext text(R.string.iptv_od_err_debrid_unavailable)
            val folder = store.read().folder ?: return@withContext text(R.string.iptv_od_err_choose_folder)
            // Same details as a playlist download, so it lands in the right Movies / Series folder.
            val view = VodDownload(UUID.randomUUID().toString(), pick.displayTitle, folderLabel = folder.label,
                show = pick.title, season = pick.season, episode = pick.episode,
                episodeName = pick.episodeTitle?.trim().orEmpty(), poster = pick.poster?.takeIf { it.isNotBlank() },
                still = pick.still?.takeIf { it.isNotBlank() }, year = pick.year, series = pick.episode != null, addedMs = System.currentTimeMillis())
            queue(profileId, SavedVod(view, pick.videoId, null, pick.season, pick.episode, folder, catalog = source,
                metaId = pick.contentId?.takeIf { it.isNotBlank() }))
            null
        } catch (e: CancellationException) { throw e }
        catch (e: VodDownloadError) { e.displayMessage(context) }
        catch (_: Exception) { text(R.string.iptv_od_err_queue) }
    }

    /** Adds a NuTube video to the downloads; null when it was added (or already is), else what went wrong. */
    internal suspend fun enqueue(profileId: Int, pick: VideoDownloadPick): String? = withContext(Dispatchers.IO) {
        try {
            if (!current(profileId) || pick.videoId.isBlank()) return@withContext text(R.string.iptv_od_dl_unavailable)
            val folder = store.read().videoDestination ?: return@withContext text(R.string.iptv_od_err_choose_folder)
            val view = VodDownload(UUID.randomUUID().toString(), pick.title, folderLabel = folder.label,
                show = pick.title, poster = pick.thumbnail?.takeIf { it.isNotBlank() }, addedMs = System.currentTimeMillis(),
                video = true, videoId = pick.videoId, channel = pick.channel, channelId = pick.channelId?.takeIf { it.isNotBlank() },
                durationSec = pick.durationSec.coerceAtLeast(0), height = pick.source.height)
            val row = SavedVod(view, videoUid(pick.videoId), null, null, null, folder, catalog = pick.source)
            // Trying a failed one again in another quality: what it had downloaded doesn't fit the new files.
            store.read().items.firstOrNull { it.matches(row) && it.view.status == VodDownloadStatus.FAILED }?.let { old ->
                if ((old.catalog as? CatalogDownloadSource.YouTube)?.height != pick.source.height)
                    runCatching { VodDownloadFiles(context, old.destination.id).cleanVideoParts(old) }
            }
            queue(profileId, row)
            null
        } catch (e: CancellationException) { throw e }
        catch (e: VodDownloadError) { e.displayMessage(context) }
        catch (_: Exception) { text(R.string.iptv_od_err_queue) }
    }

    /** Adds a Music song to the downloads; null when it was added (or already is), else what went wrong. */
    internal suspend fun enqueue(profileId: Int, pick: SongDownloadPick): String? = withContext(Dispatchers.IO) {
        try {
            if (!current(profileId) || pick.videoId.isBlank()) return@withContext text(R.string.iptv_od_dl_unavailable)
            val folder = store.read().songDestination ?: return@withContext text(R.string.iptv_od_err_choose_folder)
            // Songs with an album are saved in that album's own folder ("Artist - Album"; see VodDownloadFiles).
            val fileTitle = listOf(pick.artist, pick.album, pick.title).filter { it.isNotBlank() }.distinct().joinToString(" - ")
            val view = VodDownload(UUID.randomUUID().toString(), fileTitle.ifBlank { pick.title }, folderLabel = folder.label,
                show = pick.title, poster = pick.thumbnail?.takeIf { it.isNotBlank() }, addedMs = System.currentTimeMillis(),
                videoId = pick.videoId, song = true, artist = pick.artist, album = pick.album,
                albumId = pick.albumId?.takeIf { it.isNotBlank() }, songData = pick.songData)
            queue(profileId, SavedVod(view, songUid(pick.videoId), null, null, null, folder, catalog = pick.source))
            null
        } catch (e: CancellationException) { throw e }
        catch (e: VodDownloadError) { e.displayMessage(context) }
        catch (_: Exception) { text(R.string.iptv_od_err_queue) }
    }

    private fun queue(profileId: Int, row: SavedVod) {
        var queued = false
        store.edit { lib ->
            if (!current(profileId)) throw VodDownloadError(R.string.iptv_od_err_switch_profile)
            val prior = lib.items.firstOrNull { it.matches(row) }
            if (prior != null && prior.view.status != VodDownloadStatus.FAILED) return@edit lib
            queued = true
            // A newly selected catalog source can replace an expired link for the same video.
            if (prior != null) return@edit lib.replace(prior.view.id) {
                it.copy(catalog = row.catalog, view = if (it.view.video) it.view.copy(height = row.view.height) else it.view).queued()
            }
            lib.copy(items = lib.items + row)
        }
        if (queued) start(profileId)
    }

    private fun category(item: VodItem) = "${item.kind.key}:${item.playlistId}:${item.categoryId}"
    private fun visible(playlist: String, category: String, user: LiveUserState, pinEnabled: Boolean) =
        playlist !in user.hiddenPlaylists && category !in user.vodHiddenCategories &&
            !(pinEnabled && "vod:$category" in user.lockedGroups)

    internal suspend fun canSave(item: VodItem) =
        visible(item.playlistId, category(item), prefs.userState.first(), ParentalControls.enabled(prefs.settings.first())) &&
            !repository.isAdult(item)

    internal suspend fun downloadSize(profileId: Int, item: VodItem, episode: VodEpisode?): VodDownloadSize? =
        withContext(Dispatchers.IO) {
            if (!current(profileId) || !canSave(item) || (item.kind == VodKind.SERIES) != (episode != null))
                return@withContext null
            if (episode != null && episode.playlistId.isNotEmpty() && episode.playlistId != item.playlistId)
                return@withContext null
            val source = downloadSource(item) ?: return@withContext null
            val url = if (episode == null) repository.movieUrl(item) else repository.episodeUrl(episode)
            if (url == null || vodIsManifest(url, "") || !current(profileId)) return@withContext null

            val exact = exactSize(profileId) { fileTarget(source, url, probeMimeType = false) }
            if (!current(profileId)) return@withContext null
            if (exact != null) return@withContext VodDownloadSize(exact, estimated = false)
            val estimate = if (episode == null) repository.cachedMovieSizeEstimate(item) else episode.tech?.estimatedBytes
            estimate?.takeIf { it > 0 }?.let { VodDownloadSize(it, estimated = true) }
        }

    internal suspend fun downloadSize(profileId: Int, pick: CatalogDownloadPick): VodDownloadSize? =
        withContext(Dispatchers.IO) {
            if (!current(profileId) || pick.videoId.isBlank()) return@withContext null
            val source = catalogDownloadSource(pick.stream) ?: return@withContext null
            // Checking the size should not add anything to the viewer's debrid account.
            val http = when (source) {
                is CatalogDownloadSource.Http -> source
                is CatalogDownloadSource.Debrid, is CatalogDownloadSource.Torrent ->
                    directDebrid.cachedPlayableStream(pick.stream, pick.season, pick.episode)
                    ?.url?.let { catalogDirectDownload(it, emptyMap()) }
                is CatalogDownloadSource.YouTube, is CatalogDownloadSource.Song -> null
            }
            val exact = http?.let { exactSize(profileId) { fileTarget(it) } }
            if (!current(profileId)) return@withContext null
            if (exact != null) return@withContext VodDownloadSize(exact, estimated = false)
            // Debrid results may advertise a pack size until the provider selects an individual file.
            (if (source is CatalogDownloadSource.Http) pick.stream.behaviorHints?.videoSize else null)
                ?.takeIf { it > 0 }?.let { VodDownloadSize(it, estimated = true) }
        }

    private suspend fun exactSize(profileId: Int, targetForSize: suspend () -> FileTarget): Long? =
        withTimeoutOrNull(DOWNLOAD_SIZE_TIMEOUT_MS) {
            try {
                targetForSize().use { target ->
                    if (!current(profileId)) return@use null
                    probeVodFileSize(target.httpCalls, target.url, target.userAgent, LiveTvRepository.DEFAULT_UA, target.headers)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }

    private suspend fun downloadSource(item: VodItem): PlaylistSource? =
        prefs.currentPlaylists().firstOrNull { it.id == item.playlistId && it.enabled && it.importVod }

    private inner class FileTarget(
        val url: String,
        val userAgent: String,
        private val portal: StalkerPlayback? = null,
        val headers: Map<String, String> = emptyMap(),
    ) : Closeable {
        val refreshable: Boolean get() = portal != null
        val httpCalls: Call.Factory get() = portal?.policy?.mediaCalls() ?: calls
        override fun close() { portal?.policy?.retire() }
    }

    private suspend fun fileTarget(source: PlaylistSource, url: String, probeMimeType: Boolean): FileTarget {
        val locator = StalkerPlaybackLocator.decode(url)
        val portal = locator?.let { stalker.prepare(it.sourceId, it.stream, probeMimeType) }
        return FileTarget(portal?.url ?: url, source.effectiveUserAgent.ifBlank { LiveTvRepository.DEFAULT_UA }, portal)
    }

    private fun fileTarget(source: CatalogDownloadSource.Http): FileTarget {
        val checked = catalogDirectDownload(source.url, source.headers) ?: throw VodDownloadError(R.string.iptv_od_err_direct_only)
        return FileTarget(checked.url, LiveTvRepository.DEFAULT_UA, headers = checked.headers)
    }

    private suspend fun catalogTarget(source: CatalogDownloadSource, season: Int?, episode: Int?): FileTarget =
        when (source) {
            is CatalogDownloadSource.Http -> fileTarget(source)
            is CatalogDownloadSource.Debrid, is CatalogDownloadSource.Torrent -> {
                val stream = (source as CatalogDownloadSource.Resolved).stream()
                val result = directDebrid.resolveToPlayableStream(stream, season, episode, forceRefresh = true)
                val url = (result as? DirectDebridPlayableResult.Success)?.stream?.url
                    ?: throw VodDownloadError(R.string.iptv_od_err_debrid_open)
                val direct = catalogDirectDownload(url, emptyMap()) ?: throw VodDownloadError(R.string.iptv_od_err_direct_only)
                fileTarget(direct)
            }
            // Saved by [transferVideo] / [transferSong], never opened here.
            is CatalogDownloadSource.YouTube, is CatalogDownloadSource.Song -> throw VodDownloadError(R.string.iptv_od_err_direct_only)
        }

    private fun start(profile: Int) {
        try {
            ContextCompat.startForegroundService(context, Intent(context, VodDownloadService::class.java).putExtra("profile", profile))
        } catch (error: RuntimeException) {
            store.edit { lib -> lib.copy(items = lib.items.map { row ->
                if (row.view.status == VodDownloadStatus.QUEUED) row.failed(text(R.string.iptv_od_err_open_retry)) else row
            }) }
            throw error
        }
    }

    /** Space left in the download folder (null when it isn't set, isn't connected or can't say). */
    suspend fun freeBytes(profileId: Int): Long? = withContext(Dispatchers.IO) {
        val folder = (if (current(profileId)) store.read().folder else null) ?: return@withContext null
        runCatching { VodDownloadFiles(context, folder.id).freeBytes() }.getOrNull()
    }

    suspend fun retry(profileId: Int, id: String): String? = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext text(R.string.iptv_od_err_switch_profile)
        try {
            val lib = store.edit { it.replace(id) { row ->
                if (row.view.status == VodDownloadStatus.FAILED) row.queued() else row
            } }
            if (lib.items.any { it.view.id == id && it.view.status == VodDownloadStatus.QUEUED }) start(profileId)
            null
        } catch (_: Exception) { text(R.string.iptv_od_err_restart) }
    }

    suspend fun playbackUri(profileId: Int, id: String): Uri? = playback(profileId, id)?.uri

    /** A saved download to play, with what the player needs to save its place (Continue Watching, resume). */
    suspend fun playback(profileId: Int, id: String): VodDownloadPlay? = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext null
        val row = store.read().items.firstOrNull { it.view.id == id && it.view.status == VodDownloadStatus.COMPLETE }
            ?: return@withContext null
        playbackOf(profileId, row)
    }

    /**
     * The saved copy of an On Demand title (for series, of that episode), if it has finished
     * downloading for the profile in use, so Continue Watching resumes from the file.
     */
    suspend fun savedCopy(uid: String, season: Int?, episode: Int?): VodDownloadPlay? = withContext(Dispatchers.IO) {
        if (!profiles.activeProfileReady.value) return@withContext null
        val profileId = profiles.activeProfileId.value
        val row = runCatching { store.read().items }.getOrDefault(emptyList()).firstOrNull {
            it.catalog == null && it.uid == uid && it.view.status == VodDownloadStatus.COMPLETE &&
                (it.episodeId == null || (it.season == season && it.number == episode))
        } ?: return@withContext null
        playbackOf(profileId, row)
    }

    private suspend fun playbackOf(profileId: Int, row: SavedVod): VodDownloadPlay? {
        if (!visible(row.view.playlist, row.view.category, prefs.userState.first(), ParentalControls.enabled(prefs.settings.first())))
            return null
        val uri = runCatching {
            VodDownloadFiles(context, row.destination.id).playbackUri(row) { current(profileId) }
        }.getOrNull() ?: return null
        VodDownloadPlayback.mark(uri)
        val shown = row.view.shown()
        val season = row.season ?: shown.season
        val episode = row.number ?: shown.episode
        val series = if (row.catalog == null) row.episodeId != null || shown.series else episode != null || shown.series
        val contentId = if (row.catalog is CatalogDownloadSource.YouTube || row.catalog is CatalogDownloadSource.Song) null else if (row.catalog == null) {
            // Adult titles are never saved (as when played from On Demand).
            val adult = runCatching { repository.itemByUid(row.uid)?.let { repository.isAdult(it) } }.getOrNull() == true
            if (adult) null else VodHomeIds.metaId(row.uid)
        } else {
            row.metaId ?: if (series && episode != null) {
                row.uid.removeSuffix(if (season != null) ":$season:$episode" else ":$episode").takeIf { it != row.uid }
            } else row.uid
        }
        val videoId = when {
            contentId == null -> null
            row.catalog != null -> row.uid
            series && season != null && episode != null -> "$contentId:$season:$episode"
            else -> contentId
        }
        return VodDownloadPlay(
            uri = uri, title = row.view.title, contentId = contentId,
            contentType = if (series) "series" else "movie",
            contentName = OnDemandDatabase.displayTitle(shown.show), videoId = videoId,
            season = if (series) season else null, episode = if (series) episode else null,
            episodeTitle = shown.episodeName.takeIf { series && it.isNotBlank() },
            poster = row.view.poster ?: row.view.still,
        )
    }

    /** Whether any of [ids] is in a folder that can't be reached now, so removing it can't delete its file. */
    suspend fun anyUnreachable(profileId: Int, ids: Collection<String>): Boolean = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext false
        val wanted = ids.toSet()
        runCatching { store.read().items }.getOrDefault(emptyList())
            .filter { it.view.id in wanted && it.extension.isNotEmpty() }
            .map { it.destination.id }.distinct().any { !VodDownloadFiles.reachable(context, it) }
    }

    /**
     * Deletes a download's file and takes it off the list. When its folder can't be reached (the
     * drive was unplugged, formatted or replaced) it only leaves the list. False = the folder is
     * there but the file couldn't be deleted, so it stays listed.
     */
    suspend fun remove(profileId: Int, id: String): Boolean = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext false
        try {
            val row = store.edit { lib -> lib.replace(id) {
                if (it.view.status in pending) it.failed(text(R.string.iptv_od_err_canceled)) else it
            } }.items.firstOrNull { it.view.id == id } ?: return@withContext true
            activeCalls[id]?.cancel()
            // An in-progress transfer owns its temporary file until it has finished closing it.
            // Never wait on an unrelated movie.
            val lock = fileLocks.getOrPut(id) { Mutex() }
            lock.withLock {
                // A move may have finished while this waited: remove the file where it is now.
                val now = store.read().items.firstOrNull { it.view.id == id } ?: row
                if (now.extension.isNotEmpty()) try {
                    VodDownloadFiles(context, now.destination.id).clean(now,
                        includeSaved = now.view.status == VodDownloadStatus.COMPLETE || now.publishingBytes > 0)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (VodDownloadFiles.reachable(context, now.destination.id)) throw e
                }
                store.edit { lib -> lib.copy(items = lib.items.filterNot { it.view.id == id }) }
            }
            fileLocks.remove(id, lock)
            true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { false }
    }

    // ---------------------------------------------------------------- moving downloads

    private val _move = kotlinx.coroutines.flow.MutableStateFlow<VodMoveProgress?>(null)
    val move: StateFlow<VodMoveProgress?> = _move
    @Volatile private var stopMoveAsked = false
    private class MoveStopped : IOException("Move stopped")

    /** The folder can be used to save into right now (its drive plugged in, access still given). */
    suspend fun checkFolder(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { VodDownloadFiles(context, id).checkWritable() }.isSuccess
    }

    private fun connected(id: String) = runCatching { VodDownloadFiles(context, id) }.isSuccess

    /** Saved downloads whose folder isn't reachable now (a drive or stick that isn't plugged in). */
    suspend fun disconnected(profileId: Int): Set<String> = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext emptySet()
        val rows = runCatching { store.read().items }.getOrDefault(emptyList())
            .filter { it.view.status == VodDownloadStatus.COMPLETE }
        val reachable = rows.map { it.destination.id }.distinct().associateWith { connected(it) }
        rows.filter { reachable[it.destination.id] != true }.map { it.view.id }.toSet()
    }

    /**
     * Places [ids] can be moved to: where new downloads go, folders other downloads are in, and
     * drive folders picked before. Each once, only those plugged in now, without the folder all of
     * them are already in.
     */
    suspend fun moveTargets(profileId: Int, ids: Collection<String>): List<VodDownloadFolder> = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext emptyList()
        val lib = runCatching { store.read() }.getOrNull() ?: return@withContext emptyList()
        val from = lib.items.filter { it.view.id in ids }.map { it.destination.id }.toSet()
        val places = LinkedHashMap<String, VodDownloadFolder>()
        lib.folder?.let { places[it.id] = it }
        lib.items.forEach { places.putIfAbsent(it.destination.id, it.destination) }
        VodNetworkStorage.choice(context)?.let { places.putIfAbsent(it.id, it) }
        val drives = com.nuvio.tv.livetv.record.DriveFolders.drives(context)
        com.nuvio.tv.livetv.record.DriveFolders.saved(context).forEach { f ->
            val drive = drives.firstOrNull { it.id == f.drive } ?: return@forEach
            val name = if (drive.primary) text(R.string.iptv_od_move_this_device) else drive.label
            places.putIfAbsent(f.id, VodDownloadFolder(f.id, if (f.path.isEmpty()) name else "$name › ${f.path}"))
        }
        places.values.filter { (from.size != 1 || it.id !in from) && connected(it.id) }
    }

    /** Starts moving [ids] (saved ones only) to [target]. A problem found before starting, or null. */
    suspend fun startMove(profileId: Int, ids: Collection<String>, target: VodDownloadFolder): String? = withContext(Dispatchers.IO) {
        if (!current(profileId)) return@withContext text(R.string.iptv_od_err_switch_profile)
        if (_move.value != null) return@withContext text(R.string.iptv_od_move_busy)
        val rows = store.read().items.filter {
            it.view.id in ids && it.view.status == VodDownloadStatus.COMPLETE && it.extension.isNotEmpty() && it.destination.id != target.id
        }
        if (rows.isEmpty()) return@withContext text(R.string.iptv_od_move_nothing, target.label)
        val dst = try { VodDownloadFiles(context, target.id).also { it.checkWritable() } }
            catch (_: Exception) { return@withContext text(R.string.iptv_od_move_not_connected, target.label) }
        val sizes = rows.associate { row ->
            row.view.id to (runCatching { VodDownloadFiles(context, row.destination.id).let { f -> f.saved(row)?.let(f::size) } }.getOrNull() ?: -1L)
        }
        val movable = rows.filter { (sizes[it.view.id] ?: -1L) >= 0 }
        if (movable.isEmpty()) return@withContext text(R.string.iptv_od_move_source_missing, rows.first().view.folderLabel)
        val total = movable.sumOf { sizes.getValue(it.view.id) }
        dst.freeBytes()?.let { free ->
            if (total + MOVE_SPARE_BYTES > free) return@withContext text(R.string.iptv_od_move_no_space,
                com.nuvio.tv.livetv.record.RecordingStorage.sizeLabel(context, total), target.label,
                com.nuvio.tv.livetv.record.RecordingStorage.sizeLabel(context, free))
        }
        if (dst.fileSizeLimited()) {
            val big = movable.filter { sizes.getValue(it.view.id) >= FAT32_MAX_FILE }
            if (big.size == 1) return@withContext text(R.string.iptv_od_move_too_big_one, big.first().view.title, target.label)
            if (big.size > 1) return@withContext text(R.string.iptv_od_move_too_big_n, big.size, target.label)
        }
        stopMoveAsked = false
        _move.value = VodMoveProgress(target.label, movable.first().view.title, 0, movable.size, 0, total)
        io.launch { runMove(profileId, movable, sizes, target) }
        null
    }

    /** Stops a move: the download being copied stays where it was; ones already moved stay moved. */
    fun stopMove() {
        if (_move.value == null) return
        stopMoveAsked = true
        _move.value = _move.value?.copy(stopping = true)
    }

    private suspend fun runMove(profileId: Int, rows: List<SavedVod>, sizes: Map<String, Long>, target: VodDownloadFolder) {
        var moved = 0
        var copied = 0L
        var stopped = false
        var problem: String? = null
        try {
            for (row in rows) {
                if (stopMoveAsked) { stopped = true; break }
                _move.value = _move.value?.copy(title = row.view.title, done = moved, bytes = copied)
                val start = copied
                val lock = fileLocks.getOrPut(row.view.id) { Mutex() }
                val ok = try {
                    lock.withLock { moveOne(profileId, row, target) { b -> _move.value = _move.value?.copy(bytes = start + b) } }
                } catch (_: MoveStopped) { stopped = true; false }
                if (stopped) break
                copied = start + (sizes[row.view.id] ?: 0L)
                if (ok) moved++
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            problem = (e as? VodDownloadError)?.displayMessage(context) ?: e.message ?: text(R.string.iptv_od_err_interrupted)
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Moving downloads to ${target.label} stopped: ${e.javaClass.simpleName}")
        } finally {
            _move.value = null
            stopMoveAsked = false
        }
        val n = rows.size
        com.nuvio.tv.livetv.record.LiveTvNotice.show(when {
            problem != null -> text(R.string.iptv_od_move_failed, problem, moved, n)
            stopped && moved == 0 -> text(R.string.iptv_od_move_stopped_none)
            stopped -> text(R.string.iptv_od_move_stopped, moved, n, target.label)
            moved == 1 && n == 1 -> text(R.string.iptv_od_move_done_one, rows.first().view.title, target.label)
            else -> text(R.string.iptv_od_move_done_n, moved, target.label)
        })
    }

    /** Copies one saved download into [target], then switches it there and removes the old file. */
    private fun moveOne(profileId: Int, row: SavedVod, target: VodDownloadFolder, onBytes: (Long) -> Unit): Boolean {
        val id = row.view.id
        val now = store.read().items.firstOrNull { it.view.id == id && it.view.status == VodDownloadStatus.COMPLETE }
            ?: return false
        if (now.destination.id == target.id) return false
        val src = VodDownloadFiles(context, now.destination.id)
        val srcUri = src.saved(now) ?: throw VodDownloadError(R.string.iptv_od_move_file_missing, now.view.title)
        val size = src.size(srcUri)
        val dst = VodDownloadFiles(context, target.id)
        val there = now.copy(destination = target, view = now.view.copy(folderLabel = target.label))
        val existing = dst.saved(there)
        // A copy left complete by a move that was cut off after the file was finished: use it.
        if (existing == null || dst.size(existing) != size) {
            dst.clean(there, includeSaved = existing != null)
            val part = dst.createPart(there)
            var finished = false
            try {
                val fileSizeLimited = dst.fileSizeLimited()
                src.input(srcUri).use { input ->
                    dst.output(part).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var written = 0L
                        var unsynced = 0L
                        var lastUpdate = 0L
                        while (true) {
                            if (stopMoveAsked) throw MoveStopped()
                            val read = input.read(buffer)
                            if (read < 0) break
                            try { output.write(buffer, 0, read) } catch (e: IOException) {
                                if (fileSizeLimited && written + read >= FAT32_MAX_FILE) throw VodDownloadError(R.string.iptv_od_move_too_big_one, now.view.title, target.label)
                                throw e
                            }
                            written += read
                            unsynced += read
                            // Progress follows the drive, not data waiting in memory to be written.
                            if (unsynced >= MOVE_SYNC_BYTES) {
                                output.flush()
                                (output as? java.io.FileOutputStream)?.fd?.let { runCatching { it.sync() } }
                                unsynced = 0
                            }
                            if (SystemClock.elapsedRealtime() - lastUpdate >= 500) {
                                onBytes(written)
                                lastUpdate = SystemClock.elapsedRealtime()
                            }
                        }
                        output.flush()
                        (output as? java.io.FileOutputStream)?.fd?.let { runCatching { it.sync() } }
                        onBytes(written)
                    }
                }
                if (dst.size(part) != size) throw VodDownloadError(R.string.iptv_od_move_copy_check, now.view.title)
                dst.publish(there, part)
                finished = true
            } finally {
                if (!finished) runCatching { dst.clean(there, includeSaved = false) }
            }
        }
        val lib = store.edit { l -> l.replace(id) { r ->
            if (r.view.status == VodDownloadStatus.COMPLETE && r.destination.id == now.destination.id)
                r.copy(destination = target, view = r.view.copy(folderLabel = target.label)) else r
        } }
        if (lib.items.none { it.view.id == id && it.destination.id == target.id }) {
            // Removed while it was copying: the new copy goes too.
            runCatching { dst.clean(there, includeSaved = true) }
            return false
        }
        runCatching { src.clean(now, includeSaved = true) }.onFailure {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Moved download: old copy couldn't be removed (${it.javaClass.simpleName})")
        }
        return true
    }

    private val fileLocks = ConcurrentHashMap<String, Mutex>()
    private fun current(profile: Int) = profiles.activeProfileReady.value && profiles.activeProfileId.value == profile

    internal suspend fun drain(profile: Int) = withContext(Dispatchers.IO) {
        profiles.activeProfileReady.first { it }
        transferLock.withLock {
            while (true) {
                currentCoroutineContext().ensureActive()
                val row = store.read().items.firstOrNull { it.view.status in pending } ?: break
                try {
                    fileLocks.getOrPut(row.view.id) { Mutex() }.withLock {
                        val job = currentCoroutineContext()
                        fun pendingRow(): SavedVod {
                            job.ensureActive()
                            return store.read().items.firstOrNull { it.view.id == row.view.id && it.view.status in pending }
                                ?: throw VodDownloadError(R.string.iptv_od_err_canceled)
                        }
                        retryVodTransfer(check = { pendingRow() }, report = ::reportDownload) {
                            transfer(pendingRow())
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    reportDownload("failed: " + ((e as? IOException)?.vodReason() ?: "source or storage unavailable"))
                    val message = when (e) {
                        is VodDownloadError -> e.displayMessage(context)
                        is VodHttpFailure -> text(if (e.rejectedLink) R.string.iptv_od_err_link else R.string.iptv_od_err_http, e.code)
                        is VodReadFailure -> text(R.string.iptv_od_err_transfer)
                        is VodWriteFailure -> text(R.string.iptv_od_err_write)
                        else -> text(R.string.iptv_od_err_interrupted)
                    }
                    store.edit { lib -> lib.replace(row.view.id) {
                        if (it.view.status in pending) it.failed(message) else it
                    } }
                }
            }
        }
    }

    // Only fixed labels and counts. Never include titles, paths, URLs, validators or exception messages.
    private fun reportDownload(detail: String) = LiveTvLoadReport.add("Video download: $detail")

    private suspend fun transfer(row: SavedVod) {
        val id = row.view.id
        fun checkRunning() {
            if (store.read().items.none { it.view.id == id && it.view.status in pending })
                throw VodDownloadError(R.string.iptv_od_err_changed)
        }
        checkRunning()
        val files = VodDownloadFiles(context, row.destination.id)
        // Android may kill the service between the filesystem rename and the durable library update.
        if (row.publishingBytes > 0) files.saved(row)?.let { uri ->
            if (files.size(uri) != row.publishingBytes) throw VodDownloadError(R.string.iptv_od_err_file_changed)
            store.edit { lib -> lib.replace(id) { if (it.view.status in pending) it.complete(row.publishingBytes) else it } }
            return
        }
        val existing = row.validator?.let { files.partial(row) }
        val resume = existing?.let { uri ->
            val size = files.resumeOffset(uri)
            val validator = checkNotNull(row.validator)
            if (size in 1 until validator.total) VodResume(validator, size) else null
        }
        store.edit { it.replace(id) { r -> if (r.view.status in pending)
            r.copy(publishingBytes = 0, view = r.view.copy(status = VodDownloadStatus.DOWNLOADING)) else r } }
        checkRunning()
        val catalog = row.catalog
        if (catalog is CatalogDownloadSource.YouTube) return transferVideo(row, catalog, files, ::checkRunning)
        if (catalog is CatalogDownloadSource.Song) return transferSong(row, catalog, files, ::checkRunning)
        val item = if (catalog == null) {
            repository.itemByUid(row.uid) ?: throw VodDownloadError(R.string.iptv_od_err_not_in_playlist)
        } else null
        val target = if (catalog != null) catalogTarget(catalog, row.season, row.number) else playlistTarget(row, checkNotNull(item))
        try {
            openVodFile(target.httpCalls, target.url, target.userAgent, LiveTvRepository.DEFAULT_UA, target.headers, resume) { call ->
                activeCalls[id] = call
                checkRunning()
            }.use { response ->
                if (response.code != 200 && response.code != 206) throw VodHttpFailure(
                    response.code, catalog is CatalogDownloadSource.Resolved || target.refreshable,
                    response.header("Retry-After") != null,
                )
                val offset = if (response.code == 206) checkNotNull(resume).offset else 0L
                val body = response.body
                val total = if (offset > 0) checkNotNull(resume).validator.total else body.contentLength()
                val mime = response.header("Content-Type").orEmpty()
                if (vodIsManifest(response.request.url.encodedPath, mime)) throw VodDownloadError(R.string.iptv_od_err_direct_only)
                val ext = if (offset > 0) row.extension else {
                    val prefix = vodRead {
                        body.source().peek().use { peek ->
                            peek.request(512)
                            peek.readByteArray(minOf(512L, peek.buffer.size))
                        }
                    }
                    vodFileExtension(prefix) ?: throw VodDownloadError(R.string.iptv_od_err_direct_only)
                }
                if (total < 0 && (ext == "ts" || response.protocol == okhttp3.Protocol.HTTP_1_1 &&
                        !response.header("Transfer-Encoding").equals("chunked", true)))
                    throw VodDownloadError(R.string.iptv_od_err_no_end)
                val validator = response.vodValidator(total)
                val staged = row.copy(extension = ext, validator = validator)
                checkRunning()
                // Keep the old partial until a replacement actually supplies a valid video header.
                if (offset == 0L && row.extension.isNotEmpty()) files.clean(row, includeSaved = false)
                store.edit { lib -> lib.replace(id) { it.copy(extension = ext, validator = validator,
                    view = it.view.copy(bytes = offset, total = total)) } }
                reportDownload("HTTP ${response.code}, start $offset of $total bytes, resumable=${validator != null}")
                var published = false
                try {
                    val part = if (offset > 0) checkNotNull(existing) else files.createPart(staged)
                    var lastUpdate = 0L
                    val bytes = try {
                        val stream = if (offset > 0) files.append(part, offset) else files.output(part)
                        stream.use { output ->
                            offset + copyVodVideo(body.byteStream(), output, total - offset) { written ->
                                if (SystemClock.elapsedRealtime() - lastUpdate >= 500) {
                                    checkRunning()
                                    store.progress(id, offset + written, total)
                                    lastUpdate = SystemClock.elapsedRealtime()
                                }
                            }
                        }
                    } catch (e: IOException) {
                        if (e is VodReadFailure || e is VodDownloadError) throw e
                        throw VodWriteFailure(e)
                    }
                    checkRunning()
                    if ((offset > 0 || VodNetworkStorage.isNetwork(row.destination.id)) && files.size(part) != bytes)
                        throw VodDownloadError(R.string.iptv_od_err_file_changed)
                    files.verifyVideo(part)
                    checkRunning()
                    if (item != null && repository.isAdult(item)) throw VodDownloadError(R.string.iptv_od_dl_unavailable)
                    if (files.saved(staged) != null) throw VodDownloadError(R.string.iptv_od_err_exists)
                    store.edit { lib -> lib.replace(id) { it.copy(publishingBytes = bytes) } }
                    files.publish(staged, part)
                    published = true
                    val lib = store.edit { it.replace(id) { r ->
                        if (r.view.status != VodDownloadStatus.DOWNLOADING) r
                        else r.complete(bytes)
                    } }
                    if (lib.items.none { it.view.id == id && it.view.status == VodDownloadStatus.COMPLETE })
                        throw IOException("Download canceled before publication")
                } catch (e: Exception) {
                    val interrupted = !published &&
                        (e is VodReadFailure || e is VodWriteFailure || e is CancellationException)
                    if (interrupted) {
                        val saved = runCatching { files.partial(staged)?.let(files::size) }.getOrNull()
                        reportDownload("interrupted after ${saved ?: -1} of $total bytes")
                        if (validator != null && saved != null && saved in 1 until total) {
                            store.edit { lib -> lib.replace(id) { it.copy(view = it.view.copy(bytes = saved)) } }
                        }
                    }
                    if (!interrupted || validator == null) {
                        runCatching { files.clean(staged, includeSaved = published) }
                    }
                    throw e
                }
            }
        } finally {
            activeCalls.remove(id)
            target.close()
        }
    }

    private suspend fun playlistTarget(row: SavedVod, item: VodItem): FileTarget {
        // Shared downloads: the profile in use now may hide this playlist; only adult titles are refused.
        if (repository.isAdult(item)) throw VodDownloadError(R.string.iptv_od_dl_unavailable)
        val source = downloadSource(item) ?: throw VodDownloadError(R.string.iptv_od_err_playlist_gone)
        val url = if (row.episodeId == null) repository.movieUrl(item) else {
            repository.info(item)?.episodes?.firstOrNull { it.id == row.episodeId && it.season == row.season && it.episode == row.number }
                ?.let { repository.episodeUrl(it) }
        } ?: throw VodDownloadError(R.string.iptv_od_err_not_listed)
        return fileTarget(source, url, probeMimeType = true)
    }

    /**
     * A NuTube video: YouTube's picture file and sound file are each downloaded next to where the video
     * will be saved (picking up where they stopped), then put together into one MP4 and given its name.
     */
    private suspend fun transferVideo(row: SavedVod, source: CatalogDownloadSource.YouTube, files: VodDownloadFiles, checkRunning: () -> Unit) {
        val id = row.view.id
        val staged = row.copy(extension = "mp4")
        if (row.extension != "mp4") store.edit { lib -> lib.replace(id) { it.copy(extension = "mp4") } }
        val known = source.video.bytes + source.audio.bytes
        val total = if (source.video.bytes > 0 && source.audio.bytes > 0) known else -1L
        reportDownload("video ${source.height}p, ${if (total > 0) "known" else "unknown"} size")
        val picture = fetchVideoPart(staged, files, VodDownloadFiles.VIDEO_PART, source.video, source.userAgent, 0L, total, checkRunning)
        val sound = fetchVideoPart(staged, files, VodDownloadFiles.AUDIO_PART, source.audio, source.userAgent, picture, total, checkRunning)
        val bytesIn = picture + sound
        store.progress(id, bytesIn, bytesIn)
        checkRunning()
        // A part left by an earlier try that stopped while joining the two files.
        files.partial(staged)?.let { files.deleteNamed(it) }
        val part = files.createPart(staged)
        var published = false
        try {
            val video = checkNotNull(files.streamPart(staged, VodDownloadFiles.VIDEO_PART))
            val audio = checkNotNull(files.streamPart(staged, VodDownloadFiles.AUDIO_PART))
            try {
                VodVideoMux.join(context, files, video, audio, part, checkRunning)
            } catch (e: CancellationException) { throw e }
            catch (e: VodDownloadError) { throw e }
            catch (e: IOException) { throw VodWriteFailure(e) }
            catch (_: Exception) { throw VodDownloadError(R.string.iptv_od_err_verify) }
            checkRunning()
            files.verifyVideo(part)
            val bytes = files.size(part)
            if (bytes <= 0) throw VodDownloadError(R.string.iptv_od_err_verify)
            if (files.saved(staged) != null) throw VodDownloadError(R.string.iptv_od_err_exists)
            store.edit { lib -> lib.replace(id) { it.copy(publishingBytes = bytes) } }
            files.publish(staged, part)
            published = true
            runCatching { files.cleanVideoParts(staged) }
            val lib = store.edit { it.replace(id) { r ->
                if (r.view.status != VodDownloadStatus.DOWNLOADING) r else r.complete(bytes)
            } }
            if (lib.items.none { it.view.id == id && it.view.status == VodDownloadStatus.COMPLETE })
                throw IOException("Download canceled before publication")
        } catch (e: Exception) {
            // The two downloaded files stay for another try; only the half-joined one goes.
            if (!published) runCatching { files.partial(staged)?.let { files.deleteNamed(it) } }
            else runCatching { files.clean(staged, includeSaved = true) }
            throw e
        }
    }

    /** A Music song: its one sound file is downloaded (picking up where it stopped), checked and given its name. */
    private suspend fun transferSong(row: SavedVod, source: CatalogDownloadSource.Song, files: VodDownloadFiles, checkRunning: () -> Unit) {
        val id = row.view.id
        val ext = source.extension.ifBlank { "m4a" }
        val staged = row.copy(extension = ext)
        if (row.extension != ext) store.edit { lib -> lib.replace(id) { it.copy(extension = ext) } }
        val total = source.audio.bytes.takeIf { it > 0 } ?: -1L
        val bytes = fetchVideoPart(staged, files, VodDownloadFiles.AUDIO_PART, source.audio, source.userAgent, 0L, total, checkRunning)
        checkRunning()
        val part = checkNotNull(files.streamPart(staged, VodDownloadFiles.AUDIO_PART))
        var published = false
        try {
            files.verifyAudio(part)
            if (files.saved(staged) != null) throw VodDownloadError(R.string.iptv_od_err_exists)
            store.edit { lib -> lib.replace(id) { it.copy(publishingBytes = bytes) } }
            files.publishStream(staged, VodDownloadFiles.AUDIO_PART)
            published = true
            val lib = store.edit { it.replace(id) { r ->
                if (r.view.status != VodDownloadStatus.DOWNLOADING) r else r.complete(bytes)
            } }
            if (lib.items.none { it.view.id == id && it.view.status == VodDownloadStatus.COMPLETE })
                throw IOException("Download canceled before publication")
        } catch (e: Exception) {
            // A file that isn't a song goes; one that stopped halfway stays for another try.
            if (published) runCatching { files.clean(staged, includeSaved = true) }
            else if (e is VodDownloadError) runCatching { files.cleanVideoParts(staged) }
            throw e
        }
    }

    /**
     * Downloads one of a NuTube video's two files into its part ([kind]), a few megabytes per request (YouTube
     * slows down one long request), carrying on from what a part already holds. Returns the part's size.
     */
    private fun fetchVideoPart(
        row: SavedVod, files: VodDownloadFiles, kind: String, part: VideoStreamPart, userAgent: String,
        before: Long, total: Long, checkRunning: () -> Unit,
    ): Long {
        val id = row.view.id
        var size = part.bytes.takeIf { it > 0 } ?: -1L
        var uri = files.streamPart(row, kind)
        var offset = uri?.let { files.size(it) }?.coerceAtLeast(0L) ?: 0L
        if (uri != null && size > 0 && offset > size) { files.deleteNamed(uri); uri = null; offset = 0L }
        if (uri != null && size > 0 && offset == size) return offset
        var target: Uri = uri ?: files.createStreamPart(row, kind).also { offset = 0L }
        if (offset == 0L && files.size(target) > 0L) { files.deleteNamed(target); target = files.createStreamPart(row, kind) }
        val output = try {
            if (offset > 0) files.append(target, offset) else files.output(target)
        } catch (e: VodDownloadError) { throw e } catch (e: IOException) { throw VodWriteFailure(e) }
        var lastUpdate = 0L
        output.use { out ->
            while (size < 0 || offset < size) {
                checkRunning()
                val end = (if (size > 0) minOf(offset + VIDEO_CHUNK, size) else offset + VIDEO_CHUNK) - 1
                val request = okhttp3.Request.Builder().url(part.url)
                    .header("Range", "bytes=$offset-$end")
                    .apply { if (userAgent.isNotBlank()) header("User-Agent", userAgent) }
                    .build()
                val call = calls.newCall(request)
                activeCalls[id] = call
                try { vodRead { call.execute() }.use { r ->
                    // YouTube's links stop working after a few hours: looking it up again in NuTube is the way back.
                    if (r.code == 403 || r.code == 410) throw VodDownloadError(R.string.nutube_dl_err_expired)
                    // Asked past the end of a file whose size wasn't given: it's all here.
                    if (r.code == 416 && size < 0 && offset > 0) { size = offset; return@use }
                    val whole = r.code == 200
                    if (r.code != 206 && !(whole && offset == 0L)) throw VodHttpFailure(r.code, false, r.header("Retry-After") != null)
                    if (size < 0) size = r.header("Content-Range")?.substringAfter('/', "")?.toLongOrNull()
                        ?: if (whole) r.body.contentLength() else -1L
                    val expected = if (whole) size else end - offset + 1
                    val got = try {
                        copyVodVideo(r.body.byteStream(), out, expected) { written ->
                            if (SystemClock.elapsedRealtime() - lastUpdate >= 500) {
                                checkRunning()
                                val done = before + offset + written
                                store.progress(id, done, if (total > 0) total else -1L)
                                lastUpdate = SystemClock.elapsedRealtime()
                            }
                        }
                    } catch (e: IOException) {
                        if (e is VodReadFailure || e is VodDownloadError) throw e
                        throw VodWriteFailure(e)
                    }
                    if (got <= 0L) throw VodReadFailure(IOException("Empty answer"))
                    offset += got
                    if (whole) size = offset
                    Unit
                } } finally { activeCalls.remove(id, call) }
                // YouTube didn't say how big the file is: a short answer is its end.
                if (size < 0 && (offset % VIDEO_CHUNK) != 0L) size = offset
            }
            out.flush()
        }
        if (files.size(target) != offset) throw VodDownloadError(R.string.iptv_od_err_file_changed)
        return offset
    }

    internal fun interruptTransfers() { activeCalls.values.forEach { it.cancel() } }

    private fun SavedVod.queued() = copy(view = view.copy(status = VodDownloadStatus.QUEUED, error = null))
    private fun SavedVod.complete(bytes: Long) = copy(publishingBytes = 0, validator = null,
        view = view.copy(status = VodDownloadStatus.COMPLETE, bytes = bytes, total = bytes, error = null))
    private fun SavedVod.failed(message: String) = copy(view = view.copy(status = VodDownloadStatus.FAILED, error = message))
    private fun DownloadLibrary.replace(id: String, change: (SavedVod) -> SavedVod) =
        copy(items = items.map { if (it.view.id == id) change(it) else it })

    private companion object {
        val pending = setOf(VodDownloadStatus.QUEUED, VodDownloadStatus.DOWNLOADING)
        const val DOWNLOAD_SIZE_TIMEOUT_MS = 6_000L
        /** FAT32's largest file is one byte under 4 GiB. */
        const val FAT32_MAX_FILE = 4L * 1024 * 1024 * 1024 - 1
        const val MOVE_SPARE_BYTES = 64L * 1024 * 1024
        const val MOVE_SYNC_BYTES = 8L * 1024 * 1024
        /** How much of a NuTube video's file each request asks for. */
        const val VIDEO_CHUNK = 8L * 1024 * 1024
    }
}
