package com.nuvio.tv.livetv.ondemand

import android.content.Context
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
enum class VodDownloadStatus { QUEUED, DOWNLOADING, COMPLETE, FAILED }

@Serializable
data class VodDownloadFolder(val id: String, val label: String)

@Serializable
data class VodDownload(
    val id: String,
    val title: String,
    val status: VodDownloadStatus = VodDownloadStatus.QUEUED,
    val bytes: Long = 0,
    val total: Long = -1,
    val error: String? = null,
    val folderLabel: String = "",
    internal val playlist: String = "",
    internal val category: String = "",
    /** For the Downloads page (older downloads have none; see [VodDownloadShown]). */
    val show: String = "",
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String = "",
    val poster: String? = null,
    val still: String? = null,
    val year: Int? = null,
    val series: Boolean = false,
    val addedMs: Long = 0,
    /** A NuTube (YouTube) video: shown on the Downloads page's Videos tab, played in NuTube when it's on. */
    val video: Boolean = false,
    val videoId: String? = null,
    val channel: String = "",
    val channelId: String? = null,
    val durationSec: Int = 0,
    /** The picture height it was saved at (1080 for 1080p), 0 when not known. */
    val height: Int = 0,
    /** A Music song: shown in Music › Local (grouped by [album]), never on the Downloads page. */
    val song: Boolean = false,
    val artist: String = "",
    val album: String = "",
    val albumId: String? = null,
    /** The song as Music knows it (title, artist, ids, length), so it plays and opens like the original. */
    val songData: String? = null,
)

// Even a catalogue uid can contain a provider login (M3U movie ids include the original URL).
@Serializable
internal data class SavedVod(
    val view: VodDownload,
    val uid: String,
    val episodeId: String?,
    val season: Int?,
    val number: Int?,
    val destination: VodDownloadFolder,
    val extension: String = "",
    val publishingBytes: Long = 0,
    val catalog: CatalogDownloadSource? = null,
    /** A catalog download's title id ("tt123"), so playing it saves its place. Older ones have none. */
    val metaId: String? = null,
    val validator: VodValidator? = null,
) {
    fun matches(other: SavedVod) = (catalog == null) == (other.catalog == null) &&
        uid == other.uid && episodeId == other.episodeId && season == other.season && number == other.number
}

@Serializable
internal data class DownloadLibrary(
    val folder: VodDownloadFolder? = null,
    val items: List<SavedVod> = emptyList(),
    /** Where NuTube videos go when it's not the same place as other downloads (null: the same place). */
    val videoFolder: VodDownloadFolder? = null,
    /** Where Music songs go when it's not the same place as other downloads (null: the same place). */
    val songFolder: VodDownloadFolder? = null,
) {
    /** Where a new NuTube video is saved: its own folder, else the one every download uses. */
    val videoDestination: VodDownloadFolder? get() = videoFolder ?: folder
    /** Where a new Music song is saved: its own folder, else the one every download uses. */
    val songDestination: VodDownloadFolder? get() = songFolder ?: folder
}

/**
 * Downloads belong to the TV, not a profile (like recordings): every profile sees one list, each
 * through its own hidden playlists/groups and PIN locks (see [VodDownloads.entries]). Earlier
 * versions kept a list per profile; the first read merges those into the shared one.
 */
@Singleton
class VodDownloadStore @Inject constructor(@ApplicationContext private val context: Context) : ProfileScopedCredentialStore {
    private val disk = ProtectedProfilePreferences(context, "playlist_vod_downloads", "playlist_vod_downloads")
    private val json = Json { ignoreUnknownKeys = true }
    private var library: DownloadLibrary? = null
    private val list = MutableStateFlow<List<VodDownload>>(emptyList())
    private val chosenFolder = MutableStateFlow<VodDownloadFolder?>(null)
    private val chosenVideoFolder = MutableStateFlow<VodDownloadFolder?>(null)
    private val chosenSongFolder = MutableStateFlow<VodDownloadFolder?>(null)

    internal fun entries(): StateFlow<List<VodDownload>> = list

    internal fun folder(): StateFlow<VodDownloadFolder?> = chosenFolder

    /** NuTube videos' own folder (null: they go where every download goes). */
    internal fun videoFolder(): StateFlow<VodDownloadFolder?> = chosenVideoFolder

    /** Music songs' own folder (null: they go where every download goes). */
    internal fun songFolder(): StateFlow<VodDownloadFolder?> = chosenSongFolder

    /** First load and all durable mutations run on IO. Progress updates only change the observable list. */
    @Synchronized internal fun read(): DownloadLibrary = library ?: run {
        val loaded = disk.read(SHARED)?.let { json.decodeFromString<DownloadLibrary>(it) } ?: DownloadLibrary()
        val merged = mergeProfileLists(loaded)
        library = merged
        publish(merged)
        merged
    }

    @Synchronized internal fun edit(change: (DownloadLibrary) -> DownloadLibrary): DownloadLibrary {
        val before = read()
        val after = change(before)
        if (after != before) {
            disk.write(SHARED, json.encodeToString(DownloadLibrary.serializer(), after))
            library = after
            publish(after)
        }
        return after
    }

    @Synchronized internal fun progress(id: String, bytes: Long, total: Long) {
        list.value = list.value.map {
            if (it.id == id && it.status == VodDownloadStatus.DOWNLOADING) it.copy(bytes = bytes, total = total) else it
        }
    }

    private fun publish(library: DownloadLibrary) {
        list.value = library.items.map { it.view }
        chosenFolder.value = library.folder
        chosenVideoFolder.value = library.videoFolder
        chosenSongFolder.value = library.songFolder
    }

    /**
     * Moves each profile's own list (earlier versions) into the shared one. The same title saved by
     * two profiles is kept once: a finished copy wins over an unfinished or failed one, a copy whose
     * file is there now over one on a drive that isn't plugged in, else the main profile's. The
     * extra copy's file is removed to free the space.
     */
    private fun mergeProfileLists(shared: DownloadLibrary): DownloadLibrary {
        val old = disk.profileIds().filter { it != SHARED }.sorted()
        if (old.isEmpty()) return shared
        val lists = old.mapNotNull { id ->
            runCatching { disk.read(id)?.let { json.decodeFromString<DownloadLibrary>(it) } }.getOrNull()
        }
        val items = shared.items.toMutableList()
        val extra = mutableListOf<SavedVod>()
        for (row in lists.flatMap { it.items }) {
            if (items.any { it.view.id == row.view.id }) continue
            val i = items.indexOfFirst { it.matches(row) }
            if (i < 0) { items += row; continue }
            if (rank(row) > rank(items[i])) { extra += items[i]; items[i] = row } else extra += row
        }
        val merged = DownloadLibrary(shared.folder ?: lists.firstNotNullOfOrNull { it.folder }, items, shared.videoFolder, shared.songFolder)
        disk.write(SHARED, json.encodeToString(DownloadLibrary.serializer(), merged))
        old.forEach { disk.write(it, null) }
        extra.forEach { row ->
            if (row.extension.isEmpty()) return@forEach
            runCatching {
                VodDownloadFiles(context, row.destination.id).clean(row,
                    includeSaved = row.view.status == VodDownloadStatus.COMPLETE || row.publishingBytes > 0)
            }
        }
        return merged
    }

    private fun rank(row: SavedVod): Int = when (row.view.status) {
        VodDownloadStatus.COMPLETE ->
            if (runCatching { VodDownloadFiles(context, row.destination.id).saved(row) != null }.getOrDefault(false)) 3 else 2
        VodDownloadStatus.QUEUED, VodDownloadStatus.DOWNLOADING -> 1
        VodDownloadStatus.FAILED -> 0
    }

    /** A profile going doesn't take the TV's downloads with it; an old list of its own is merged first. */
    @Synchronized override fun removeProfile(profileId: Int) {
        read()
    }

    /** Signing out keeps the list too: the files stay on the drive, and only the list can play or delete them. */
    override fun clearAllProfiles() = Unit

    private companion object {
        /** Profiles are numbered from 1, so 0 holds the TV's shared list. */
        const val SHARED = 0
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VodDownloadStoreModule {
    @Binds @IntoSet
    abstract fun profileStore(store: VodDownloadStore): ProfileScopedCredentialStore
}
