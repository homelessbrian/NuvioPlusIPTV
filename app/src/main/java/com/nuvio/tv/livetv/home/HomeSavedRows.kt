package com.nuvio.tv.livetv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.livetv.ondemand.DownloadsLaunch
import com.nuvio.tv.livetv.ondemand.VodDownloadPlay
import com.nuvio.tv.livetv.ondemand.VodDownloadStatus
import com.nuvio.tv.livetv.ondemand.activeDownloadProfile
import com.nuvio.tv.livetv.ondemand.groupShows
import com.nuvio.tv.livetv.ondemand.shown
import com.nuvio.tv.livetv.ondemand.vodDownloads
import com.nuvio.tv.livetv.ondemand.withPoster
import com.nuvio.tv.livetv.record.RecordedShow
import com.nuvio.tv.livetv.record.RecordingStatus
import com.nuvio.tv.livetv.record.RecordingsLaunch
import com.nuvio.tv.livetv.record.RecordingsViewModel
import com.nuvio.tv.livetv.record.SingleRecording
import com.nuvio.tv.livetv.record.groupRecorded
import kotlinx.coroutines.launch

/**
 * The cards of the Downloaded and Recordings rows on Home: their ids say what each one is, so
 * Home's own poster rows can draw them and hand OK, hold OK and See all back here.
 */
object SavedHomeIds {
    const val DOWNLOADS_ADDON = "nuvio-iptv-downloads"
    const val RECORDINGS_ADDON = "nuvio-iptv-recordings"
    private const val DOWNLOAD = "nuviodl:"
    private const val DOWNLOAD_SHOW = "nuviodlshow:"
    private const val RECORDING = "nuviorec:"
    private const val RECORDING_SHOW = "nuviorecshow:"

    fun isSaved(id: String): Boolean =
        id.startsWith(DOWNLOAD) || id.startsWith(DOWNLOAD_SHOW) || id.startsWith(RECORDING) || id.startsWith(RECORDING_SHOW)

    fun download(id: String) = DOWNLOAD + id
    fun downloadShow(key: String) = DOWNLOAD_SHOW + key
    fun recording(id: String) = RECORDING + id
    fun recordingShow(key: String) = RECORDING_SHOW + key

    internal fun downloadOf(id: String) = id.takeIf { it.startsWith(DOWNLOAD) }?.removePrefix(DOWNLOAD)
    internal fun downloadShowOf(id: String) = id.takeIf { it.startsWith(DOWNLOAD_SHOW) }?.removePrefix(DOWNLOAD_SHOW)
    internal fun recordingOf(id: String) = id.takeIf { it.startsWith(RECORDING) }?.removePrefix(RECORDING)
    internal fun recordingShowOf(id: String) = id.takeIf { it.startsWith(RECORDING_SHOW) }?.removePrefix(RECORDING_SHOW)

    /** Card id -> its title's real id ("tt123", "tmdb:456" or a matched addon id). */
    private val realIds = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal fun rememberReal(cardId: String, realId: String?) {
        if (realId.isNullOrBlank()) realIds.remove(cardId) else realIds[cardId] = realId
    }

    /**
     * For Home's look-ups (TMDB backdrop, logo, description, trailer; your addons' details) on a
     * Downloaded or Recordings card: its title's real id. Null for a card with none, which shows
     * what it carries.
     */
    fun lookupId(cardId: String): String? = if (isSaved(cardId)) realIds[cardId] else null

    /**
     * A single recording keeps its own description (that episode's, not the show's) when Home
     * looks its title up; folders and downloads take the title's.
     */
    fun keepsOwnDescription(cardId: String): Boolean = cardId.startsWith(RECORDING)
}

/** One card, before it's shaped for its row. */
private data class SavedCard(
    val id: String,
    val name: String,
    val series: Boolean,
    val poster: String?,
    /** Wide artwork (a backdrop or an episode still), for a row set to wide cards. */
    val wide: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    /** The title's real id, so Home looks its details up like any other card. */
    val realId: String? = null
) {
    fun toMeta(wideRow: Boolean): MetaPreview = MetaPreview(
        id = id,
        type = if (series) ContentType.SERIES else ContentType.MOVIE,
        name = name,
        poster = if (wideRow) wide ?: poster else poster,
        posterShape = if (wideRow) PosterShape.LANDSCAPE else PosterShape.POSTER,
        background = background,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = null,
        genres = emptyList()
    )
}

/** What Home's Downloaded and Recordings rows show, and what their cards do. */
internal class SavedHomeRows {
    var rows: Map<String, CatalogRow> = emptyMap()
        internal set
    internal var openDownload: (String) -> Unit = {}
    internal var downloadOptions: (String) -> Unit = {}
    internal var openDownloadShow: (String) -> Unit = {}
    internal var openDownloads: () -> Unit = {}
    internal var playRecording: (String) -> Unit = {}
    internal var openRecordingShow: (String) -> Unit = {}
    internal var openRecordings: () -> Unit = {}

    /** OK on a card; false for any other card. */
    fun open(id: String): Boolean {
        SavedHomeIds.downloadOf(id)?.let { openDownload(it); return true }
        SavedHomeIds.downloadShowOf(id)?.let { openDownloadShow(it); return true }
        SavedHomeIds.recordingOf(id)?.let { playRecording(it); return true }
        SavedHomeIds.recordingShowOf(id)?.let { openRecordingShow(it); return true }
        return false
    }

    /** Hold OK: the download's options, the show's folder, or Recordings. */
    fun longPress(id: String): Boolean {
        SavedHomeIds.downloadOf(id)?.let { downloadOptions(it); return true }
        SavedHomeIds.downloadShowOf(id)?.let { openDownloadShow(it); return true }
        if (SavedHomeIds.recordingOf(id) != null) { openRecordings(); return true }
        SavedHomeIds.recordingShowOf(id)?.let { openRecordingShow(it); return true }
        return false
    }

    fun seeAll(addonId: String): Boolean = when (addonId) {
        SavedHomeIds.DOWNLOADS_ADDON -> { openDownloads(); true }
        SavedHomeIds.RECORDINGS_ADDON -> { openRecordings(); true }
        else -> false
    }
}

/**
 * Loads the Downloaded and Recordings rows in [rows] (only what's asked for: no row, no reading)
 * and wires their cards: a download plays, a show opens its folder on the Downloads or
 * Recordings page, a recording plays where you left off.
 */
@Composable
internal fun rememberSavedHomeRows(
    rows: List<HomeLiveRow>,
    names: Map<String, String>,
    onPlayDownload: (VodDownloadPlay) -> Unit,
    onOpenDownloads: () -> Unit,
    onPlayRecording: (recordingId: String, poster: String?) -> Unit,
    onOpenRecordings: () -> Unit
): SavedHomeRows {
    val saved = remember { SavedHomeRows() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloadRows = remember(rows) { rows.filter { it.kind == HomeLiveRow.KIND_DOWNLOADS } }
    val recordingRows = remember(rows) { rows.filter { it.kind == HomeLiveRow.KIND_RECORDINGS } }

    val profile = if (downloadRows.isNotEmpty()) activeDownloadProfile() else null
    val dlCards = if (profile != null) downloadCards(profile) else emptyList()
    val recordings = if (recordingRows.isNotEmpty()) recordingCards() else null
    val recCards = recordings?.cards.orEmpty()

    val built = remember(downloadRows, recordingRows, names, dlCards, recCards) {
        fun row(r: HomeLiveRow, addon: String, cards: List<SavedCard>): Pair<String, CatalogRow>? {
            if (cards.isEmpty()) return null
            val wide = r.shape == HomeLiveRow.SHAPE_LANDSCAPE
            return r.id to CatalogRow(
                addonId = addon,
                addonName = names[r.id] ?: r.title,
                addonBaseUrl = addon,
                catalogId = "saved:${r.id}",
                catalogName = names[r.id] ?: r.title,
                type = ContentType.MOVIE,
                items = cards.map { it.toMeta(wide) },
                isLoading = false,
                hasMore = false
            )
        }
        (downloadRows.mapNotNull { row(it, SavedHomeIds.DOWNLOADS_ADDON, dlCards) } +
            recordingRows.mapNotNull { row(it, SavedHomeIds.RECORDINGS_ADDON, recCards) }).toMap()
    }
    saved.rows = built

    val latestRecordings = recordings
    SideEffect {
        (dlCards + recCards).forEach { SavedHomeIds.rememberReal(it.id, it.realId) }
        saved.openDownloads = onOpenDownloads
        saved.openRecordings = onOpenRecordings
        saved.openDownloadShow = { key -> DownloadsLaunch.open(showKey = key); onOpenDownloads() }
        saved.downloadOptions = { id -> DownloadsLaunch.open(downloadId = id); onOpenDownloads() }
        saved.openDownload = { id ->
            val p = profile
            if (p != null) scope.launch {
                val play = runCatching { vodDownloads(context).playback(p, id) }.getOrNull()
                // The file's gone or its drive isn't there: its options on the Downloads page say so.
                if (play != null) onPlayDownload(play) else saved.downloadOptions(id)
            }
        }
        saved.openRecordingShow = { key -> RecordingsLaunch.openShow(key); onOpenRecordings() }
        saved.playRecording = { id ->
            val rec = latestRecordings?.byId?.get(id)
            if (rec == null || rec.durationSec <= 0) onOpenRecordings()
            else onPlayRecording(id, latestRecordings?.posters?.get(id))
        }
    }
    return saved
}

/** This profile's finished downloads: each movie, and a card per show (newest first). */
@Composable
private fun downloadCards(profile: Int): List<SavedCard> {
    val context = LocalContext.current
    val downloads = remember(context) { vodDownloads(context) }
    val entries by remember(downloads, profile) { downloads.entries(profile) }.collectAsStateWithLifecycle()
    // Posters from your poster provider (as on the Downloads page and On Demand cards).
    val posters by remember(downloads, profile) { downloads.posters(profile) }.collectAsStateWithLifecycle(emptyMap())
    // Each title's backdrop, logo and description, and its real id for Home's own look-ups.
    val titles by remember(downloads, profile) { downloads.titles(profile) }.collectAsStateWithLifecycle(emptyMap())
    return remember(entries, posters, titles, context) {
        val ctx = context.withAppLocale()
        // NuTube videos stay on the Downloads page (they play in NuTube), not in this movie/show row.
        val shown = entries
            .filterNot { it.video || it.song }
            .map { e -> e.withPoster(posters[e.id]) }
            .map { it to it.shown() }
        val movies = shown
            .filter { (d, s) -> !s.series && d.status == VodDownloadStatus.COMPLETE }
            .map { (d, s) ->
                val t = titles[d.id]
                d.addedMs to SavedCard(
                    id = SavedHomeIds.download(d.id), name = s.show, series = false,
                    poster = d.poster, wide = d.still ?: t?.background,
                    background = t?.background ?: d.still, logo = t?.logo, description = t?.description,
                    releaseInfo = d.year?.toString(), realId = t?.realId
                )
            }
        val shows = groupShows(shown).mapNotNull { show ->
            val done = show.episodes.filter { it.status == VodDownloadStatus.COMPLETE }
            if (done.isEmpty()) return@mapNotNull null
            val t = show.episodes.firstNotNullOfOrNull { e -> titles[e.id]?.takeIf { it.realId != null || it.background != null } }
            val still = done.firstNotNullOfOrNull { it.still }
            done.maxOf { it.addedMs } to SavedCard(
                id = SavedHomeIds.downloadShow(show.key), name = show.name, series = true,
                poster = show.poster, wide = t?.background ?: still,
                background = t?.background ?: still, logo = t?.logo, description = t?.description,
                releaseInfo = ctx.getString(R.string.iptv_od_episode_count, done.size), realId = t?.realId
            )
        }
        (movies + shows).sortedByDescending { it.first }.map { it.second }
    }
}

private class RecordingCards(
    val cards: List<SavedCard>,
    val byId: Map<String, com.nuvio.tv.livetv.record.LiveTvRecording>,
    val posters: Map<String, String>
)

/** Finished recordings, newest first: a recording on its own, or a folder per show (as on Recordings). */
@Composable
private fun recordingCards(): RecordingCards {
    val context = LocalContext.current
    val viewModel: RecordingsViewModel = hiltViewModel(key = "home_recordings_row")
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val posters by viewModel.posters.collectAsStateWithLifecycle()
    val art by viewModel.art.collectAsStateWithLifecycle()
    // Episode descriptions from Nuvio's metadata when the guide gave none (as on Recordings).
    val about by viewModel.about.collectAsStateWithLifecycle()
    val done = remember(recordings) { recordings.filter { it.status == RecordingStatus.DONE } }
    LaunchedEffect(done) { viewModel.loadPosters(done); viewModel.loadArt(done); viewModel.loadAbout(done) }
    return remember(done, posters, art, about, context) {
        val ctx = context.withAppLocale()
        val cards = groupRecorded(done, posters).map { entry ->
            when (entry) {
                is SingleRecording -> {
                    val r = entry.rec
                    SavedCard(
                        id = SavedHomeIds.recording(r.id), name = r.title, series = !r.episode.isNullOrBlank(),
                        poster = posters[r.id] ?: r.channelLogo, wide = art[r.id]?.backdrop,
                        background = art[r.id]?.backdrop, logo = art[r.id]?.logo,
                        description = com.nuvio.tv.livetv.record.recordingAbout(r, about) ?: art[r.id]?.about,
                        releaseInfo = r.episode ?: r.channelName, realId = art[r.id]?.titleId
                    )
                }
                is RecordedShow -> SavedCard(
                    id = SavedHomeIds.recordingShow(entry.key), name = entry.title, series = true,
                    poster = entry.episodes.firstNotNullOfOrNull { posters[it.id] } ?: entry.episodes.firstNotNullOfOrNull { it.channelLogo },
                    wide = entry.episodes.firstNotNullOfOrNull { art[it.id]?.backdrop },
                    background = entry.episodes.firstNotNullOfOrNull { art[it.id]?.backdrop },
                    logo = entry.episodes.firstNotNullOfOrNull { art[it.id]?.logo },
                    // The show's own description (not one episode's).
                    description = entry.episodes.firstNotNullOfOrNull { art[it.id]?.about },
                    releaseInfo = ctx.getString(R.string.iptv_od_episode_count, entry.episodes.size),
                    realId = entry.episodes.firstNotNullOfOrNull { art[it.id]?.titleId }
                )
            }
        }
        RecordingCards(cards, done.associateBy { it.id }, posters)
    }
}
