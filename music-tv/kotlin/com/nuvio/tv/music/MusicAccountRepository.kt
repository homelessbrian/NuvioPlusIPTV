/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicAccountRepository.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.content.Context
import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaItem
import com.nuvio.tv.youtube.YouTubeAccountScopes
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.music.bitchord.data.model.ShelfLayout
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** A playlist that lives on the signed-in YouTube Music account. */
data class MusicAccountPlaylist(
    val id: String,
    val title: String,
    val thumbnailUrl: String?,
    val count: Int? = null
)

/**
 * The signed-in half of the Music section.
 *
 * The catalogue browsing still comes from BitChord's InnerTube client. This repository only
 * bridges the account data the app's YouTube engine already fetches with the signed-in OAuth
 * token: the personalised Music home, Liked Music and the account's playlists. Sign-in itself
 * is the same TV device-code flow as the YouTube section.
 */
class MusicAccountRepositoryStore internal constructor(private val library: MusicRuntime) {
    private val TAG = "MusicAccount"
    private val CACHE_MS = 60_000L
    private val MAX_PAGES = 300

    private val scope = CoroutineScope(SupervisorJob(library.job) + Dispatchers.IO)
    /** Likes reach the account one at a time, in the order they were pressed. */
    private val likeOrder = Dispatchers.IO.limitedParallelism(1)
    private val groupItems = ConcurrentHashMap<String, MediaItem>()
    /** The playlist-list cards, so a private playlist can also be opened by its own group key. */
    private val playlistItems = ConcurrentHashMap<String, MediaItem>()

    @Volatile
    private var cachedGroups: List<MediaGroup> = emptyList()

    @Volatile
    private var cachedAt = 0L

    data class Library(
        val liked: List<Song>,
        val playlists: List<MusicAccountPlaylist>,
        val complete: Boolean = true
    )

    // The last library read from the account, kept on the device so Library opens at once.
    @Serializable
    private data class SavedSong(
        val videoId: String,
        val title: String,
        val artist: String,
        val thumbnailUrl: String? = null,
        val durationText: String? = null,
        val artistId: String? = null,
        val isVideo: Boolean = false
    )

    @Serializable
    private data class SavedPlaylist(val id: String, val title: String, val thumbnailUrl: String? = null)

    @Serializable
    private data class SavedLibrary(
        /** The account it was read from; null in copies saved before this was kept. */
        val account: String? = null,
        val liked: List<SavedSong> = emptyList(),
        val playlists: List<SavedPlaylist> = emptyList()
    )

    private val SAVED_FILE = "music_account_library.json"
    private val FRESH_MS = 10 * 60_000L
    private val savedJson = Json { ignoreUnknownKeys = true }

    /** When the library was last read from the account in this run (0 = needs reading). */
    @Volatile
    private var libraryAt = 0L

    /** True when the account's library was read a short while ago and nothing changed since. */
    fun isLibraryFresh(): Boolean =
        libraryAt != 0L && System.currentTimeMillis() - libraryAt < FRESH_MS

    private fun savedFile(): File? = appContext?.let { File(it.filesDir, library.name(SAVED_FILE)) }

    /** The copy saved by the last successful read of the account Music is showing, or null. */
    fun savedLibrary(): Library? = runCatching {
        val file = savedFile()?.takeIf { it.exists() } ?: return null
        val account = shownAccount ?: return null
        val saved = savedJson.decodeFromString(SavedLibrary.serializer(), file.readText())
        if (saved.account != account) {
            file.delete()
            return null
        }
        Library(
            liked = saved.liked.map {
                Song(
                    videoId = it.videoId,
                    title = it.title,
                    artist = it.artist,
                    thumbnailUrl = it.thumbnailUrl,
                    durationText = it.durationText,
                    artistId = it.artistId,
                    isVideo = it.isVideo
                )
            },
            playlists = saved.playlists.map { MusicAccountPlaylist(it.id, it.title, it.thumbnailUrl) }
        )
    }.getOrNull()

    /** The account Music is showing, as [keepSavedLibraryOf] was last told; null until then. */
    @Volatile
    private var shownAccount: String? = null

    internal fun saveLibrary(data: Library, account: String?) {
        val file = savedFile() ?: return
        runCatching {
            val saved = SavedLibrary(
                account = account,
                liked = data.liked.map {
                    SavedSong(it.videoId, it.title, it.artist, it.thumbnailUrl, it.durationText, it.artistId, it.isVideo)
                },
                playlists = data.playlists.map { SavedPlaylist(it.id, it.title, it.thumbnailUrl) }
            )
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(savedJson.encodeToString(saved))
            if (!temp.renameTo(file)) {
                file.delete()
                temp.renameTo(file)
            }
        }.onFailure { Log.w(TAG, "Could not save the music library", it) }
    }

    /** Drops the saved copy, after a sign-in, sign-out or account switch. */
    fun forgetSavedLibrary() {
        libraryAt = 0L
        shownAccount = null
        savedFile()?.let { runCatching { it.delete() } }
    }

    /** Music shows [account] now: its own saved copy is used, another account's is dropped when it is read. */
    fun keepSavedLibraryOf(account: String) {
        libraryAt = 0L
        shownAccount = account
    }

    @Volatile
    private var appContext: Context? = null

    @Synchronized
    fun init(context: Context) {
        appContext = context.applicationContext
        GlobalPreferences.instance(context.applicationContext)
        YouTubeServiceManager.instance()
    }

    fun isSignedIn(): Boolean =
        runCatching { service().signInService.isSigned }
            .getOrDefault(false)

    /** The account's personalised Music home, without the Liked Music row (Library shows it). */
    fun home(): Result<List<HomeShelf>> {
        val first = runCatching { loadHomeData() }
        if (first.isSuccess) {
            persistSession()
            return first
        }
        if (recoverSession()) {
            val retry = runCatching { loadHomeData() }
            if (retry.isSuccess) {
                persistSession()
                return retry
            }
        }
        return first
    }

    private fun loadHomeData(): List<HomeShelf> = loadGroups()
        .filterNot { it.isLikedGroup() }
        .mapNotNull { it.toHomeShelf() }
        .filter { it.items.isNotEmpty() }

    /** The playlist listing checks the selected account's auth before the raw LM request. */
    fun library(onFirstLikes: (List<Song>) -> Unit = {}): Result<Library> = runCatching {
        check(isSignedIn()) { "Not signed in to Music" }
        val account = shownAccount
        var likedCard: MediaItem? = null
        val result = readAccountLibrary(
            playlists = {
                val all = loadPlaylists()
                likedCard = all.firstOrNull { it.id == LIKED_MUSIC_ID }?.let { playlistItems[it.id] }
                all
            },
            playlist = { id -> service().contentService.getPlaylist(id)?.songs(onFirstLikes) },
            card = {
                likedCard?.takeIf { !it.reloadPageKey.isNullOrBlank() || it.channelId == "VLLM" }
                    ?.let { service().contentService.getGroup(it)?.songs(onFirstLikes) }
            },
            shelf = { loadGroups().firstOrNull { it.isLikedGroup() }?.songs(onFirstLikes) },
            recover = ::recoverSession
        )
        persistSession()
        if (result.complete) {
            // The account changed while this was loading: don't keep it as the new account's library.
            if (account == shownAccount) {
                libraryAt = System.currentTimeMillis()
                saveLibrary(result, account)
            }
        }
        result
    }

    /** Every song in the group. [onFirst] gets the first page early when more pages follow. */
    private fun MediaGroup.songs(onFirst: ((List<Song>) -> Unit)? = null): List<Song> {
        var told = onFirst == null
        val pages: ((List<MediaItem>) -> Unit)? = onFirst?.let { tell ->
            { items ->
                if (!told) {
                    val first = items.mapNotNull { it.toSong() }.distinctBy { it.videoId }
                    if (first.isNotEmpty()) {
                        told = true
                        runCatching { tell(first) }
                    }
                }
            }
        }
        return loadAllGroupItems(this, pages).mapNotNull { it.toSong() }.distinctBy { it.videoId }
    }

    fun playlistSongs(playlistId: String): Result<List<Song>> {
        val first = loadPlaylistSongs(playlistId)
        if (first.isSuccess && !first.getOrNull().isNullOrEmpty()) {
            persistSession()
            return first
        }
        if (recoverSession()) {
            val retry = loadPlaylistSongs(playlistId)
            if (retry.isSuccess && !retry.getOrNull().isNullOrEmpty()) {
                persistSession()
                return retry
            }
        }
        return first
    }

    private fun loadPlaylistSongs(playlistId: String): Result<List<Song>> = runCatching {
        val raw = normalizePlaylistId(playlistId)
        // Some private playlists parse empty from the generic playlist page. The card that
        // listed the playlist still knows its own group key, so try that before giving up.
        val fromId = runCatching { service().contentService.getPlaylist(raw) }
            .getOrNull()
            ?.takeIf { !it.mediaItems.isNullOrEmpty() || !it.nextPageKey.isNullOrBlank() }
        val stored = playlistItems[playlistId]
            ?: playlistItems[raw]
            ?: groupItems["account:playlist:$raw"]
            ?: groupItems["account:playlist:$playlistId"]
        val fromGroup = stored
            ?.takeIf { it.reloadPageKey != null }
            ?.let { runCatching { service().contentService.getGroup(it) }.getOrNull() }
            ?.takeIf { !it.mediaItems.isNullOrEmpty() || !it.nextPageKey.isNullOrBlank() }
        val group = fromId ?: fromGroup ?: error("This playlist couldn't be opened.")
        loadAllGroupItems(group).mapNotNull { it.toSong() }
    }

    /** Opens a shelf card that was stored while the account home was loaded. */
    fun groupSongs(key: String): Result<List<Song>> = runCatching {
        val source = groupItems[key]
            ?: error("This shelf has expired. Reload Home and try again.")
        val group = service().contentService.getGroup(source)
            ?: error("This shelf couldn't be opened.")
        loadAllGroupItems(group).mapNotNull { it.toSong() }
    }

    /** Every item in [first], following the service's continuation pages. */
    private fun loadAllGroupItems(
        first: MediaGroup?,
        onMorePages: ((List<MediaItem>) -> Unit)? = null
    ): List<MediaItem> {
        if (first == null) return emptyList()
        val items = mutableListOf<MediaItem>()
        var group: MediaGroup? = first
        val seen = HashSet<String>()
        while (group != null) {
            val current = group
            items += current.mediaItems.orEmpty()
            val cursor = current.nextPageKey
            if (cursor.isNullOrBlank() || seen.size >= MAX_PAGES || !seen.add(cursor)) break
            onMorePages?.invoke(items)
            group = service().contentService.continueGroup(current)
                ?: error("The next library page could not be loaded.")
        }
        return items
    }

    /** Best-effort sync of the heart to the account's Liked Music. The local like is immediate. */
    fun syncLike(song: Song, liked: Boolean) {
        if (song.videoId.isBlank() || song.localUri != null || !isSignedIn()) return
        scope.launch(likeOrder) {
            runCatching {
                val item = YouTubeMediaItem.fromIds(song.videoId, song.artistId)
                val call = if (liked) {
                    service().mediaItemService.setLikeObserve(item)
                } else {
                    service().mediaItemService.removeLikeObserve(item)
                }
                call.ignoreElements().blockingAwait()
            }.onSuccess {
                invalidate()
            }.onFailure {
                Log.w(TAG, "Could not sync like for ${song.videoId}", it)
            }
        }
    }

    fun invalidate() {
        cachedGroups = emptyList()
        cachedAt = 0L
        libraryAt = 0L
        // The shelf map stays: its keys are still valid for this screen session, and clearing
        // them here would break an account detail page opened after the next like.
        runCatching { service().invalidateCache() }
    }

    /** The YouTube engine acting as the profile Music has chosen (NuTube keeps its own). */
    private fun service(): com.liskovsoft.mediaserviceinterfaces.ServiceManager {
        val context = checkNotNull(appContext) { "MusicAccountRepository.init() has not been called" }
        return YouTubeAccountScopes.engine(context, library.account)
    }

    /** Writes the refreshed account/token copy for Music (cheap when nothing changed). */
    private fun persistSession() {
        appContext?.let { runCatching { YouTubeAccountScopes.save(it, library.account) } }
    }

    /** Tries to renew Music's token after an account-data failure. */
    private fun recoverSession(): Boolean =
        appContext?.let {
            runCatching { YouTubeAccountScopes.recover(it, library.account) }.getOrDefault(false)
        } ?: false

    private fun loadGroups(): List<MediaGroup> {
        val now = System.currentTimeMillis()
        if (cachedGroups.isNotEmpty() && now - cachedAt < CACHE_MS) return cachedGroups
        check(isSignedIn()) { "Not signed in to Music" }
        val batches = service().contentService.getMusicObserve()
            .timeout(25, TimeUnit.SECONDS)
            .toList()
            .blockingGet()
        val groups = batches.flatten()
        cachedGroups = groups
        cachedAt = now
        persistSession()
        return groups
    }

    private fun loadPlaylists(): List<MusicAccountPlaylist> {
        val first = service().contentService.getPlaylistsObserve()
            .timeout(20, TimeUnit.SECONDS)
            .blockingFirst()
        return loadAllGroupItems(first)
            .mapNotNull { item ->
                val id = item.accountPlaylistId() ?: return@mapNotNull null
                playlistItems[id] = item
                MusicAccountPlaylist(
                    id = id,
                    title = item.title.orEmpty().ifBlank { "Playlist" },
                    thumbnailUrl = item.cardImageUrl ?: item.backgroundImageUrl
                )
            }
            .distinctBy { it.id }
    }

    /**
     * A playlist's plain id (`PL…`, `OLAK5uy_…`), however the card carries it: some Music
     * playlist tiles only expose the `VL…` browse id, which must not be fed back in.
     */
    private fun MediaItem.accountPlaylistId(): String? =
        musicPlaylistId(playlistId, reloadPageKey, channelId)

    private fun MediaGroup.isLikedGroup(): Boolean =
        isLikedMusicShelf(channelId, reloadPageKey, title, mediaItems?.firstOrNull()?.playlistId)

    private fun MediaGroup.toHomeShelf(): HomeShelf? {
        val items = mediaItems.orEmpty().mapNotNull { it.toShelfItem() }
        if (items.isEmpty()) return null
        val tracks = items.count { it.videoId != null }
        val videos = items.count { it.isVideo }
        val layout = when {
            tracks * 2 > items.size -> ShelfLayout.LIST
            videos * 2 > items.size -> ShelfLayout.VIDEO
            else -> ShelfLayout.CARDS
        }
        return HomeShelf(
            title = title.orEmpty().ifBlank { "Music" },
            items = items,
            layout = layout
        )
    }

    private fun MediaItem.toShelfItem(): ShelfItem? {
        val label = title?.takeIf { it.isNotBlank() } ?: return null
        val id = videoId?.takeIf { it.isNotBlank() }
        val playlist = accountPlaylistId()
        // A playlist card can also carry the first track as a preview. Prefer the playlist
        // browse key for it, otherwise tapping a mix/personal playlist played one track.
        val browseKey = when {
            type == MediaItem.TYPE_PLAYLIST && playlist != null -> {
                val key = "account:playlist:$playlist"
                groupItems[key] = this
                key
            }
            id != null -> null
            playlist != null -> {
                val key = "account:playlist:$playlist"
                groupItems[key] = this
                key
            }
            else -> {
                val key = "account:group:${reloadPageKey ?: channelId ?: label}"
                groupItems[key] = this
                key
            }
        }
        return ShelfItem(
            title = label,
            subtitle = author.orEmpty().ifBlank { secondTitle?.toString().orEmpty() },
            thumbnailUrl = cardImageUrl ?: backgroundImageUrl,
            videoId = id,
            browseId = browseKey,
            isVideo = type == MediaItem.TYPE_VIDEO
        )
    }

    private fun MediaItem.toSong(): Song? {
        val id = videoId?.takeIf { it.isNotBlank() } ?: return null
        val label = title?.takeIf { it.isNotBlank() } ?: return null
        val byline = author?.takeIf { it.isNotBlank() }
            ?: secondTitle?.toString()?.substringBefore(" • ")?.trim().orEmpty()
        return Song(
            videoId = id,
            title = label,
            artist = byline,
            thumbnailUrl = cardImageUrl ?: backgroundImageUrl,
            durationText = formatDuration(durationMs),
            artistId = channelId,
            isVideo = type == MediaItem.TYPE_VIDEO
        )
    }

    private fun formatDuration(milliseconds: Long): String? {
        if (milliseconds <= 0L) return null
        val totalSeconds = milliseconds / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }
}
