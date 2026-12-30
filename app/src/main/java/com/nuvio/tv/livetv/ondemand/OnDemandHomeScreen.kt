package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.livetv.mui.BackdropPage
import com.nuvio.tv.livetv.mui.LocalPageCoat
import com.nuvio.tv.livetv.mui.pageCoatAroundTrailer
import com.nuvio.tv.livetv.mui.pageCoatEdges
import com.nuvio.tv.livetv.mui.rememberPageCoat
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import com.nuvio.tv.ui.util.asStable
import com.nuvio.tv.livetv.ui.muiRowFocus
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import com.nuvio.tv.livetv.mui.muiScreenBackground
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import com.nuvio.tv.domain.model.stableKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.screens.home.ClassicHomeContent
import com.nuvio.tv.ui.screens.home.GridHomeContent
import com.nuvio.tv.ui.screens.home.GridItem
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.ui.screens.home.HomeRow
import com.nuvio.tv.ui.screens.home.HomeScreenFocusState
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.ModernCarouselRowBuildCache
import com.nuvio.tv.ui.screens.home.ModernHomeContent
import com.nuvio.tv.ui.screens.home.ModernHomePresentationInput
import com.nuvio.tv.ui.screens.home.ModernHomePresentationState
import com.nuvio.tv.ui.screens.home.buildModernHomePresentation
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.nuvio.tv.livetv.mui.muiPageFrame

/**
 * On Demand, Nuvio-home style: your provider's groups as rows, in whichever home layout Nuvio is
 * set to (Classic, Grid or Modern), with the same look and behaviour as Home — plus a settings
 * button (top right, or the Menu button) for Manage VOD Groups.
 *
 * [homeSettings] is Home's own state: every layout option (poster size, hero, labels…) comes from
 * it, so this page always matches Home.
 */
@Composable
fun OnDemandHomeScreen(
    homeSettings: HomeUiState?,
    onOpenDetail: (itemId: String, itemType: String, addonBaseUrl: String?, onDemandUid: String) -> Unit,
    onPlay: (url: String, title: String, type: String, poster: String?, contentId: String, contentName: String, season: Int?, episode: Int?, episodeName: String?) -> Unit,
    /** The search button: Nuvio's own search. */
    onOpenSearch: () -> Unit,
    onOpenDownloads: () -> Unit,
    /** Home's own trailer lookup and results (trailers follow Nuvio's trailer settings). */
    trailers: OnDemandTrailers? = null,
    /** Only this Tidy View folder (a genre or a director), opened from Home; Back leaves the page. */
    startFolder: String? = null,
    onLeaveFolder: () -> Unit = {},
    viewModel: OnDemandViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.home.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { startFolder?.let { viewModel.openFolderOnly(it) }; viewModel.loadHome() }
    androidx.compose.runtime.DisposableEffect(viewModel) { onDispose { viewModel.stopHome() } }

    var showManage by remember { mutableStateOf(false) }
    // The card last highlighted, for the Menu button's "Fix Match".
    var lastFocusedCard by remember { mutableStateOf<String?>(null) }
    var cardMenu by remember { mutableStateOf<VodItem?>(null) }
    var fixFor by remember { mutableStateOf<VodItem?>(null) }
    var providerItem by remember { mutableStateOf<VodItem?>(null) }
    // "See all" on a row: that row in Nuvio's See all grid, over this page.
    var seeAllUid by remember { mutableStateOf<String?>(null) }
    // The Sort list over See all.
    var sortingUid by remember { mutableStateOf<String?>(null) }
    // Tidy View: a Genres or Directors folder opened as its own page (its rows, with the hero).
    var folderId by remember { mutableStateOf(startFolder) }
    var opening by remember { mutableStateOf(false) }
    val focusEpoch by viewModel.homeFocusEpoch.collectAsStateWithLifecycle()
    var focusState by remember(viewModel, focusEpoch) { mutableStateOf(viewModel.homeFocusState) }
    var gridFocusState by remember(viewModel, focusEpoch) { mutableStateOf(viewModel.homeGridFocusState) }

    // Leaving this page (Back, the menu, opening a title): stop the trailer straight away, before
    // the switch animates. Tearing the trailer's player down mid-switch, while Home starts up its
    // own screen, made going back to Home lag.
    var trailersActive by remember { mutableStateOf(true) }
    // On Demand's own trailer player. The app's shared one belongs to Home: sharing it meant the
    // same player was attached to both pages while going back, and Android closed the app.
    val ownPool = remember {
        val entry = dagger.hilt.android.EntryPointAccessors.fromApplication(context.applicationContext, OnDemandPlayerEntryPoint::class.java)
        com.nuvio.tv.core.player.TrailerPlayerPool(
            context.applicationContext,
            entry.playerSettingsDataStore(),
            entry.trailerSettingsDataStore(),
            entry.youTubeExtractor()
        )
    }
    androidx.compose.runtime.DisposableEffect(ownPool) { onDispose { runCatching { ownPool.release() } } }
    // Home's hero backdrop, kept so it can be put back when you return to Home (the layout keeps
    // one app-wide "last backdrop", and this page would otherwise leave its own there).
    androidx.compose.runtime.LaunchedEffect(Unit) { OnDemandBackdropGuard.enter() }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val toolbarFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val downloadsFocus = remember { FocusRequester() }
    var returnToToolbar by rememberSaveable { mutableStateOf<String?>(null) }
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(lifecycleState) {
        if (lifecycleState != androidx.lifecycle.Lifecycle.State.RESUMED) return@LaunchedEffect
        val target = when (returnToToolbar) {
            "search" -> searchFocus
            "downloads" -> downloadsFocus
            else -> return@LaunchedEffect
        }
        androidx.compose.runtime.withFrameNanos { }
        if (runCatching { target.requestFocus() }.getOrDefault(false)) returnToToolbar = null
    }
    val openSearch = { returnToToolbar = "search"; onOpenSearch() }
    val openDownloads = { returnToToolbar = "downloads"; onOpenDownloads() }
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE, androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    trailersActive = false
                    viewModel.stopTrailers()
                    // Free the video hardware before Home needs it.
                    runCatching { ownPool.yield() }
                    OnDemandBackdropGuard.leave()
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    runCatching { ownPool.reclaim() }
                    trailersActive = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val base = homeSettings ?: HomeUiState()
    // Movies or Series: one at a time (mixed rows were confusing). Remembered while the app runs.
    var kind by remember { mutableStateOf(OnDemandHomeTab.last) }
    val hasMovies = VodKind.MOVIE in state.pendingKinds || (state.tidy && VodKind.MOVIE in state.availableKinds) || state.rows.any { it.type == com.nuvio.tv.domain.model.ContentType.MOVIE }
    val hasSeries = VodKind.SERIES in state.pendingKinds || (state.tidy && VodKind.SERIES in state.availableKinds) || state.rows.any { it.type == com.nuvio.tv.domain.model.ContentType.SERIES }
    // Only one kind available: show that one.
    val shownKind = when {
        kind == VodKind.SERIES && !hasSeries && hasMovies -> VodKind.MOVIE
        kind == VodKind.MOVIE && !hasMovies && hasSeries -> VodKind.SERIES
        else -> kind
    }
    val wantedType = if (shownKind == VodKind.SERIES) com.nuvio.tv.domain.model.ContentType.SERIES else com.nuvio.tv.domain.model.ContentType.MOVIE
    // Tidy View: its Trending, Popular and Top Rated rows (movies, then series), then its collections.
    // Until the page has been read, the Tidy View choice seen last on this TV: with the Modern Interface and Tidy View
    // the new header and placeholder rows show from the first frame (the old page used to flash first).
    val tidyCache = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("mui_on_demand", android.content.Context.MODE_PRIVATE)
    val tidyOn = startFolder != null || if (state.tidyKnown) state.tidy else remember { tidyCache.getBoolean("tidy", false) }
    LaunchedEffect(state.tidyKnown, state.tidy) { if (state.tidyKnown && startFolder == null) tidyCache.edit().putBoolean("tidy", state.tidy).apply() }
    LaunchedEffect(tidyOn) { if (!tidyOn) folderId = null }
    val modernTidy = com.nuvio.tv.livetv.ui.ModernLook.on && tidyOn && folderId == null && seeAllUid == null
    val inFolder = tidyOn && folderId != null
    val modern = com.nuvio.tv.livetv.ui.ModernLook.on
    val folderRowIds = remember(folderId, state.collections, modern, shownKind) {
        folderId?.let { viewModel.tidyFolderRows(it) }.orEmpty()
            // (Opened from Home there are no Movies and Series tabs: both rows, one under the other.)
            .filter { !modern || startFolder != null || it.startsWith("${shownKind.key}:") }
    }
    // A folder that went away (another playlist picked, nothing left in it): back to the page.
    LaunchedEffect(folderId, state.collections, state.tidyKnown) {
        val id = folderId ?: return@LaunchedEffect
        if (folderRowIds.isNotEmpty()) viewModel.openTidyFolderPage(id)
        else if (startFolder == null) folderId = null
        // Read, and nothing left in it (a playlist removed, the group hidden): back to Home.
        else if (state.tidyKnown && !state.loading) onLeaveFolder()
    }
    // A genre's Movies and Series rows are read side by side; whichever finished first used to
    // appear alone and take the highlight. The page waits for its first row (Movies), or for
    // it to be known empty; a row that never arrives is given up on after a few seconds.
    var folderWaited by remember(folderId) { mutableStateOf(false) }
    LaunchedEffect(folderId) { if (folderId != null) { kotlinx.coroutines.delay(6_000); folderWaited = true } }
    val folderHeld = inFolder && !folderWaited && folderRowIds.firstOrNull()?.let { first ->
        state.rows.none { it.catalogId == first } && first !in state.emptyFolders
    } == true
    val rows = remember(state.rows, wantedType, tidyOn, folderRowIds, folderHeld) {
        when {
            folderHeld -> emptyList()
            inFolder -> folderRowIds.mapNotNull { uid -> state.rows.firstOrNull { it.catalogId == uid } }
            tidyOn -> state.rows.filter { TidyIds.isListUid(it.catalogId) }
            else -> state.rows.filter { it.type == wantedType }
        }
    }
    var focusedRowUid by remember { mutableStateOf<String?>(null) }
    val rowFocused: (String?) -> Unit = { key ->
        rows.firstOrNull { it.stableKey() == key }?.catalogId?.let { uid ->
            focusedRowUid = uid
            viewModel.focusHomeRow(uid)
        }
    }
    fun switchTo(k: VodKind) {
        if (k == kind) return
        kind = k
        OnDemandHomeTab.last = k
        // A fresh start in the other list (the saved position belongs to the old one).
        focusState = HomeScreenFocusState()
        gridFocusState = HomeScreenFocusState()
        viewModel.homeFocusState = focusState
        viewModel.homeGridFocusState = gridFocusState
        focusedRowUid = null
    }
    val collections = remember(tidyOn, inFolder, modernTidy, state.collections, shownKind) {
        if (!tidyOn || inFolder) emptyList()
        else if (!modernTidy) state.collections
        else state.collections.mapNotNull { collection ->
            val folders = collection.folders.filter { folder ->
                folder.textCardLocked || folder.id in setOf(TidyIds.SORTING_FOLDER, TidyIds.FINDING_FOLDER) ||
                    viewModel.tidyFolderRows(folder.id).any { it.startsWith("${shownKind.key}:") }
            }
            collection.copy(folders = folders).takeIf { folders.isNotEmpty() }
        }
    }
    // A folder's page: its own focus, and Home's hero at the top (its best-trending titles).
    // (Opened from Home, coming back from a title lands on the same card.)
    var folderFocusState by remember(folderId) { mutableStateOf(if (startFolder != null) viewModel.homeFocusState else HomeScreenFocusState()) }
    var folderGridFocusState by remember(folderId) { mutableStateOf(if (startFolder != null) viewModel.homeGridFocusState else HomeScreenFocusState()) }
    val folderHero = remember(rows, inFolder) {
        if (!inFolder) emptyList() else rows.flatMap { it.items.take(6) }.filter { !it.background.isNullOrBlank() }.take(8)
    }
    // Home's banner (Classic and Grid layouts), when Home shows one: this week's trending titles with Tidy View on, else
    // the page's first titles that have a wide picture.
    val pickedNow by viewModel.pickedPlaylist.collectAsStateWithLifecycle()
    val bannerOn = base.heroSectionEnabled && base.homeLayout != HomeLayout.MODERN
    val bannerPick = remember(shownKind, tidyOn, pickedNow) { OnDemandBanner() }
    val mainBanner = remember(rows, bannerPick, bannerOn, inFolder, wantedType) {
        if (!bannerOn || inFolder) emptyList() else {
            val from = rows.filter { it.type == wantedType }
            val titles = if (tidyOn) from.firstOrNull { r -> r.items.any { viewModel.widePicture(it) != null } }?.items?.take(40).orEmpty()
                else from.take(6).flatMap { it.items.take(6) }.distinctBy { it.id }
            bannerPick.update(titles) { viewModel.widePicture(it) }
        }
    }
    val bannerIds = mainBanner.map { it.id }
    LaunchedEffect(bannerIds) { if (bannerIds.isNotEmpty()) viewModel.warmBanner(bannerIds) }
    // No picture found soon after the rows came in: the page goes on without a banner, rather than one pushing in later.
    var bannerWaited by remember(bannerPick) { mutableStateOf(false) }
    LaunchedEffect(bannerPick, rows.isEmpty()) { if (rows.isNotEmpty()) { kotlinx.coroutines.delay(4_000); bannerWaited = true } }
    val bannerLate = remember(bannerPick) { mutableStateOf(false) }
    if (bannerWaited && rows.isNotEmpty() && mainBanner.isEmpty() && !bannerPick.found) androidx.compose.runtime.SideEffect { bannerLate.value = true }
    val heroNow = if (inFolder) folderHero else if (bannerLate.value) emptyList() else mainBanner
    val heroWanted = if (inFolder) base.heroSectionEnabled && folderHero.isNotEmpty() else bannerOn && !bannerLate.value
    val homeRows = remember(rows, collections) { rows.map { HomeRow.Catalog(it) } + collections.map { HomeRow.CollectionRow(it) } }
    val gridItems = remember(rows, collections, base.homeLayout, heroNow, heroWanted) {
        if (base.homeLayout != HomeLayout.GRID) emptyList() else buildList {
            if (heroWanted && heroNow.isNotEmpty()) add(GridItem.Hero(heroNow))
            rows.forEach { r ->
                add(GridItem.SectionDivider(r.catalogName, r.catalogId, r.addonBaseUrl, r.addonId, r.apiType))
                r.items.forEach { add(GridItem.Content(it, r.addonBaseUrl, r.catalogId, r.catalogName, r.addonId)) }
                // The Grid layout only shows two or three rows of each group and cuts the rest
                // off; without a See all tile there (a group whose titles were all loaded already)
                // the rest of the group couldn't be reached. Any group that may not fit gets one.
                if (r.hasMore || r.items.size > 6) add(GridItem.SeeAll(r.catalogId, r.addonId, r.addonBaseUrl, r.apiType))
            }
            collections.forEach { c ->
                add(GridItem.CollectionHeader(c.id, c.title))
                c.folders.forEach { f -> add(GridItem.CollectionFolder(c.id, c.title, c.focusGlowEnabled, f)) }
            }
        }
    }
    val modernCache = remember { ModernCarouselRowBuildCache() }
    val modernPresentation by produceState(ModernHomePresentationState(), rows, collections, base.homeLayout) {
        if (base.homeLayout != HomeLayout.MODERN) return@produceState
        value = withContext(Dispatchers.Default) {
            buildModernHomePresentation(
                input = ModernHomePresentationInput(
                    homeRows = homeRows,
                    catalogRows = rows,
                    continueWatchingItems = emptyList(),
                    upcomingItems = emptyList(),
                    useLandscapePosters = base.modernLandscapePostersEnabled,
                    showCatalogTypeSuffix = false,
                    showFullReleaseDate = base.showFullReleaseDate,
                    showImdbRatings = base.homeImdbRatingsVisibility.showRatings,
                    localeTag = com.nuvio.tv.LocaleCache.localeTag
                ),
                cache = modernCache,
                context = context
            )
        }
    }
    // Home's settings, with this page's rows and its own banner (no Continue Watching: that belongs to Home).
    val ui = base.copy(
        catalogRows = rows,
        homeRows = homeRows,
        gridItems = gridItems,
        continueWatchingItems = emptyList(),
        upcomingItems = emptyList(),
        heroItems = heroNow,
        heroSectionEnabled = heroWanted,
        // (The Grid layout waits a moment for the banner only when there are catalogs for one.)
        heroCatalogKeys = if (heroWanted) listOf(VodHomeIds.ADDON_ID) else emptyList(),
        isLoading = state.loading,
        error = null,
        modernHomePresentation = modernPresentation,
        heroEnrichmentEnabled = false,
        // No trailers while leaving the page (see trailersActive).
        focusedPosterBackdropTrailerEnabled = base.focusedPosterBackdropTrailerEnabled && trailersActive,
        catalogAddonNameEnabled = false,
        catalogTypeSuffixEnabled = false
    )
    val posterCardStyle = remember(ui.posterCardWidthDp, ui.posterCardCornerRadiusDp) {
        PosterCardStyle(
            width = ui.posterCardWidthDp.dp,
            height = (ui.posterCardWidthDp * 1.5f).roundToInt().dp,
            cornerRadius = ui.posterCardCornerRadiusDp.dp,
            focusedBorderWidth = PosterCardDefaults.Style.focusedBorderWidth,
            focusedScale = PosterCardDefaults.Style.focusedScale
        )
    }

    // Opening a card: Nuvio's details page (Play there plays your provider's copy), or the
    // provider's own details for titles your addons don't know.
    val open: (String) -> Unit = { metaId ->
        if (!opening) {
            opening = true
            scope.launch {
                try {
                    when (val t = viewModel.homeTarget(metaId) ?: return@launch) {
                        is OnDemandTarget.Details -> onOpenDetail(t.itemId, t.itemType, t.addonBaseUrl, t.uid)
                        is OnDemandTarget.Provider -> providerItem = t.item
                    }
                } finally { opening = false }
            }
        }
    }
    val onNavigateToDetail: (String, String, String) -> Unit = { id, _, _ -> open(id) }
    // The locked Adult card: the parental PIN first; once right, the page redraws with the
    // Adult rows and the folder opens by itself.
    var adultPin by remember { mutableStateOf(false) }
    var adultPinWrong by remember { mutableStateOf(false) }
    var pendingFolder by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingFolder, state.collections) {
        val id = pendingFolder ?: return@LaunchedEffect
        if (!viewModel.isTidyFolderLocked(id) && viewModel.tidyFolderRows(id).isNotEmpty()) {
            pendingFolder = null
            viewModel.openTidyFolderPage(id)
            folderId = id
        }
    }
    // A Genres or Directors folder: its own page (a genre's movies and series rows, trending first).
    val openFolder: (String, String) -> Unit = { collectionId, id ->
        if (collectionId == TidyIds.GENRES && viewModel.isTidyFolderLocked(id)) {
            adultPinWrong = false
            adultPin = true
        } else if ((collectionId == TidyIds.GENRES || collectionId == TidyIds.DIRECTORS) && viewModel.tidyFolderRows(id).isNotEmpty()) {
            // (The first-time "Sorting into genres" / "Finding directors" cards have nothing to open.)
            viewModel.openTidyFolderPage(id)
            folderId = id
        }
    }
    // Holding OK on a genre or director: hide it (Manage VOD Groups shows what's hidden and brings it back).
    var folderMenu by remember { mutableStateOf<String?>(null) }
    val folderLongPress: ((String, String) -> Unit)? = if (!tidyOn) null else { collectionId, id ->
        if ((collectionId == TidyIds.GENRES || collectionId == TidyIds.DIRECTORS) && viewModel.canHideTidyFolder(id)) folderMenu = id
    }
    val onItemFocus: (MetaPreview) -> Unit = { lastFocusedCard = it.id; viewModel.focusHome(it.id, seeAllUid ?: focusedRowUid) }
    // Grid layout: "On Demand - <playlist>" at the top, for the title you're on.
    val homeHeader by viewModel.homeHeader.collectAsStateWithLifecycle()
    val loadMore: (String, String, String) -> Unit = { catalogId, _, _ -> viewModel.loadMoreHome(catalogId) }
    // The watched mark, as on Home. A stable lambda that reads the latest watched lists, so
    // a change only redraws the cards (not the whole page).
    val watchedSets = viewModel.watched.collectAsStateWithLifecycle()
    val isWatched: (MetaPreview) -> Boolean = remember(viewModel) {
        { card: MetaPreview -> viewModel.isWatched(card, watchedSets.value) }
    }
    // Holding OK on a card: Home's options (Go to details, Add to Library, Mark as watched),
    // using the title as your addons know it. Titles only your provider has open their details.
    val posterOptions: com.nuvio.tv.ui.components.posteroptions.PosterOptionsViewModel = hiltViewModel()
    val optionsState by posterOptions.controller.state.collectAsStateWithLifecycle()
    var optionsUid by remember { mutableStateOf<String?>(null) }
    var optionsItem by remember { mutableStateOf<VodItem?>(null) }
    val longPress: (MetaPreview) -> Unit = { card ->
        if (!opening) {
            opening = true
            scope.launch {
                try {
                    val options = viewModel.homeOptions(card.id) ?: return@launch
                    val target = options.details
                    if (target != null) {
                        optionsUid = options.item.uid
                        optionsItem = options.item
                        posterOptions.controller.show(target.first, target.second)
                    } else {
                        providerItem = options.item
                    }
                } finally { opening = false }
            }
        }
    }
    val onCatalogLongPress: (MetaPreview, String) -> Unit = { card, _ -> longPress(card) }

    // Trailers: On Demand's own (found with Nuvio's trailer service), following Nuvio's trailer
    // settings through the layout, and never shared with Home.
    val trailerUrls: Map<String, String> = if (trailersActive) viewModel.trailerUrls else emptyMap()
    val trailerAudioUrls: Map<String, String> = if (trailersActive) viewModel.trailerAudioUrls else emptyMap()
    val requestTrailerById: (String, String, String?, String) -> Unit = { itemId, _, _, _ ->
        if (trailersActive) viewModel.requestTrailer(itemId)
    }
    val requestTrailerForItem: (MetaPreview) -> Unit = { item -> if (trailersActive) viewModel.requestTrailer(item.id) }

    // Back opens the menu, like on every other menu page. Added here because otherwise Back
    // went to the page underneath (Home) on this one. The layouts' own Back handling (scroll a
    // row back to its start, close a full screen trailer) and any open dialog still come first,
    // and with the menu open Back is left to the app (exit).
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    val sidebarOpen = com.nuvio.tv.LocalSidebarExpanded.current
    val topFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val topContentFocus = com.nuvio.tv.LocalContentFocusRequester.current
    // Tidy View's own rows: first back to the start of the row, like Home's rows.
    val rowBack = com.nuvio.tv.livetv.mui.rememberMuiRowBack()
    androidx.activity.compose.BackHandler(enabled = !sidebarOpen) { if (!rowBack()) openSidebar() }
    // In a folder's page: Back returns to Tidy View (See all over it handles its own Back).
    androidx.activity.compose.BackHandler(enabled = inFolder && seeAllUid == null) { if (startFolder != null) onLeaveFolder() else folderId = null }

    if (adultPin) {
        com.nuvio.tv.livetv.ui.TextInputDialog(
            title = if (adultPinWrong) stringResource(R.string.account_error_incorrect_pin)
                else stringResource(R.string.profile_pin_unlock_title, stringResource(R.string.iptv_od_adult)),
            initial = "",
            hint = stringResource(R.string.iptv_od_pin),
            confirmLabel = stringResource(R.string.iptv_od_unlock),
            numeric = true,
            secret = true,
            onDismiss = { adultPin = false },
            onConfirm = { pin ->
                if (viewModel.unlockAdult(pin)) {
                    adultPin = false
                    pendingFolder = TidyIds.ADULT_FOLDER
                } else adultPinWrong = true
            }
        )
    }
    // The same background as the other Modern pages, also behind Home's layouts.
    val pagePlace = remember { BackdropPage() }
    val pageCoat = rememberPageCoat(pagePlace)
    // Tidy View's cards are the size Home's are (Settings > Layout), not the guide's Interface size.
    val tidyCards = tidyCardSize(ui.homeLayout, ui.posterCardWidthDp, ui.posterCardCornerRadiusDp, com.nuvio.tv.ui.components.LocalLandscapePosterMode.current)
    val realDensity = androidx.compose.ui.platform.LocalDensity.current
    val pageState = androidx.compose.foundation.lazy.rememberLazyListState()
    val pageConfig = androidx.compose.ui.platform.LocalConfiguration.current
    // The top bar, and where the page's titles start below it (measured, as it follows the menu pill and the Interface size).
    val showBar = seeAllUid == null && !inFolder
    var barEndPx by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val topInset = when {
        !showBar -> 0.dp
        barEndPx > 0f -> (barEndPx / realDensity.density).dp
        else -> (95f * pageConfig.screenWidthDp / 1280f).dp
    }
    androidx.compose.runtime.CompositionLocalProvider(
        com.nuvio.tv.core.player.LocalTrailerPlayerPool provides ownPool,
        LocalPageCoat provides pageCoat,
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPlaced { pagePlace.place = it }
            .onPreviewKeyEvent { e ->
                // Menu button: Manage VOD Groups, from anywhere on the page.
                if (e.type == KeyEventType.KeyDown && e.key == Key.Menu) {
                    // On a title: Fix Match or Manage VOD Groups. Elsewhere: Manage VOD Groups.
                    val item = lastFocusedCard?.let { viewModel.homeItem(it) }
                    if (item != null) cardMenu = item else showManage = true
                    true
                } else false
            }
    ) {
        when {
            modernTidy -> com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale(1280f) {
                val landscape = tidyCards.landscape
                val screenW = pageConfig.screenWidthDp.dp
                val screenH = pageConfig.screenHeightDp.dp
                // Modern: the rows take Home's part of the screen, under the hero. Otherwise all of it below the top bar.
                val modernHero = ui.homeLayout == HomeLayout.MODERN
                val rowsHeight = screenH * modernRowsFraction(landscape)
                // Where the rows' first card (and the hero's text) starts, in the TV's own measure.
                val edge = with(androidx.compose.ui.platform.LocalDensity.current) { com.nuvio.tv.livetv.mui.MuiMargin.toPx() } / realDensity.density
                val kindRows = rows.filter { it.type == wantedType }
                // Directors are movies only: not on the Series tab.
                val kindCollections = collections.filter { shownKind == VodKind.MOVIE || it.id != TidyIds.DIRECTORS }
                // Opened fresh: from the top. Back from a title, See all or a folder: where you were.
                val cameBack = remember { MuiTidyFocus.leftFromCard }
                LaunchedEffect(Unit) { if (!cameBack) pageState.scrollToItem(0) }
                // The other kind starts at its top.
                var listedKind by remember { mutableStateOf(shownKind) }
                LaunchedEffect(shownKind) { if (listedKind != shownKind) { listedKind = shownKind; pageState.scrollToItem(0) } }
                var spot by remember { mutableStateOf(if (cameBack) MuiTidyFocus.spot else null) }
                // Before anything is highlighted (or when what was is gone): the page's first title.
                val spotNow = spot?.takeIf { s -> kindRows.any { r -> r.catalogId == s.row && r.items.any { it.id == s.id } } || kindCollections.any { c -> c.id == s.row && c.folders.any { it.id == s.id } } }
                    ?: kindRows.firstOrNull()?.let { r -> r.items.firstOrNull()?.let { TidySpot(r.catalogId, it.id) } }
                    ?: kindCollections.firstOrNull()?.let { c -> c.folders.firstOrNull()?.let { TidySpot(c.id, it.id) } }
                val showBanner = !modernHero && heroNow.isNotEmpty()
                var bannerTitle by remember(heroNow.firstOrNull()?.id) { mutableStateOf(heroNow.firstOrNull()) }
                val bannerAt = rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
                // The hero's trailer plays behind the page, so the background leaves its spot open.
                Box(Modifier.fillMaxSize().pageCoatAroundTrailer(
                    pageCoat, com.nuvio.tv.core.player.LocalBackgroundTrailerController.current, com.nuvio.tv.ui.screens.home.HOME_HERO_TRAILER_OWNER,
                )) {
                    // The hero is Home's, in the TV's own measure (not the Interface size the top bar follows).
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides realDensity) {
                        if (modernHero) TidyModernHero(
                            spot = spotNow, rows = kindRows, collections = kindCollections, kind = shownKind, ui = ui,
                            topInset = topInset, screenWidth = screenW, screenHeight = screenH, rowsHeight = rowsHeight,
                            startPadding = edge.dp + 4.dp * tidyCards.scale, landscape = landscape,
                            viewModel = viewModel, trailersActive = trailersActive,
                        ) else if (showBanner) OnDemandBannerPicture(
                            item = bannerTitle,
                            fullPage = ui.homeLayout == HomeLayout.CLASSIC,
                            scrolledPx = { if (pageState.firstVisibleItemIndex > 0) null else pageState.firstVisibleItemScrollOffset },
                        )
                    }
                    val stillLoading = (state.loading || !state.tidyKnown || state.pendingKinds.isNotEmpty()) && rows.isEmpty() && collections.isEmpty()
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .then(if (modernHero) Modifier.height(with(androidx.compose.ui.platform.LocalDensity.current) { (rowsHeight.value * realDensity.density).toDp() })
                                else Modifier.fillMaxSize().padding(top = with(androidx.compose.ui.platform.LocalDensity.current) { (topInset.value * realDensity.density).toDp() }))
                            .padding(horizontal = com.nuvio.tv.livetv.mui.MuiMargin)
                    ) {
                        if (stillLoading) TidyAtHomeSize(realDensity, tidyCards) { MuiTidyPlaceholder() }
                        else if (rows.isEmpty() && collections.isEmpty()) Column(Modifier.fillMaxWidth().padding(top = if (modernHero) 0.dp else 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            LiveText(stringResource(R.string.iptv_od_nothing_yet), size = 20.sp, weight = FontWeight.SemiBold, color = NuvioTheme.colors.TextPrimary)
                            Spacer(Modifier.height(6.dp))
                            LiveText(stringResource(R.string.iptv_od_nothing_yet_hint), size = 14.sp, color = NuvioTheme.colors.TextSecondary)
                        }
                        else TidyAtHomeSize(realDensity, tidyCards) { MuiTidyBody(
                            rows = kindRows,
                            collections = kindCollections,
                            showLabels = ui.posterLabelsEnabled,
                            isWatched = isWatched,
                            folderCount = { id -> viewModel.tidyFolderCount(id, shownKind) },
                            contentFocus = topContentFocus,
                            onOpen = { open(it) },
                            onLong = longPress,
                            onCardFocus = onItemFocus,
                            onSeeAll = { seeAllUid = it },
                            onLoadMore = { viewModel.loadMoreHome(it) },
                            onFolder = openFolder,
                            onFolderLong = folderLongPress,
                            pageState = pageState,
                            pinRows = modernHero || showBanner,
                            onSpot = { spot = it; MuiTidyFocus.spot = it },
                            banner = if (!showBanner) null else ({ requester, onFocus ->
                                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides realDensity) {
                                    com.nuvio.tv.ui.components.HeroCarousel(
                                        items = heroNow.asStable(),
                                        onItemClick = { MuiTidyFocus.leftFromCard = true; open(it.id) },
                                        onItemFocus = { onFocus(); onItemFocus(it) },
                                        onActiveItemChanged = { item ->
                                            bannerTitle = item
                                            bannerAt.intValue = heroNow.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                                        },
                                        focusRequester = requester,
                                        showImdbRatings = ui.homeImdbRatingsVisibility.showRatings,
                                        showBackdrop = false,
                                        initialActiveIndex = bannerAt.intValue,
                                        mdbListShowOnHero = ui.mdbListShowOnHero,
                                        mdbListRatingOrder = ui.mdbListRatingOrder,
                                        descriptionAutoScrollEnabled = ui.heroDescriptionAutoScrollEnabled,
                                        height = (400.dp - topInset).coerceAtLeast(240.dp),
                                        textStart = 4.dp * tidyCards.scale,
                                    )
                                }
                            }),
                        ) }
                    }
                }
            } }
            (state.loading || (!tidyOn && shownKind in state.pendingKinds) || (tidyOn && state.pendingKinds.isNotEmpty())) && rows.isEmpty() && collections.isEmpty() && seeAllUid == null ->
                Box(Modifier.fillMaxSize().muiScreenBackground(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            // A folder's page while its rows are read (or, read and empty, saying so).
            inFolder && rows.isEmpty() && seeAllUid == null -> Box(Modifier.fillMaxSize().muiScreenBackground(), contentAlignment = Alignment.Center) {
                if (folderRowIds.isNotEmpty() && folderRowIds.all { it in state.emptyFolders }) LiveText(
                    stringResource(R.string.iptv_od_folder_empty), size = 18.sp, color = NuvioTheme.colors.TextSecondary
                ) else LoadingIndicator()
            }
            rows.isEmpty() && collections.isEmpty() && seeAllUid == null -> Column(Modifier.fillMaxSize().muiScreenBackground(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                LiveText(stringResource(R.string.iptv_od_nothing_yet), size = 20.sp, weight = FontWeight.SemiBold, color = NuvioTheme.colors.TextPrimary)
                Spacer(Modifier.height(6.dp))
                LiveText(
                    stringResource(R.string.iptv_od_nothing_yet_hint),
                    size = 14.sp, color = NuvioTheme.colors.TextSecondary
                )
            }
            seeAllUid != null -> Box(Modifier.fillMaxSize().pageCoatEdges(pageCoat, side = 36.dp, bottom = 56.dp)) {
                val seeAllRow = state.rows.firstOrNull { it.catalogId == seeAllUid }
                LaunchedEffect(seeAllUid, seeAllRow?.items?.size) { seeAllUid?.let { viewModel.enrichSeeAll(it) } }
                val trendSeeAll = seeAllUid?.let { TidyIds.isListUid(it) } == true
                OnDemandSeeAll(
                    title = seeAllUid?.let { viewModel.tidyFolderTitle(it) },
                    empty = seeAllUid in state.emptyFolders,
                    row = seeAllRow,
                    posterCardStyle = posterCardStyle,
                    showLabels = ui.posterLabelsEnabled,
                    onOpen = { open(it) },
                    onFocus = onItemFocus,
                    onLoadMore = { seeAllUid?.let { viewModel.loadMoreHome(it) } },
                    onBack = { viewModel.stopSeeAll(); seeAllUid = null },
                    // The group's own sort, else Default Sort Order.
                    // Trending, Popular and Top Rated keep TMDB's order: no Sort there.
                    sortLabel = seeAllUid?.takeIf { !trendSeeAll }?.let { uid ->
                        sortLabel(state.groups.firstOrNull { it.uid == uid }?.sort ?: viewModel.savedSort(uid)) ?: viewModel.defaultSortLabel()
                    },
                    onSort = { sortingUid = seeAllUid },
                    isWatched = isWatched,
                    onLongPress = longPress
                )
            }
            else -> Box(Modifier.fillMaxSize().pageCoatEdges(pageCoat, side = 36.dp, bottom = 56.dp)) { androidx.compose.runtime.key(focusEpoch, folderId) { when (ui.homeLayout) {
                HomeLayout.CLASSIC -> ClassicHomeContent(
                    uiState = ui,
                    posterCardStyle = posterCardStyle,
                    focusState = if (inFolder) folderFocusState else focusState,
                    trailerPreviewUrls = trailerUrls,
                    trailerPreviewAudioUrls = trailerAudioUrls,
                    onNavigateToDetail = onNavigateToDetail,
                    onContinueWatchingClick = {},
                    onContinueWatchingDetails = {},
                    onContinueWatchingStartFromBeginning = {},
                    onContinueWatchingPlayManually = {},
                    showContinueWatchingManualPlayOption = false,
                    onNavigateToCatalogSeeAll = { catalogId, _, _ -> seeAllUid = catalogId },
                    onNavigateToFolderDetail = openFolder,
                    onFolderLongPress = folderLongPress,
                    onRemoveContinueWatching = { _, _, _, _ -> },
                    isCatalogItemWatched = isWatched,
                    onCatalogItemLongPress = onCatalogLongPress,
                    onRequestTrailerPreview = requestTrailerForItem,
                    onItemFocus = onItemFocus,
                    catalogSeeAllLabel = stringResource(R.string.iptv_od_see_all),
                    onSaveFocusState = { vi, vo, rk, ikm, m, ma, ri, ii ->
                      if (inFolder) {
                        folderFocusState = folderFocusState.copy(
                            verticalScrollIndex = vi, verticalScrollOffset = vo, focusedRowKey = rk,
                            focusedItemKeyByRow = ikm, catalogRowScrollStates = m, catalogRowScrollAnchors = ma,
                            focusedRowIndex = ri, focusedItemIndex = ii, hasSavedFocus = true
                        ).also { if (startFolder != null) viewModel.homeFocusState = it }
                      } else if (focusEpoch == viewModel.homeFocusEpoch.value) {
                        focusState = focusState.copy(
                            verticalScrollIndex = vi, verticalScrollOffset = vo, focusedRowKey = rk,
                            focusedItemKeyByRow = ikm, catalogRowScrollStates = m, catalogRowScrollAnchors = ma,
                            focusedRowIndex = ri, focusedItemIndex = ii, hasSavedFocus = true
                        ).also { viewModel.homeFocusState = it }
                      }
                    },
                    onFocusedRowKeyChanged = rowFocused,
                    scrollToTopTrigger = 0,
                    onRequestLazyCatalogLoad = {},
                    topInset = topInset
                )
                HomeLayout.GRID -> GridHomeContent(
                    uiState = ui,
                    gridFocusState = if (inFolder) folderGridFocusState else gridFocusState,
                    onNavigateToDetail = onNavigateToDetail,
                    onContinueWatchingClick = {},
                    onContinueWatchingDetails = {},
                    onContinueWatchingStartFromBeginning = {},
                    onContinueWatchingPlayManually = {},
                    showContinueWatchingManualPlayOption = false,
                    onNavigateToCatalogSeeAll = { catalogId, _, _ -> seeAllUid = catalogId },
                    onNavigateToFolderDetail = openFolder,
                    onFolderLongPress = folderLongPress,
                    onRemoveContinueWatching = { _, _, _, _ -> },
                    isCatalogItemWatched = isWatched,
                    onCatalogItemLongPress = onCatalogLongPress,
                    posterCardStyle = posterCardStyle,
                    onItemFocus = onItemFocus,
                    catalogSeeAllLabel = stringResource(R.string.iptv_od_see_all),
                    stickyTitle = if (inFolder) folderId?.let { viewModel.tidyFolderName(it) } ?: homeHeader else homeHeader,
                    onSaveGridFocusState = { vi, vo, key ->
                      if (inFolder) {
                        folderGridFocusState = folderGridFocusState.copy(verticalScrollIndex = vi, verticalScrollOffset = vo, focusedItemKey = key, hasSavedFocus = true)
                            .also { if (startFolder != null) viewModel.homeGridFocusState = it }
                      } else if (focusEpoch == viewModel.homeFocusEpoch.value) {
                        gridFocusState = gridFocusState.copy(verticalScrollIndex = vi, verticalScrollOffset = vo, focusedItemKey = key, hasSavedFocus = true)
                        viewModel.homeGridFocusState = gridFocusState
                      }
                    },
                    onFocusedRowKeyChanged = rowFocused,
                    scrollToTopTrigger = 0,
                    topInset = topInset
                )
                HomeLayout.MODERN -> ModernHomeContent(
                    uiState = ui,
                    modernPresentation = modernPresentation,
                    focusState = if (inFolder) folderFocusState else focusState,
                    // On Demand has no hero enrichment: always empty, as before Nuvio made these State.
                    enrichingItemId = remember { mutableStateOf<String?>(null) },
                    enrichedPreviews = remember { mutableStateOf(emptyMap<String, MetaPreview>()) },
                    failedEnrichmentIds = remember { mutableStateOf(emptySet<String>()) },
                    trailerPreviewUrls = trailerUrls,
                    trailerPreviewAudioUrls = trailerAudioUrls,
                    onNavigateToDetail = onNavigateToDetail,
                    onContinueWatchingClick = {},
                    onContinueWatchingStartFromBeginning = {},
                    onContinueWatchingPlayManually = {},
                    showContinueWatchingManualPlayOption = false,
                    onRequestTrailerPreview = requestTrailerById,
                    onLoadMoreCatalog = loadMore,
                    onRemoveContinueWatching = { _, _, _, _ -> },
                    isCatalogItemWatched = isWatched,
                    onCatalogItemLongPress = onCatalogLongPress,
                    onNavigateToFolderDetail = openFolder,
                    onFolderLongPress = folderLongPress,
                    onItemFocus = onItemFocus,
                    onPreloadAdjacentItem = {},
                    onTopRowUp = if (!inFolder) ({ toolbarFocus.requestFocus() }) else null,
                    onSaveFocusState = { vi, vo, rk, ikm, m, ma, ri, ii ->
                      if (inFolder) {
                        folderFocusState = folderFocusState.copy(
                            verticalScrollIndex = vi, verticalScrollOffset = vo, focusedRowKey = rk,
                            focusedItemKeyByRow = ikm, catalogRowScrollStates = m, catalogRowScrollAnchors = ma,
                            focusedRowIndex = ri, focusedItemIndex = ii, hasSavedFocus = true
                        ).also { if (startFolder != null) viewModel.homeFocusState = it }
                      } else if (focusEpoch == viewModel.homeFocusEpoch.value) {
                        focusState = focusState.copy(
                            verticalScrollIndex = vi, verticalScrollOffset = vo, focusedRowKey = rk,
                            focusedItemKeyByRow = ikm, catalogRowScrollStates = m, catalogRowScrollAnchors = ma,
                            focusedRowIndex = ri, focusedItemIndex = ii, hasSavedFocus = true
                        ).also { viewModel.homeFocusState = it }
                      }
                    },
                    onFocusedRowKeyChanged = rowFocused,
                    scrollToTopTrigger = 0,
                    onRequestLazyCatalogLoad = {},
                    topInset = topInset
                )
            } } }
        }

        // The top bar, the same with Tidy View on or off (not over See all or a folder's page).
        if (showBar) com.nuvio.tv.livetv.mui.MuiTheme { com.nuvio.tv.livetv.mui.MuiScale(1280f) {
            val choices by viewModel.playlistChoices.collectAsStateWithLifecycle()
            val picked by viewModel.pickedPlaylist.collectAsStateWithLifecycle()
            val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { BAR_GAP.toPx() }
            Box(Modifier.fillMaxSize().muiPageFrame()) {
                Box(
                    Modifier
                        .onGloballyPositioned { bar ->
                            val page = pagePlace.place?.takeIf { it.isAttached } ?: return@onGloballyPositioned
                            barEndPx = page.localPositionOf(bar, androidx.compose.ui.geometry.Offset(0f, bar.size.height.toFloat())).y + gapPx
                        }
                        // Down from these buttons: into the titles. In the Grid layout there's nothing
                        // directly below them for Down to find, so it went nowhere (you had to go out to
                        // the menu and back); then it goes to where the page's highlight was.
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                            if (topFocusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)) true
                            else { runCatching { topContentFocus.requestFocus() }; true }
                        }
                ) {
                    MuiTidyHeader(
                        // Which playlist the page shows: only when two or more have movies or series.
                        playlist = if (choices.count { !it.hidden } > 1) ({ PlaylistPicker(choices, picked, onPick = { viewModel.pickPlaylist(it) }) }) else null,
                        moviesSelected = shownKind == VodKind.MOVIE,
                        showKinds = hasMovies && hasSeries,
                        onMovies = { switchTo(VodKind.MOVIE) },
                        onSeries = { switchTo(VodKind.SERIES) },
                        onDownloads = openDownloads,
                        downloadsFocus = downloadsFocus,
                        tidyOn = tidyOn,
                        onTidy = { viewModel.setTidy(!tidyOn) },
                        tidyFocus = toolbarFocus,
                        onSearch = openSearch,
                        searchFocus = searchFocus,
                        onSettings = { showManage = true },
                    )
                }
            }
        } }
    }

    }

    sortingUid?.let { uid ->
        val saved = state.groups.firstOrNull { it.uid == uid }?.sort
        VodSortPicker(
            title = state.rows.firstOrNull { it.catalogId == uid }?.catalogName?.let { stringResource(R.string.iptv_od_sort_title, it) } ?: stringResource(R.string.iptv_od_sort_this_group),
            current = VodSort.parse(saved)?.first,
            useDefaultLabel = stringResource(R.string.iptv_od_sort_default, viewModel.defaultSortLabel()),
            onPick = { picked -> sortingUid = null; viewModel.setGroupSort(uid, picked) },
            onDismiss = { sortingUid = null }
        )
    }

    cardMenu?.let { item ->
        val first = remember { androidx.compose.ui.focus.FocusRequester() }
        com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = { cardMenu = null }, width = 460.dp) {
            com.nuvio.tv.livetv.ui.LiveText(OnDemandDatabase.displayTitle(item.name), size = 20.sp, weight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 2)
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                com.nuvio.tv.livetv.ui.MenuItem(stringResource(R.string.iptv_od_fix_match), Modifier.focusRequester(first)) { cardMenu = null; fixFor = item }
                com.nuvio.tv.livetv.ui.MenuItem(stringResource(R.string.iptv_od_manage_groups)) { cardMenu = null; showManage = true }
            }
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
    }
    folderMenu?.let { id ->
        val first = remember { androidx.compose.ui.focus.FocusRequester() }
        com.nuvio.tv.livetv.ui.LiveDialog(onDismiss = { folderMenu = null }, width = 460.dp) {
            com.nuvio.tv.livetv.ui.LiveText(viewModel.tidyFolderName(id).orEmpty(), size = 20.sp, weight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 2)
            androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
            androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                com.nuvio.tv.livetv.ui.MenuItem(stringResource(R.string.iptv_od_hide), Modifier.focusRequester(first)) { folderMenu = null; viewModel.hideTidyFolder(id) }
                com.nuvio.tv.livetv.ui.MenuItem(stringResource(R.string.iptv_od_manage_groups)) { folderMenu = null; showManage = true }
            }
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
    }
    fixFor?.let { item ->
        FixMatchFor(item, viewModel) { fixFor = null }
    }
    if (showManage) {
        // With Tidy View on, its parts and what you hid there come first.
        val tidySettings = remember { if (tidyOn) viewModel.tidySettings() else null }
        ManageVodGroupsPanel(
            groups = state.groups,
            defaultSortLabel = viewModel.defaultSortLabel(),
            tidy = tidySettings,
            onDone = { edited, tidyHidden -> showManage = false; viewModel.saveGroups(edited, tidyHidden) },
            onReset = { showManage = false; viewModel.resetGroups(tidyToo = tidySettings != null) },
            onDismiss = { showManage = false }
        )
    }
    com.nuvio.tv.ui.components.posteroptions.PosterOptionsHost(
        state = optionsState,
        controller = posterOptions.controller,
        onNavigateToDetail = { id, type, addonBaseUrl ->
            onOpenDetail(id, type, addonBaseUrl.ifBlank { null }, optionsUid.orEmpty())
        },
        // Holding OK on a title that found the wrong match: pick the right one.
        extraLabel = stringResource(R.string.iptv_od_fix_match),
        onExtra = { optionsItem?.let { fixFor = it } }
    )
    providerItem?.let { item ->
        ProviderDetailDialog(
            item = item,
            viewModel = viewModel,
            onDismiss = { providerItem = null },
            onFixMatch = { providerItem = null; fixFor = item },
            onPlay = { url, title, poster, season, episode, episodeName, adult ->
                providerItem = null
                // Played with the title's id, so Nuvio tracks progress: resumes, and Continue Watching.
                onPlay(
                    url, title, if (item.kind == VodKind.SERIES) "series" else "movie", poster,
                    if (adult) "" else VodHomeIds.metaId(item.uid), OnDemandDatabase.displayTitle(item.name), season, episode, episodeName
                )
            }
        )
    }
}

/** Fix Match for an On Demand title: search and pick the right movie or show. */
@Composable
internal fun FixMatchFor(item: VodItem, viewModel: OnDemandViewModel, onDone: () -> Unit) {
    val pin = viewModel.pinnedNow(item)
    com.nuvio.tv.livetv.ui.FixMatchDialog(
        title = OnDemandDatabase.displayTitle(item.name),
        initialQuery = pin?.meta?.name ?: OnDemandDatabase.displayTitle(item.name).let { OnDemandDatabase.withoutTrailingYear(it) ?: it },
        initialSeries = item.kind == VodKind.SERIES,
        initialYear = if (pin == null) item.year else null,
        scopeNote = stringResource(R.string.iptv_od_fix_scope),
        hasFix = pin != null,
        current = com.nuvio.tv.livetv.data.TitleMatchFixes.currentOf(pin),
        search = { q, kind, year -> viewModel.searchMatches(q, kind, year) },
        onPick = { c -> onDone(); viewModel.pickMatch(item, c) },
        onReset = { onDone(); viewModel.pickMatch(item, null) },
        onDismiss = onDone
    )
}

/** The playlist button at the top of the page and its list, opened just below it. */
@Composable
private fun PlaylistPicker(
    choices: List<OnDemandViewModel.VodPlaylistChoice>,
    picked: String?,
    onPick: (String?) -> Unit
) {
    val colors = NuvioTheme.colors
    var open by remember { mutableStateOf(false) }
    val label = choices.firstOrNull { it.id == picked }?.name ?: stringResource(R.string.iptv_od_all_playlists)
    Box {
        MuiPlaylistButton(label, onClick = { open = true })
        if (open) {
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
            androidx.compose.ui.window.Popup(
                popupPositionProvider = remember(gap) { BelowButton(gap) },
                onDismissRequest = { open = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)
            ) {
                val first = remember { androidx.compose.ui.focus.FocusRequester() }
                Column(
                    Modifier
                        .width(340.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(com.nuvio.tv.livetv.ui.muiSheetColor("solid"))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    LiveText(stringResource(R.string.iptv_od_show_from), size = 12.sp, weight = FontWeight.SemiBold, color = colors.TextSecondary,
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp))
                    PlaylistChoiceRow(stringResource(R.string.iptv_od_all_playlists), null, selected = picked == null, enabled = true,
                        modifier = if (picked == null) Modifier.focusRequester(first) else Modifier) { open = false; onPick(null) }
                    choices.forEach { c ->
                        PlaylistChoiceRow(c.name, c.detail, selected = c.id == picked, enabled = !c.hidden,
                            modifier = if (c.id == picked) Modifier.focusRequester(first) else Modifier) { open = false; onPick(c.id) }
                    }
                }
                LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
            }
        }
    }
}

@Composable
private fun PlaylistChoiceRow(name: String, detail: String?, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = NuvioTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val text = when {
        !enabled -> colors.TextTertiary
        else -> colors.TextPrimary
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .muiRowFocus(focused, shape)
            .onFocusChanged { focused = it.isFocused }
            // A hidden playlist can still be highlighted (to read why it's dimmed) but not picked.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { if (enabled) onClick() }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = colors.Secondary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            LiveText(name, size = 16.sp, weight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = text, maxLines = 1)
            if (detail != null) LiveText(detail, size = 12.sp, color = if (focused) colors.Background.copy(alpha = 0.75f) else colors.TextSecondary, maxLines = 1)
        }
    }
}

/** The space between the top bar and the page's titles. */
private val BAR_GAP = 18.dp

/** Puts the playlist list just below its button, left edges lined up, kept on screen. */
private class BelowButton(private val gapPx: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize
    ): androidx.compose.ui.unit.IntOffset {
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val y = (anchorBounds.bottom + gapPx).coerceAtMost((windowSize.height - popupContentSize.height).coerceAtLeast(0))
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

/** Home's trailer lookup, shared with the On Demand page (results keyed by the real title id). */
class OnDemandTrailers(
    val urls: Map<String, String>,
    val audioUrls: Map<String, String>,
    val requestById: (itemId: String, title: String, releaseInfo: String?, apiType: String) -> Unit,
    val requestItem: (MetaPreview) -> Unit
)

/** The Movies / Series choice, remembered while the app runs. */
object OnDemandHomeTab {
    @Volatile var last: VodKind = VodKind.MOVIE
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface OnDemandPlayerEntryPoint {
    fun playerSettingsDataStore(): com.nuvio.tv.data.local.PlayerSettingsDataStore
    fun trailerSettingsDataStore(): com.nuvio.tv.data.local.TrailerSettingsDataStore
    fun youTubeExtractor(): com.nuvio.tv.data.trailer.InAppYouTubeExtractor
}

/**
 * Home's hero keeps one app-wide "last backdrop shown" (for a seamless return to Home). This
 * page uses the same layout, so it would leave its own backdrop there: Home then showed the On
 * Demand picture. The backdrop Home had is kept on entering and put back on leaving.
 */
object OnDemandBackdropGuard {
    @Volatile private var homeBackdrop: String? = null
    @Volatile private var inside = false

    fun enter() {
        if (inside) return
        inside = true
        homeBackdrop = com.nuvio.tv.ui.screens.home.HeroBackdropState.lastDisplayedUrl
    }

    fun leave() {
        if (!inside) return
        com.nuvio.tv.ui.screens.home.HeroBackdropState.lastDisplayedUrl = homeBackdrop
    }

    /** Called as Home is shown: make sure it starts from its own backdrop. */
    fun restoreForHome() {
        if (!inside) return
        inside = false
        com.nuvio.tv.ui.screens.home.HeroBackdropState.lastDisplayedUrl = homeBackdrop
    }
}

/** "Dune (2021)" or "Dune 2021" -> ("Dune", 2021); a name without a year -> (name, null). */
internal fun splitFixYear(text: String): Pair<String, Int?> {
    val t = text.trim()
    val m = FIX_YEAR.find(t) ?: return t to null
    val name = t.substring(0, m.range.first).trim()
    if (name.isEmpty()) return t to null
    return name to m.groupValues[1].toIntOrNull()
}

private val FIX_YEAR = Regex("\\s*\\(?((?:19|20)\\d{2})\\)?\\s*$")
