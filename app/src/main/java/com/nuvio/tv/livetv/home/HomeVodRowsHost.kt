package com.nuvio.tv.livetv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.livetv.ondemand.OnDemandDatabase
import com.nuvio.tv.livetv.ondemand.OnDemandTarget
import com.nuvio.tv.livetv.ondemand.OnDemandViewModel
import com.nuvio.tv.livetv.ondemand.ProviderDetailDialog
import com.nuvio.tv.livetv.ondemand.VodHomeIds
import com.nuvio.tv.livetv.ondemand.VodItem
import com.nuvio.tv.livetv.ondemand.VodKind
import com.nuvio.tv.livetv.ondemand.vodDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * What Home does with an On Demand card (its id starts with "nuviovod:"); each returns false
 * for any other card, which Home then handles as usual.
 */
internal class HomeVodActions(
    /** OK on a card: Nuvio's details page, or the provider's own details. */
    val open: (metaId: String) -> Boolean = { false },
    /** See all on an On Demand row: the On Demand page. */
    val seeAll: (addonId: String, catalogId: String) -> Boolean = { _, _ -> false },
    /** Hold OK: Home's options for the title as your addons know it (or the provider's details). */
    val longPress: (card: MetaPreview, show: (MetaPreview, String, HomeVodPosterActions) -> Unit) -> Boolean = { _, _ -> false }
)

internal data class HomeVodPosterActions(
    val uid: String,
    val canDownload: Boolean,
    val openDetails: () -> Unit,
    val openDownloadEpisodes: (() -> Unit)?,
    /** Takes the card off Home (on a Continue Watching card: clears its saved place). */
    val removeFromHome: () -> Unit = {},
    /** The card is in Continue Watching On Demand (the remove button says so). */
    val removeIsContinue: Boolean = false,
)

internal val LocalHomeVodActions = compositionLocalOf { HomeVodActions() }

/**
 * Around Home: keeps Live TV and Sports rows' "anything to show?" up to date (so empty rows are
 * left off Home), and loads the On Demand rows added from Reorder Home Catalogs. Their cards
 * open like on the On Demand page.
 */
@Composable
fun HomeVodRowsHost(
    onOpenDetail: (itemId: String, itemType: String, addonBaseUrl: String?, onDemandUid: String) -> Unit,
    onPlay: (url: String, title: String, type: String, poster: String?, contentId: String, contentName: String, season: Int?, episode: Int?, episodeName: String?) -> Unit,
    onOpenOnDemand: () -> Unit,
    /** See all on a row of one genre or director: that folder's own page. */
    onOpenFolder: (folderId: String) -> Unit = { onOpenOnDemand() },
    onOpenDownloadEpisodes: ((itemId: String, itemType: String, addonBaseUrl: String?, onDemandUid: String) -> Unit)? = null,
    /** Downloaded and Recordings rows: play a saved download, open Downloads, play a recording, open Recordings. */
    onPlayDownload: (com.nuvio.tv.livetv.ondemand.VodDownloadPlay) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onPlayRecording: (recordingId: String, poster: String?) -> Unit = { _, _ -> },
    onOpenRecordings: () -> Unit = {},
    content: @Composable () -> Unit
) {
    // Created here (not only by a row on screen), so a row left off Home for being empty comes
    // back as soon as it has something.
    val rowsModel: HomeLiveRowsViewModel = hiltViewModel()
    val rows by rowsModel.rows.collectAsStateWithLifecycle()
    val names by rowsModel.names.collectAsStateWithLifecycle()
    // Downloaded and Recordings rows: their cards, and what OK, hold OK and See all do on them.
    val savedRowList = remember(rows) { rows.filter { it.isSavedRow } }
    val saved = rememberSavedHomeRows(savedRowList, names, onPlayDownload, onOpenDownloads, onPlayRecording, onOpenRecordings)
    val savedCards = saved.rows
    LaunchedEffect(savedCards) { rowsModel.setSavedRows(savedCards) }
    val vodRows = remember(rows) { rows.filter { it.kind == HomeLiveRow.KIND_VOD } }
    if (vodRows.isEmpty()) {
        LaunchedEffect(Unit) { rowsModel.setVodRows(emptyMap()); rowsModel.setTileRows(emptyMap()) }
        val savedActions = remember(saved) {
            HomeVodActions(
                open = { saved.open(it) },
                seeAll = { addonId, _ -> saved.seeAll(addonId) },
                longPress = { card, _ -> saved.longPress(card.id) }
            )
        }
        CompositionLocalProvider(LocalHomeVodActions provides savedActions) { content() }
        return
    }

    val vod: OnDemandViewModel = hiltViewModel(key = "home_vod_rows")
    val version by vod.catalogVersion.collectAsStateWithLifecycle()
    val specs = remember(vodRows, names) {
        vodRows.map { OnDemandViewModel.HomeScreenRowSpec(it.id, it.source, it.limit, names[it.id] ?: it.title, wide = it.shape == HomeLiveRow.SHAPE_LANDSCAPE) }
    }
    LaunchedEffect(specs, version) { vod.loadHomeScreenRows(specs) }
    // Home tells On Demand which card is highlighted (matched first) and when a row wants more.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(vod, lifecycleOwner) {
        val hooks = VodHomeIds.HomeHooks(
            focused = { id -> vod.focusHome(id) },
            loadMore = { catalogId -> vod.loadMoreHomeScreenRow(catalogId) }
        )
        VodHomeIds.homeHooks = hooks
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (VodHomeIds.homeHooks === hooks) when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> vod.stopHomeScreenRows()
                androidx.lifecycle.Lifecycle.Event.ON_START -> vod.resumeHomeScreenRows()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (VodHomeIds.homeHooks === hooks) {
                VodHomeIds.homeHooks = null
                // The rows stay on Home while a title opened from them is on screen, so Back
                // lands on the same card (cleared, Home came back without them and lost its place).
                vod.stopHomeScreenRows()
            }
        }
    }
    LaunchedEffect(vod) { vod.homeScreenRows.collect { rowsModel.setVodRows(it) } }
    LaunchedEffect(vod) { vod.homeScreenTiles.collect { rowsModel.setTileRows(it) } }

    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val latestVodRows by rememberUpdatedState(vodRows)
    val latestOpenFolder by rememberUpdatedState(onOpenFolder)
    val latestOpenDetail by rememberUpdatedState(onOpenDetail)
    val latestOpenDownloadEpisodes by rememberUpdatedState(onOpenDownloadEpisodes)
    var providerItem by remember { mutableStateOf<VodItem?>(null) }
    /** The Home card a hold-OK opened [providerItem] from (it gets the remove button); null otherwise. */
    var providerCard by remember { mutableStateOf<String?>(null) }
    var opening by remember { mutableStateOf(false) }
    val actions = remember(vod, saved) {
        HomeVodActions(
            open = open@{ metaId ->
                if (saved.open(metaId)) return@open true
                if (VodHomeIds.uidOf(metaId) == null) return@open false
                // Continue Watching On Demand: straight back to where you left off.
                if (VodHomeIds.isContinue(metaId)) {
                    val at = vod.continueTarget(metaId)?.second ?: return@open true
                    if (!opening) {
                        opening = true
                        scope.launch {
                            try {
                                val stamp = vod.homeReadStamp()
                                val current = vod.resolveHomeItem(metaId) ?: return@launch
                                val played = com.nuvio.tv.livetv.ondemand.OnDemandPlay.resolve(context, current.uid, at.season, at.episode, preferDownload = true)
                                if (!vod.homeReadStampCurrent(stamp)) return@launch
                                val latest = vod.continueTarget(metaId)?.second ?: return@launch
                                if (latest.videoId != at.videoId || latest.season != at.season || latest.episode != at.episode) return@launch
                                if (played != null) {
                                    onPlay(
                                        played.url, played.title, if (current.kind == VodKind.SERIES) "series" else "movie",
                                        latest.poster ?: played.poster, latest.contentId, latest.name,
                                        latest.season, latest.episode, latest.episodeTitle
                                    )
                                } else {
                                    // Gone from the provider, or its link couldn't be made: its details instead.
                                    providerCard = null
                                    providerItem = current
                                }
                            } finally { opening = false }
                        }
                    }
                    return@open true
                }
                if (!opening) {
                    opening = true
                    scope.launch {
                        try {
                            when (val t = vod.homeTarget(metaId) ?: return@launch) {
                                is OnDemandTarget.Details -> latestOpenDetail(t.itemId, t.itemType, t.addonBaseUrl, t.uid)
                                is OnDemandTarget.Provider -> { providerCard = null; providerItem = t.item }
                            }
                        } finally { opening = false }
                    }
                }
                true
            },
            seeAll = { addonId, catalogId ->
                if (addonId == VodHomeIds.ADDON_ID) {
                    val folder = latestVodRows.firstOrNull { "home:${it.id}" == catalogId }?.let { TidyHomeRows.folderOf(it.source) }
                    if (folder != null) latestOpenFolder(folder) else onOpenOnDemand()
                    true
                } else saved.seeAll(addonId)
            },
            longPress = press@{ card, show ->
                if (saved.longPress(card.id)) return@press true
                if (VodHomeIds.uidOf(card.id) == null) return@press false
                if (!opening) {
                    opening = true
                    scope.launch {
                        try {
                            val stamp = vod.homeReadStamp()
                            val options = vod.homeOptions(card.id) ?: return@launch
                            val (meta, base) = options.details ?: run {
                                providerCard = card.id
                                providerItem = options.item
                                return@launch
                            }
                            val canDownload = try {
                                vodDownloads(context).canSave(options.item)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                false
                            }
                            if (!vod.homeReadStampCurrent(stamp)) return@launch
                            val uid = options.item.uid
                            val openEpisodes = latestOpenDownloadEpisodes?.let { handler ->
                                { handler(meta.id, meta.apiType, base, uid) }
                            }
                            show(meta, base.orEmpty(), HomeVodPosterActions(
                                uid = uid,
                                canDownload = canDownload,
                                openDetails = { latestOpenDetail(meta.id, meta.apiType, base, uid) },
                                openDownloadEpisodes = openEpisodes,
                                removeFromHome = { vod.removeFromHome(card.id) },
                                removeIsContinue = VodHomeIds.isContinue(card.id),
                            ))
                        } finally { opening = false }
                    }
                }
                true
            }
        )
    }
    CompositionLocalProvider(LocalHomeVodActions provides actions) { content() }

    var fixMatchItem by remember { mutableStateOf<VodItem?>(null) }
    fixMatchItem?.let { item -> com.nuvio.tv.livetv.ondemand.FixMatchFor(item, vod) { fixMatchItem = null } }
    providerItem?.let { item ->
        ProviderDetailDialog(
            item = item,
            viewModel = vod,
            onDismiss = { providerItem = null },
            onFixMatch = { providerItem = null; fixMatchItem = item },
            onRemoveFromHome = providerCard?.let { cardId -> { providerItem = null; providerCard = null; vod.removeFromHome(cardId) } },
            removeLabel = androidx.compose.ui.res.stringResource(
                if (providerCard?.let(VodHomeIds::isContinue) == true) com.nuvio.tv.R.string.livetv_home_remove_continue
                else com.nuvio.tv.R.string.livetv_home_remove_home
            ),
            onPlay = { url, title, poster, season, episode, episodeName, adult ->
                providerItem = null
                // Played with the title's id, so Nuvio tracks progress (resume, Continue watching).
                onPlay(
                    url, title, if (item.kind == VodKind.SERIES) "series" else "movie", poster,
                    if (adult) "" else VodHomeIds.metaId(item.uid), OnDemandDatabase.displayTitle(item.name), season, episode, episodeName
                )
            }
        )
    }
}
