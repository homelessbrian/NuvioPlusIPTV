@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
    kotlinx.coroutines.FlowPreview::class
)

package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.livetv.mui.LocalPageCoat
import com.nuvio.tv.livetv.mui.pageCoat
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.metrics.performance.PerformanceMetricsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import coil3.request.CachePolicy
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import kotlin.math.abs
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.nuvio.tv.R
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.domain.model.BackgroundMode
import androidx.compose.ui.platform.LocalFocusManager
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.domain.model.FocusedPosterTrailerPlaybackTarget
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.ContinueWatchingOptionsDialog
import com.nuvio.tv.ui.components.artwork.ArtworkBackgroundSpec
import com.nuvio.tv.ui.components.EchoBannerActions
import com.nuvio.tv.ui.components.EchoBannerPrefs
import com.nuvio.tv.ui.components.EchoHeroBannerCard
import com.nuvio.tv.ui.components.LegacyTopBarPrefs
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.ui.util.LocalRecompositionHighlighterEnabled
import com.nuvio.tv.ui.util.StableList
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.ui.util.StableRef
import com.nuvio.tv.ui.util.asStable
import com.nuvio.tv.ui.util.formatHeroRuntime
import com.nuvio.tv.ui.util.recompositionHighlighter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Height of the wide card as a fraction of its width, matching the 2.5:1 shape of the mobile card.
private const val WIDE_CARD_HEIGHT_RATIO = 0.4f

private class ItemIdentitySnapshot(
    var byRow: Map<String, StableList<String>> = emptyMap()
)

internal fun findRelocatedItemIndex(
    previousIdentities: List<String>?,
    currentIdentities: List<String>,
    storedIndex: Int?
): Int? {
    if (storedIndex == null) return null
    val previousIdentity = previousIdentities?.getOrNull(storedIndex) ?: return null
    return currentIdentities.indexOf(previousIdentity).takeIf { it >= 0 }
}

@Stable
private class ModernHomeContentArgs(
    val uiState: HomeUiState,
    val modernPresentation: ModernHomePresentationState,
    val focusState: HomeScreenFocusState,
    val enrichingItemId: State<String?>,
    val enrichedPreviews: State<Map<String, MetaPreview>>,
    val failedEnrichmentIds: State<Set<String>>,
    val trailerPreviewUrls: Map<String, String>,
    val trailerPreviewAudioUrls: Map<String, String>,
    val onNavigateToDetail: (String, String, String) -> Unit,
    val onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    val onContinueWatchingDetails: (ContinueWatchingItem) -> Unit,
    val onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit,
    val onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit,
    val showContinueWatchingManualPlayOption: Boolean,
    val onRequestTrailerPreview: (String, String, String?, String) -> Unit,
    val onLoadMoreCatalog: (String, String, String) -> Unit,
    val onRemoveContinueWatching: (String, Int?, Int?, Boolean) -> Unit,
    val onMarkContinueWatchingWatched: (ContinueWatchingItem) -> Unit,
    val isCatalogItemWatched: (MetaPreview) -> Boolean,
    val onCatalogItemLongPress: (MetaPreview, String) -> Unit,
    val onNavigateToFolderDetail: (String, String) -> Unit,
    val onFolderLongPress: ((String, String) -> Unit)?,
    val onItemFocus: (MetaPreview) -> Unit,
    val onPreloadAdjacentItem: (MetaPreview) -> Unit,
    val onSaveFocusState: (Int, Int, String?, Map<String, String>, Map<String, Int>, Map<String, String>, Int, Int) -> Unit,
    val onFocusedRowKeyChanged: (String?) -> Unit,
    val scrollToTopTrigger: Int,
    val onRequestLazyCatalogLoad: (String) -> Unit,
    val onRowItemFocusedCallback: (String, Int, Boolean) -> Unit,
    val blockLeftOnFirstExpandedItem: Boolean,
    val onTopRowUp: (() -> Boolean)?,
    val topInset: Dp,
    val artworkStartInset: Dp,
    val isCollection: Boolean,
)

@Composable
fun ModernHomeContent(
    uiState: HomeUiState,
    modernPresentation: ModernHomePresentationState = ModernHomePresentationState(),
    focusState: HomeScreenFocusState,
    // Taken as State: enrichment changes on most focus moves, and taking the values as
    // parameters recomposed all of the home content each time instead of only the hero state.
    enrichingItemId: State<String?>,
    enrichedPreviews: State<Map<String, MetaPreview>>,
    failedEnrichmentIds: State<Set<String>>,
    trailerPreviewUrls: Map<String, String> = emptyMap(),
    trailerPreviewAudioUrls: Map<String, String> = emptyMap(),
    onNavigateToDetail: (String, String, String) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit = { item ->
        onNavigateToDetail(item.contentId(), item.contentType(), "")
    },
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit = {},
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit = {},
    showContinueWatchingManualPlayOption: Boolean = false,
    onRequestTrailerPreview: (String, String, String?, String) -> Unit,
    onLoadMoreCatalog: (String, String, String) -> Unit,
    onRemoveContinueWatching: (String, Int?, Int?, Boolean) -> Unit,
    onMarkContinueWatchingWatched: (ContinueWatchingItem) -> Unit = {},
    isCatalogItemWatched: (MetaPreview) -> Boolean = { false },
    onCatalogItemLongPress: (MetaPreview, String) -> Unit = { _, _ -> },
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    /** Holding OK on a collection folder (null = nothing happens, as on Home). */
    onFolderLongPress: ((String, String) -> Unit)? = null,
    onItemFocus: (MetaPreview) -> Unit = {},
    onPreloadAdjacentItem: (MetaPreview) -> Unit = {},
    onSaveFocusState: (Int, Int, String?, Map<String, String>, Map<String, Int>, Map<String, String>, Int, Int) -> Unit,
    onFocusedRowKeyChanged: (String?) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onRequestLazyCatalogLoad: (String) -> Unit = {},
    onRowItemFocusedCallback: (String, Int, Boolean) -> Unit = { _, _, _ -> },
    blockLeftOnFirstExpandedItem: Boolean = false,
    onTopRowUp: (() -> Boolean)? = null,
    /** Live TV fork: how far On Demand's top bar comes down over the hero (0 on Home); its text stays clear of it. */
    topInset: Dp = 0.dp,
    artworkStartInset: Dp = 0.dp,
    isCollection: Boolean = false,
) {
    ModernHomeContentBody(
        args = ModernHomeContentArgs(
            uiState = uiState,
            modernPresentation = modernPresentation,
            focusState = focusState,
            enrichingItemId = enrichingItemId,
            enrichedPreviews = enrichedPreviews,
            failedEnrichmentIds = failedEnrichmentIds,
            trailerPreviewUrls = trailerPreviewUrls,
            trailerPreviewAudioUrls = trailerPreviewAudioUrls,
            onNavigateToDetail = onNavigateToDetail,
            onContinueWatchingClick = onContinueWatchingClick,
            onContinueWatchingDetails = onContinueWatchingDetails,
            onContinueWatchingStartFromBeginning = onContinueWatchingStartFromBeginning,
            onContinueWatchingPlayManually = onContinueWatchingPlayManually,
            showContinueWatchingManualPlayOption = showContinueWatchingManualPlayOption,
            onRequestTrailerPreview = onRequestTrailerPreview,
            onLoadMoreCatalog = onLoadMoreCatalog,
            onRemoveContinueWatching = onRemoveContinueWatching,
            onMarkContinueWatchingWatched = onMarkContinueWatchingWatched,
            isCatalogItemWatched = isCatalogItemWatched,
            onCatalogItemLongPress = onCatalogItemLongPress,
            onNavigateToFolderDetail = onNavigateToFolderDetail,
            onFolderLongPress = onFolderLongPress,
            onItemFocus = onItemFocus,
            onPreloadAdjacentItem = onPreloadAdjacentItem,
            onSaveFocusState = onSaveFocusState,
            onFocusedRowKeyChanged = onFocusedRowKeyChanged,
            scrollToTopTrigger = scrollToTopTrigger,
            onRequestLazyCatalogLoad = onRequestLazyCatalogLoad,
            onRowItemFocusedCallback = onRowItemFocusedCallback,
            blockLeftOnFirstExpandedItem = blockLeftOnFirstExpandedItem,
            onTopRowUp = onTopRowUp,
            topInset = topInset,
            artworkStartInset = artworkStartInset,
            isCollection = isCollection,
        )
    )
}

@Composable
private fun ModernHomeContentBody(args: ModernHomeContentArgs) {
    val uiState = args.uiState
    val modernPresentation = args.modernPresentation
    val focusState = args.focusState
    val enrichingItemId = args.enrichingItemId
    val enrichedPreviews = args.enrichedPreviews
    val failedEnrichmentIds = args.failedEnrichmentIds
    val trailerPreviewUrls = args.trailerPreviewUrls
    val trailerPreviewAudioUrls = args.trailerPreviewAudioUrls
    val onNavigateToDetail = args.onNavigateToDetail
    val onContinueWatchingClick = args.onContinueWatchingClick
    val onContinueWatchingDetails = args.onContinueWatchingDetails
    val onContinueWatchingStartFromBeginning = args.onContinueWatchingStartFromBeginning
    val onContinueWatchingPlayManually = args.onContinueWatchingPlayManually
    val showContinueWatchingManualPlayOption = args.showContinueWatchingManualPlayOption
    val onRequestTrailerPreview = args.onRequestTrailerPreview
    val onLoadMoreCatalog = args.onLoadMoreCatalog
    val onRemoveContinueWatching = args.onRemoveContinueWatching
    val onMarkContinueWatchingWatched = args.onMarkContinueWatchingWatched
    val isCatalogItemWatched = args.isCatalogItemWatched
    val onCatalogItemLongPress = args.onCatalogItemLongPress
    val onNavigateToFolderDetail = args.onNavigateToFolderDetail
    val onFolderLongPress = args.onFolderLongPress
    val onItemFocus = args.onItemFocus
    val onPreloadAdjacentItem = args.onPreloadAdjacentItem
    val onSaveFocusState = args.onSaveFocusState
    val onFocusedRowKeyChanged = args.onFocusedRowKeyChanged
    val scrollToTopTrigger = args.scrollToTopTrigger
    val onRequestLazyCatalogLoad = args.onRequestLazyCatalogLoad
    val onRowItemFocusedCallback = args.onRowItemFocusedCallback
    val blockLeftOnFirstExpandedItem = args.blockLeftOnFirstExpandedItem
    val onTopRowUp = args.onTopRowUp
    val topInset = args.topInset
    val artworkStartInset = args.artworkStartInset
    val isCollection = args.isCollection
    val echoContext = LocalContext.current
    remember(echoContext) {
        EchoBannerPrefs.ensureLoaded(echoContext)
        LegacyTopBarPrefs.ensureLoaded(echoContext)
        true
    }
    LaunchedEffect(echoContext) {
        EchoBannerPrefs.ensureLoaded(echoContext)
        LegacyTopBarPrefs.ensureLoaded(echoContext)
    }
    val echoHomeEnabled by EchoBannerPrefs.homeEnabled.collectAsState()
    val echoCollectionsEnabled by EchoBannerPrefs.collectionsEnabled.collectAsState()
    val cachedEchoHomePairs by EchoBannerPrefs.cachedHomePairs.collectAsState()
    val topBarEnabled by LegacyTopBarPrefs.enabled.collectAsState()
    val echoEnabled = if (isCollection) echoCollectionsEnabled else echoHomeEnabled
    val echoTopInset = 10.dp
    val echoBannerFocusRequester = remember { FocusRequester() }
    val echoRowsDummyFocusRequester = remember { FocusRequester() }
    val echoScope = rememberCoroutineScope()
    var echoFocusRequestNonce by remember { mutableIntStateOf(0) }
    var echoBannerMode by rememberSaveable(echoEnabled, isCollection) {
        mutableStateOf(
            echoEnabled &&
                !focusState.hasSavedFocus &&
                focusState.verticalScrollIndex == 0
        )
    }
    var echoBannerHadFocus by remember { mutableStateOf(false) }
    val onRowItemFocusedPassedDown = rememberUpdatedState(onRowItemFocusedCallback)
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val sidebarExpanded = LocalSidebarExpanded.current
    val isSidebarExpanded = remember(sidebarExpanded) { derivedStateOf { sidebarExpanded } }
    val lifecycleOwner = LocalLifecycleOwner.current
    val useLandscapePosters = uiState.modernLandscapePostersEnabled
    val alwaysShowLandscapeClearlogo = uiState.alwaysShowLandscapeClearlogo
    val presentation = modernPresentation
    val carouselRows = presentation.rows

    val hasCollections = remember(uiState.homeRows) {
        uiState.homeRows.any { it is HomeRow.CollectionRow }
    }
    val hasCatalogs = uiState.catalogRows.isNotEmpty()
    if (hasCollections && !hasCatalogs && uiState.installedAddonsCount > 0 && uiState.isLoading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingIndicator()
        }
        return
    }

    if (carouselRows.list.isEmpty()) {
        ModernEmptyCarouselHero(
            uiState = uiState,
            isCollection = isCollection,
            echoEnabled = echoEnabled,
            echoBannerMode = echoBannerMode,
            echoTopInset = echoTopInset,
            cachedEchoHomePairs = cachedEchoHomePairs,
            onNavigateToDetail = onNavigateToDetail,
            onItemFocus = onItemFocus,
            onTopRowUp = onTopRowUp
        )
        return
    }

    val livePreview = com.nuvio.tv.livetv.home.rememberHomePreview()
    val showingLive = livePreview?.active == true
    val fullScreenBackdrop = !showingLive && uiState.modernHeroFullScreenBackdropEnabled
    // Live TV fork: On Demand's page. A title without a wide picture shows its poster there, not a stretched one.
    val onDemand = com.nuvio.tv.livetv.mui.LocalPageCoat.current != null
    // Live TV fork: On Demand keeps the page's own background, and a playing channel has no artwork to spread.
    val backgroundMode = if (showingLive || onDemand) BackgroundMode.NORMAL else uiState.homeBackgroundMode
    val trailerPlaybackTarget = uiState.focusedPosterBackdropTrailerPlaybackTarget
    val effectiveAutoplayEnabled =
        !showingLive && uiState.focusedPosterBackdropTrailerEnabled &&
            (useLandscapePosters || uiState.focusedPosterBackdropExpandEnabled)
    val landscapeExpandedCardMode =
        useLandscapePosters &&
            effectiveAutoplayEnabled &&
            trailerPlaybackTarget == FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD
    val effectiveExpandEnabled =
        (uiState.focusedPosterBackdropExpandEnabled && !useLandscapePosters) ||
            landscapeExpandedCardMode
    val shouldActivateFocusedPosterFlow =
        effectiveExpandEnabled ||
            (effectiveAutoplayEnabled &&
                trailerPlaybackTarget != FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD)

    val carouselLookups = presentation.lookups
    val rowIndexByKey = carouselLookups.rowIndexByKey
    val rowByKey = carouselLookups.rowByKey
    val rowKeyByGlobalRowIndex = carouselLookups.rowKeyByGlobalRowIndex
    val activeRowKeys = carouselLookups.activeRowKeys
    val activeCatalogItemIds = carouselLookups.activeCatalogItemIds

    val verticalRowListState = rememberLazyListState(
        initialFirstVisibleItemIndex = focusState.verticalScrollIndex,
        initialFirstVisibleItemScrollOffset = focusState.verticalScrollOffset
    )
    val isVerticalRowsScrollingState = remember(verticalRowListState) {
        derivedStateOf { verticalRowListState.isScrollInProgress }
    }

    val rowListStates = remember { HashMap<String, LazyListState>() }
    val loadMoreRequestedTotals = remember { HashMap<String, Int>() }

    val focusedItemByRow = remember { HashMap<String, Int>() }
    val itemIdentitySnapshot = remember { ItemIdentitySnapshot() }
    val stableFocusedItemByRow = remember { StableRef<MutableMap<String, Int>>(focusedItemByRow) }
    val stableRowListStates = remember { StableRef<MutableMap<String, LazyListState>>(rowListStates) }
    val stableLoadMoreRequestedTotals = remember { StableRef<MutableMap<String, Int>>(loadMoreRequestedTotals) }
    val enrichedCardArtStore = remember {
        EnrichedCardArtStore(Snapshot.withoutReadObservation { enrichedPreviews.value })
    }
    val targetFocusStore = remember { TargetFocusStore() }
    LaunchedEffect(enrichedPreviews) {
        snapshotFlow { enrichedPreviews.value }
            .collect { map -> enrichedCardArtStore.publish(map) }
    }
    if (focusState.hasSavedFocus && focusedItemByRow.isEmpty()) {
        // Every row is saved, so restore every row, not only the one that held focus.
        val rowsByKey = carouselRows.list.associateBy { it.key }
        focusState.focusedItemKeyByRow.forEach { (rowKey, savedItemKey) ->
            if (savedItemKey.isBlank()) return@forEach
            val row = rowsByKey[rowKey] ?: return@forEach
            val itemIndex = row.items.list.indexOfFirst { it.key == savedItemKey }
            if (itemIndex >= 0) focusedItemByRow[rowKey] = itemIndex
        }
    }

    val focusHolder = remember {
        object {
            var activeRowKey: String? = null
            var activeItemIndex: Int = 0
        }
    }
    val activeRowKey = remember { mutableStateOf<String?>(null) }
    val activeItemIndex = remember { mutableIntStateOf(0) }
    var initialAutoSelectedKey by remember { mutableStateOf<String?>(null) }
    val pendingRowFocusKey = remember { mutableStateOf<String?>(null) }
    val pendingRowFocusIndex = remember { mutableStateOf<Int?>(null) }
    val pendingRowFocusNonce = remember { mutableIntStateOf(0) }
    val restoredFromSavedState = remember { mutableStateOf(false) }
    val optionsItem = remember { mutableStateOf<ContinueWatchingItem?>(null) }
    val lastFocusedContinueWatchingIndex = remember { mutableIntStateOf(-1) }
    val lastHeroNavigationAtMs = remember { mutableLongStateOf(0L) }
    val heroFocusSettleDelayMs = remember { mutableLongStateOf(MODERN_HERO_FOCUS_DEBOUNCE_MS) }
    val isFastScrolling = remember { mutableStateOf(false) }
    val isRapidHorizontalNav = remember { mutableStateOf(false) }
    val focusedCatalogSelection = remember { mutableStateOf<FocusedCatalogSelection?>(null) }
    var lastRequestedTrailerFocusKey by remember { mutableStateOf<String?>(null) }
    val expandedCatalogFocusKey = remember { mutableStateOf<String?>(null) }
    val focusedHeroMediaNonce = remember { mutableIntStateOf(0) }
    var endedCollectionHeroVideoPlaybackKey by remember { mutableStateOf<String?>(null) }
    var endedHeroTrailerFocusKey by remember { mutableStateOf<String?>(null) }
    val expansionInteractionNonce = remember { mutableIntStateOf(0) }

    // Improved Back navigation: when focused item is not the first in a row,
    // scroll the row to the start and focus the first item instead of opening the sidebar.
    // Disabled when the sidebar owns focus (expanded) so Back can exit the app.
    val backScrollScope = rememberCoroutineScope()
    val contentHasFocus = remember { mutableStateOf(false) }
    val fullscreenHeroTrailerPlaying = remember { mutableStateOf(false) }
    val stopHeroTrailer = remember { mutableStateOf<(() -> Unit)?>(null) }
    val restoreFromTopBarNonce by LegacyTopBarPrefs.restoreContentFocusNonce.collectAsState()
    val shouldInterceptBack = remember {
        derivedStateOf {
            if (!contentHasFocus.value) return@derivedStateOf false
            if (fullscreenHeroTrailerPlaying.value) return@derivedStateOf true
            // When the floating top bar is enabled, let the FIRST Back press open it right away!
            if (topBarEnabled) return@derivedStateOf false
            activeRowKey.value != null && activeItemIndex.intValue > 0
        }
    }
    // The slots of the active card and of a focus request still waiting for its card.
    val currentTargetSlots = remember {
        {
            val activeKey = activeRowKey.value
            val activeSlot = if (activeKey != null) {
                TargetFocusStore.slotKey(activeKey, activeItemIndex.intValue)
            } else null
            val pendingKey = pendingRowFocusKey.value
            val pendingSlot = if (pendingKey != null) {
                TargetFocusStore.slotKey(pendingKey, pendingRowFocusIndex.value ?: 0)
            } else null
            activeSlot to pendingSlot
        }
    }
    LaunchedEffect(targetFocusStore) {
        snapshotFlow(currentTargetSlots).collect { (activeSlot, pendingSlot) ->
            targetFocusStore.updateTargets(activeSlot, pendingSlot)
        }
    }
    IsolatedReadScope {
        BackHandler(enabled = shouldInterceptBack.value) {
            if (fullscreenHeroTrailerPlaying.value) {
                stopHeroTrailer.value?.invoke()
                return@BackHandler
            }
            val rowKey = activeRowKey.value ?: return@BackHandler
            val listState = rowListStates[rowKey]
            focusedItemByRow[rowKey] = 0
            focusHolder.activeItemIndex = 0
            activeItemIndex.intValue = 0
            pendingRowFocusKey.value = rowKey
            pendingRowFocusIndex.value = 0
            pendingRowFocusNonce.intValue++
            backScrollScope.launch {
                listState?.scrollToItem(0, 0)
            }
        }
    }

    var lastHandledScrollToTopTrigger by remember { mutableIntStateOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger, echoEnabled) {
        if (scrollToTopTrigger != lastHandledScrollToTopTrigger) {
            lastHandledScrollToTopTrigger = scrollToTopTrigger
            verticalRowListState.scrollToItem(0, 0)
            if (echoEnabled) {
                echoBannerHadFocus = false
                echoBannerMode = true
                echoFocusRequestNonce++
            }
        }
    }

    val currentView = LocalView.current
    val metricsHolder = PerformanceMetricsState.getHolderForHierarchy(currentView)
    LaunchedEffect(verticalRowListState) {
        snapshotFlow { verticalRowListState.isScrollInProgress }
            .collect { scrolling ->
                metricsHolder.state?.putState("HomeScrolling", scrolling.toString())
            }
    }
    val currentEnrichingItemId by rememberUpdatedState(enrichingItemId)
    LaunchedEffect(Unit) {
        snapshotFlow { currentEnrichingItemId.value != null }
            .collect { enriching ->
                metricsHolder.state?.putState("HeroEnriching", enriching.toString())
            }
    }

    // Both effects restart when the settled selection or scroll state changes. Hosting them in their
    // own scope keeps those changes from recomposing the whole home content on every focus move.
    IsolatedReadScope {
        LaunchedEffect(
            focusedCatalogSelection.value?.focusKey,
            expansionInteractionNonce.intValue,
            shouldActivateFocusedPosterFlow,
            trailerPlaybackTarget,
            uiState.focusedPosterBackdropExpandDelaySeconds,
            verticalRowListState.isScrollInProgress,
            // Re-run when the sidebar takes/returns focus so a pending expand cannot
            // complete while the user is on the Home button (#2815).
            isSidebarExpanded.value
        ) {
            // Always clear first so sidebar open / selection change collapses immediately.
            expandedCatalogFocusKey.value = null
            endedHeroTrailerFocusKey = null
            if (!shouldActivateFocusedPosterFlow) return@LaunchedEffect
            if (isSidebarExpanded.value) return@LaunchedEffect
            if (verticalRowListState.isScrollInProgress) return@LaunchedEffect
            val selection = focusedCatalogSelection.value ?: return@LaunchedEffect
            if (selection.payload !is ModernPayload.Catalog) return@LaunchedEffect
            val expansionDelayMs = (uiState.focusedPosterBackdropExpandDelaySeconds.coerceAtLeast(0) * 1000L).coerceAtLeast(150L)
            delay(expansionDelayMs)
            com.nuvio.tv.RemoteMotion.awaitIdle()
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            if (shouldActivateFocusedPosterFlow &&
                !isSidebarExpanded.value &&
                !verticalRowListState.isScrollInProgress &&
                focusedCatalogSelection.value?.focusKey == selection.focusKey
            ) {
                expandedCatalogFocusKey.value = selection.focusKey
            }
        }

        LaunchedEffect(
            focusedCatalogSelection.value?.focusKey,
            effectiveAutoplayEnabled,
            verticalRowListState.isScrollInProgress
        ) {
            if (!effectiveAutoplayEnabled) {
                lastRequestedTrailerFocusKey = null
                return@LaunchedEffect
            }
            if (verticalRowListState.isScrollInProgress) return@LaunchedEffect
            val selection = focusedCatalogSelection.value ?: run {
                lastRequestedTrailerFocusKey = null
                return@LaunchedEffect
            }
            val payload = selection.payload as? ModernPayload.Catalog ?: run {
                lastRequestedTrailerFocusKey = null
                return@LaunchedEffect
            }
            if (selection.focusKey == lastRequestedTrailerFocusKey) return@LaunchedEffect
            delay(150)
            com.nuvio.tv.RemoteMotion.awaitIdle()
            if (focusedCatalogSelection.value?.focusKey != selection.focusKey) return@LaunchedEffect
            onRequestTrailerPreview(
                payload.itemId,
                payload.trailerTitle,
                payload.trailerReleaseInfo,
                payload.trailerApiType
            )
            lastRequestedTrailerFocusKey = selection.focusKey
        }
    }

    val currentItemIdentitiesByRow = carouselLookups.itemIdentitiesByRow.map
    if (itemIdentitySnapshot.byRow !== currentItemIdentitiesByRow) {
        // Runs when the rows change, not when focus does: reading focusedItemByRow observably here
        // would subscribe this whole composable to every focus move.
        Snapshot.withoutReadObservation {
            var relocatedAny = false
            currentItemIdentitiesByRow.forEach { (rowKey, currentIdentities) ->
                val storedIndex = focusedItemByRow[rowKey]
                val relocatedIndex = findRelocatedItemIndex(
                    previousIdentities = itemIdentitySnapshot.byRow[rowKey]?.list,
                    currentIdentities = currentIdentities.list,
                    storedIndex = storedIndex
                )
                if (relocatedIndex != null && relocatedIndex != storedIndex) {
                    focusedItemByRow[rowKey] = relocatedIndex
                    // The hero reads its own index, synced by an effect keyed on the row size, so it
                    // would land a frame late and show whatever took the old index meanwhile.
                    if (rowKey == activeRowKey.value) {
                        focusHolder.activeItemIndex = relocatedIndex
                        activeItemIndex.intValue = relocatedIndex
                        // A focused card that only moves is not scrolled into view, so a card moving
                        // to the front would stay partly behind the edge the row was scrolled past.
                        rowListStates[rowKey]?.let { listState ->
                            if (relocatedIndex < listState.firstVisibleItemIndex ||
                                (relocatedIndex == listState.firstVisibleItemIndex &&
                                    listState.firstVisibleItemScrollOffset > 0)
                            ) {
                                listState.requestScrollToItem(relocatedIndex)
                            }
                        }
                    }
                    // Focus restored on return can still be waiting for its card, as when playback
                    // returns to Home before Continue Watching moves the watched card to the front.
                    if (pendingRowFocusKey.value == rowKey && pendingRowFocusIndex.value == storedIndex) {
                        pendingRowFocusIndex.value = relocatedIndex
                        pendingRowFocusNonce.intValue++
                    }
                    relocatedAny = true
                }
            }
            // The cards are composed at their new places in this frame, but the store's flow only
            // catches up after it. Until then the store still marks the old place, and the card that
            // moved into it would take focus from the card that moved away.
            if (relocatedAny) {
                val (activeSlot, pendingSlot) = currentTargetSlots()
                targetFocusStore.updateTargets(activeSlot, pendingSlot)
            }
        }
        itemIdentitySnapshot.byRow = currentItemIdentitiesByRow
    }

    LaunchedEffect(carouselRows, focusState.hasSavedFocus) {
        rowListStates.keys.retainAll(activeRowKeys)
        loadMoreRequestedTotals.keys.retainAll(activeRowKeys)
        val staleSelection = focusedCatalogSelection.value?.let { selection ->
            when (val payload = selection.payload) {
                is ModernPayload.Catalog -> !payload.itemId.startsWith("__placeholder_") && payload.itemId !in activeCatalogItemIds.set
                is ModernPayload.CollectionFolder -> carouselRows.list.none { row ->
                    row.items.list.any { item ->
                        (item.payload as? ModernPayload.CollectionFolder)?.focusKey == selection.focusKey
                    }
                }
                is ModernPayload.ContinueWatching -> true
            }
        } ?: false
        if (staleSelection) {
            focusedCatalogSelection.value = null
            expandedCatalogFocusKey.value = null
        }
        val currentSelection = focusedCatalogSelection.value
        val currentCatalogPayload = currentSelection?.payload as? ModernPayload.Catalog
        if (currentSelection != null && currentCatalogPayload != null && currentCatalogPayload.itemId.startsWith("__placeholder_")) {
            val activeKey = focusHolder.activeRowKey
            val activeIdx = focusHolder.activeItemIndex
            val activeRow = activeKey?.let { rowByKey.map[it] }
            val realItem = activeRow?.items?.list?.getOrNull(activeIdx)
            val realPayload = realItem?.payload as? ModernPayload.Catalog
            if (realPayload != null && !realPayload.itemId.startsWith("__placeholder_")) {
                focusedCatalogSelection.value = FocusedCatalogSelection(
                    focusKey = realPayload.focusKey,
                    payload = realPayload
                )
                lastRequestedTrailerFocusKey = null
                expandedCatalogFocusKey.value = null
            }
        }

        carouselRows.list.forEach { row ->
            if (row.items.list.isNotEmpty() && row.key !in focusedItemByRow) {
                focusedItemByRow[row.key] = 0
            }
        }

        if (!restoredFromSavedState.value && focusState.hasSavedFocus) {
            val savedRowKey = focusState.focusedRowKey ?: when {
                focusState.focusedRowIndex == -1 && uiState.continueWatchingEnabled && uiState.continueWatchingItems.isNotEmpty() -> "continue_watching"
                focusState.focusedRowIndex >= 0 -> rowKeyByGlobalRowIndex.map[focusState.focusedRowIndex]
                else -> null
            }

            val resolvedRow = savedRowKey?.let { rowByKey.map[it] }
                ?: carouselRows.list.firstOrNull { !com.nuvio.tv.livetv.home.isLiveHomeRowKey(it.key) }
                ?: carouselRows.list.firstOrNull()
            if (resolvedRow != null) {
                val savedItemKey = focusState.focusedItemKeyByRow[resolvedRow.key]
                val resolvedIndex = if (savedItemKey != null) {
                    resolvedRow.items.list.indexOfFirst { it.key == savedItemKey }.coerceAtLeast(0)
                } else {
                    focusState.focusedItemIndex
                        .coerceAtLeast(0)
                        .coerceAtMost((resolvedRow.items.list.size - 1).coerceAtLeast(0))
                }

                focusHolder.activeRowKey = resolvedRow.key
                focusHolder.activeItemIndex = resolvedIndex
                activeRowKey.value = resolvedRow.key
                activeItemIndex.intValue = resolvedIndex
                focusedItemByRow[resolvedRow.key] = resolvedIndex
                pendingRowFocusKey.value = resolvedRow.key
                pendingRowFocusIndex.value = resolvedIndex
                pendingRowFocusNonce.intValue++
                restoredFromSavedState.value = true
                return@LaunchedEffect
            }
        }

        val hadActiveRow = focusHolder.activeRowKey != null
        val existingActive = focusHolder.activeRowKey?.let { rowByKey[it] }
        // Live TV fork: start on the first poster row, not on a Live TV row (it has no posters).
        val firstRow = carouselRows.list.firstOrNull { !com.nuvio.tv.livetv.home.isLiveHomeRowKey(it.key) }
            ?: carouselRows.list.firstOrNull()

        val resolvedActive = when {
            existingActive != null -> existingActive
            hadActiveRow -> null // Wait for data to reappear
            else -> firstRow     // Initial state
        }

        if (resolvedActive != null) {
            val resolvedIndex = focusedItemByRow[resolvedActive.key]
                ?.coerceIn(0, (resolvedActive.items.size - 1).coerceAtLeast(0))
                ?: 0
            focusHolder.activeRowKey = resolvedActive.key
            focusHolder.activeItemIndex = resolvedIndex
            activeRowKey.value = resolvedActive.key
            activeItemIndex.intValue = resolvedIndex
            focusedItemByRow[resolvedActive.key] = resolvedIndex

            if (!focusState.hasSavedFocus && !hadActiveRow && !echoEnabled) {
                initialAutoSelectedKey = resolvedActive.key
                pendingRowFocusKey.value = resolvedActive.key
                pendingRowFocusIndex.value = resolvedIndex
                pendingRowFocusNonce.intValue++
            }
        }

        if (!restoredFromSavedState.value && carouselRows.list.isNotEmpty()) {
            restoredFromSavedState.value = true
        }
    }

    LaunchedEffect(focusState.verticalScrollIndex, focusState.verticalScrollOffset) {
        val targetIndex = focusState.verticalScrollIndex
        val targetOffset = focusState.verticalScrollOffset
        if (verticalRowListState.firstVisibleItemIndex == targetIndex &&
            verticalRowListState.firstVisibleItemScrollOffset == targetOffset
        ) {
            return@LaunchedEffect
        }
        if (targetIndex > 0 || targetOffset > 0) {
            verticalRowListState.scrollToItem(targetIndex, targetOffset)
        }
    }

    // These derive from each other inside the derivations instead of through remember keys, so
    // nothing here reads them during composition of this whole function. The focused row and item
    // change on every D-pad press, and reading them here used to recompose all of the home content.
    val activeRowState = remember(carouselRows, rowByKey) {
        derivedStateOf {
            val activeKey = activeRowKey.value
            if (activeKey == null) null
            else rowByKey[activeKey]
        }
    }
    val clampedActiveItemIndexState = remember(activeRowState) {
        derivedStateOf {
            activeRowState.value?.let { row ->
                activeItemIndex.intValue.coerceIn(0, (row.items.size - 1).coerceAtLeast(0))
            } ?: 0
        }
    }
    val activeHeroItemKeyState = remember(activeRowState, clampedActiveItemIndexState) {
        derivedStateOf {
            val row = activeRowState.value ?: return@derivedStateOf null
            row.items.getOrNull(clampedActiveItemIndexState.value)?.key ?: row.items.firstOrNull()?.key
        }
    }

    // Detect rapid horizontal navigation (holding DPAD left/right).
    // Activates only when two successive item changes occur within the SAME row within 300ms
    // (evaluated in onRowItemFocused using the previous navigation timestamp before overwriting it).
    val rapidNavSettleTrigger = remember { mutableIntStateOf(0) }
    val onRapidHorizontalNavChangeLambda = remember {
        { rapid: Boolean ->
            if (rapid) {
                isRapidHorizontalNav.value = true
                rapidNavSettleTrigger.intValue += 1
            } else if (isRapidHorizontalNav.value) {
                isRapidHorizontalNav.value = false
            }
        }
    }
    // Written from the scope below the same way rememberUpdatedState would be, for the dispose save.
    val latestActiveRowHolder = remember { mutableStateOf<HeroCarouselRow?>(null) }

    IsolatedReadScope {
        val activeRow = activeRowState.value

        LaunchedEffect(activeRow?.key, activeRow?.items?.size) {
            val row = activeRow ?: return@LaunchedEffect
            val savedIdx = focusedItemByRow[row.key] ?: 0
            val clampedIndex = savedIdx.coerceIn(0, (row.items.size - 1).coerceAtLeast(0))
            if (focusHolder.activeItemIndex != clampedIndex) {
                focusHolder.activeItemIndex = clampedIndex
                activeItemIndex.intValue = clampedIndex
            }
            focusedItemByRow[row.key] = clampedIndex
        }

        if (isRapidHorizontalNav.value) {
            LaunchedEffect(rapidNavSettleTrigger.intValue) {
                delay(heroFocusSettleDelayMs.longValue)
                isRapidHorizontalNav.value = false
            }
        }

        latestActiveRowHolder.value = activeRow
    }

    val latestCarouselRows by rememberUpdatedState(carouselRows)
    val latestVerticalRowListState by rememberUpdatedState(verticalRowListState)
    val latestRowIndexByKey = rememberUpdatedState(rowIndexByKey)
    val latestSavedScrollAnchors by rememberUpdatedState(focusState.catalogRowScrollAnchors)
    DisposableEffect(Unit) {
        onDispose {
            val row = latestActiveRowHolder.value
            val focusedRowKey = row?.key
            // Only save focus state if home screen actually had focus (focusedRowKey is not null)
            // This prevents saving invalid state like row -1 when sidebar was open
            if (focusedRowKey == null) {
                // Home screen didn't have focus, don't overwrite the saved state
                return@onDispose
            }
            
            val focusedRowIndex = focusedRowKey?.let { latestRowIndexByKey.value.map[it] } ?: -1
            val focusedItemIndex = activeItemIndex.intValue
            
            val focusedItemKeyByRow = latestCarouselRows
                .associate { rowState ->
                    val focusedIdx = focusedItemByRow[rowState.key] ?: 0
                    val itemKey = rowState.items.list.getOrNull(focusedIdx)?.key ?: ""
                    rowState.key to itemKey
                }

            val catalogRowScrollStates = latestCarouselRows
                .associate { rowState ->
                    val scrollIndex = rowListStates[rowState.key]?.firstVisibleItemIndex
                        ?: (focusedItemByRow[rowState.key] ?: 0)
                    rowState.key to scrollIndex
                }

            // A row not composed since the return has no state: keep the anchor it came back with.
            val liveRowKeys = latestCarouselRows.map { it.key }.toSet()
            val catalogRowScrollAnchors = latestSavedScrollAnchors.filterKeys { it in liveRowKeys } + latestCarouselRows
                .mapNotNull { rowState ->
                    val state = rowListStates[rowState.key] ?: return@mapNotNull null
                    // The card last measured there: an off-screen row is not re-measured when items land in front.
                    val anchorKey = (state.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.index == state.firstVisibleItemIndex }?.key as? String)
                        ?.takeIf { key -> rowState.items.list.any { it.key == key } }
                        ?: rowState.items.list.getOrNull(state.firstVisibleItemIndex)?.key
                        ?: return@mapNotNull null
                    rowState.key to anchorKey
                }
                .toMap()

            onSaveFocusState(
                latestVerticalRowListState.firstVisibleItemIndex,
                latestVerticalRowListState.firstVisibleItemScrollOffset,
                focusedRowKey,
                focusedItemKeyByRow,
                catalogRowScrollStates,
                catalogRowScrollAnchors,
                focusedRowIndex,
                focusedItemIndex
            )
        }
    }

    val portraitBaseWidth = uiState.posterCardWidthDp.dp
    val portraitBaseHeight = uiState.posterCardHeightDp.dp
    val portraitModernPosterScale = 1.08f
    val landscapeModernPosterScale = 1.34f
    val portraitCatalogCardWidth = portraitBaseWidth * 0.84f * portraitModernPosterScale
    val portraitCatalogCardHeight = portraitBaseHeight * 0.84f * portraitModernPosterScale
    val landscapeCatalogCardWidth = portraitBaseWidth * 1.24f * landscapeModernPosterScale
    val landscapeCatalogCardHeight = landscapeCatalogCardWidth / 1.77f
    // Poster style reuses the portrait catalog dimensions so its artwork matches the catalogs below it.
    val continueWatchingStyle = uiState.continueWatchingCardStyle
    val continueWatchingScale = 1.34f
    val continueWatchingCardWidth = when (continueWatchingStyle) {
        ContinueWatchingCardStyle.POSTER -> portraitCatalogCardWidth
        // Wide still scales with the poster width setting so it matches the rest of the row.
        ContinueWatchingCardStyle.WIDE -> portraitBaseWidth * 2.1f
        ContinueWatchingCardStyle.CARD -> portraitBaseWidth * 1.24f * continueWatchingScale
    }
    val continueWatchingCardHeight = when (continueWatchingStyle) {
        ContinueWatchingCardStyle.POSTER -> portraitCatalogCardHeight
        ContinueWatchingCardStyle.WIDE -> continueWatchingCardWidth * WIDE_CARD_HEIGHT_RATIO
        ContinueWatchingCardStyle.CARD -> continueWatchingCardWidth / 1.77f
    }

    val localConfiguration = LocalConfiguration.current
    val screenWidth = localConfiguration.screenWidthDp.dp
    val screenHeight = localConfiguration.screenHeightDp.dp

    val backgroundTrailerController = LocalBackgroundTrailerController.current
    val rootBackgroundColor = NuvioTheme.colors.Background
    // Live TV fork: On Demand's own background (null on Home).
    val pageCoat = LocalPageCoat.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (showingLive && event.key == Key.MediaStop) {
                    if (event.type == KeyEventType.KeyDown) livePreview?.stop()
                    true
                } else false
            }
            .then(
                if (pageCoat == null) Modifier.drawBehind {
                    if (backgroundMode == BackgroundMode.NORMAL && backgroundTrailerController?.isRenderingFor(HOME_HERO_TRAILER_OWNER) != true) drawRect(rootBackgroundColor)
                } else Modifier.pageCoat(pageCoat) {
                    if (backgroundTrailerController?.isRenderingFor(HOME_HERO_TRAILER_OWNER) != true) 1f else 0f
                }
            )
    ) {
            val posterCardCornerRadius = remember(uiState.posterCardCornerRadiusDp) { uiState.posterCardCornerRadiusDp.dp }
            val rowHorizontalPadding = 28.dp

            val activeCarouselItemState = remember(carouselRows, rowByKey) {
                derivedStateOf {
                    val activeKey = activeRowKey.value
                    val row = if (activeKey == null) null
                    else rowByKey[activeKey]
                    
                    val index = activeItemIndex.intValue
                    val clampedIdx = row?.let {
                        index.coerceIn(0, (it.items.size - 1).coerceAtLeast(0))
                    } ?: 0
                    row?.items?.getOrNull(clampedIdx)
                }
            }

            // Live TV fork: a highlighted Live TV or Sports card's own hero (see LiveHomeHero).
            val liveRowHeroState = com.nuvio.tv.livetv.home.LiveHomeHero.hero.collectAsStateWithLifecycle()
            // Live TV fork: a highlighted NuTube Continue watching card fills the hero with the video.
            val videoHeroState = com.nuvio.tv.mediaextras.VideoHomeHero.hero.collectAsStateWithLifecycle()
            LaunchedEffect(videoHeroState) {
                // The last movie's trailer lets go while a video card is highlighted (read here,
                // not in composition, so the page doesn't redraw each time).
                androidx.compose.runtime.snapshotFlow { videoHeroState.value != null }.collect { shown ->
                    if (shown) {
                        focusedCatalogSelection.value = null
                        expandedCatalogFocusKey.value = null
                    }
                }
            }
            val resolvedHeroState = remember(activeCarouselItemState, enrichedPreviews, enrichingItemId, uiState.heroEnrichmentEnabled, uiState.homeImdbRatingsVisibility, failedEnrichmentIds) {
                derivedStateOf {
                    val liveKey = activeRowKey.value?.takeIf { com.nuvio.tv.livetv.home.isLiveHomeRowKey(it) }
                    val video = videoHeroState.value
                    if (liveKey != null || video != null) {
                        val live = video ?: liveRowHeroState.value?.takeIf { it.rowKey == liveKey }
                        if (live != null) {
                            return@derivedStateOf Triple(
                                live.backdrop,
                                HeroPreview(
                                    title = live.title,
                                    logo = null,
                                    description = null,
                                    contentTypeText = null,
                                    yearText = null,
                                    secondaryHighlightText = null,
                                    imdbText = null,
                                    genres = StableList(emptyList()),
                                    poster = null,
                                    backdrop = live.backdrop,
                                    imageUrl = live.backdrop
                                ),
                                false
                            )
                        }
                    }
                    val activeCarouselItem = activeCarouselItemState.value
                    val activeItemId = activeCarouselItem?.metaPreview?.id
                    val enrichingId = enrichingItemId.value
                    val enrichmentActive = enrichingId != null && enrichingId == activeItemId

                    val enrichedItem = activeItemId?.let { enrichedPreviews.value[it] }
                    val enrichedHero = if (enrichedItem != null) {
                        HeroPreview(
                            title = enrichedItem.name,
                            logo = enrichedItem.logo,
                            description = enrichedItem.description,
                            contentTypeText = activeCarouselItem?.heroPreview?.contentTypeText,
                            isSeries = isSeriesType(enrichedItem.apiType),
                            yearText = extractYearText(enrichedItem.type, enrichedItem.releaseInfo, enrichedItem.released)
                                ?: activeCarouselItem?.heroPreview?.yearText,
                            runtimeText = formatHeroRuntime(enrichedItem.runtime)
                                ?: activeCarouselItem?.heroPreview?.runtimeText,
                            imdbText = enrichedItem.imdbRating
                                ?.let { String.format(java.util.Locale.US, "%.1f", it) },
                            ageRatingText = enrichedItem.ageRating,
                            statusText = enrichedItem.status,
                            countryText = enrichedItem.country,
                            languageText = enrichedItem.language?.uppercase(),
                            genres = enrichedItem.genres.take(3).asStable(),
                            poster = enrichedItem.poster,
                            backdrop = enrichedItem.backdropUrl,
                            imageUrl = activeCarouselItem?.heroPreview?.imageUrl,
                            mdbListRatings = enrichedItem.mdbListRatings,
                            mdbListRatingOrder = enrichedItem.mdbListRatingOrder,
                            frozenBackdropUrl = activeCarouselItem?.heroPreview?.frozenBackdropUrl,
                            frozenLogoUrl = activeCarouselItem?.heroPreview?.frozenLogoUrl
                        )
                    } else null

                    val resolvedHero = when {
                        activeCarouselItem == null -> null
                        enrichmentActive -> activeCarouselItem.heroPreview
                        enrichedHero != null -> enrichedHero
                        else -> activeCarouselItem.heroPreview
                    }
                    
                    // Only use the real enrichmentActive flag from the ViewModel.
                    // Additionally, if enrichment is enabled but no enriched data exists yet
                    // for this item, treat as pending to avoid showing un-enriched addon data.
                    // Exception: if enrichment already failed for this item, show addon data.
                    // Also treat as pending when activeCarouselItem is null (row not yet resolved).
                    val heroEnrichmentEnabled = uiState.heroEnrichmentEnabled
                    val enrichmentFailed = activeItemId != null && activeItemId in failedEnrichmentIds.value
                    val effectiveEnrichmentActive = activeCarouselItem == null || enrichmentActive ||
                        (enrichedHero == null && activeItemId != null && heroEnrichmentEnabled && !enrichmentFailed)
                    
                    val activeRowKeyVal = activeRowKey.value
                    val activeRow = activeRowKeyVal?.let { rowByKey[it] }
                    val activeRowFallbackBackdrop = activeRow?.items?.list?.firstNotNullOfOrNull { item ->
                        item.heroPreview.backdrop?.takeIf { it.isNotBlank() }
                    }
                    
                    val heroBackdrop = if (onDemand) resolvedHero?.backdrop?.takeIf { it.isNotBlank() && it != resolvedHero?.poster } else firstNonBlank(
                        resolvedHero?.backdrop,
                        resolvedHero?.imageUrl,
                        resolvedHero?.poster,
                        activeRowFallbackBackdrop
                    )
                    
                    Triple(heroBackdrop, resolvedHero, effectiveEnrichmentActive)
                }
            }

            val expandedFocusedSelectionState = remember {
                derivedStateOf {
                    focusedCatalogSelection.value
                        ?.takeIf { it.focusKey == expandedCatalogFocusKey.value }
                        ?.takeIf { it.payload is ModernPayload.Catalog }
                }
            }

            val heroTrailerUrlsState = remember(trailerPreviewUrls, trailerPreviewAudioUrls) {
                derivedStateOf {
                    val expandedFocusedSelection = expandedFocusedSelectionState.value
                        ?.takeIf { it.focusKey != endedHeroTrailerFocusKey }
                    val itemId = (expandedFocusedSelection?.payload as? ModernPayload.Catalog)?.itemId
                    val url = itemId?.let { trailerPreviewUrls[it] }
                    val audioUrl = itemId?.let { trailerPreviewAudioUrls[it] }
                    url to audioUrl
                }
            }
            // Derived so that this composable only recomposes when the collection video actually
            // changes. Reading focusedCatalogSelection directly here recomposed all of the home
            // content each time a catalog card settled focus, where both values stay null.
            val collectionHeroVideoUrlState = remember {
                derivedStateOf {
                    (focusedCatalogSelection.value?.payload as? ModernPayload.CollectionFolder)?.heroVideoUrl
                }
            }
            val collectionHeroVideoPlaybackKeyState = remember {
                derivedStateOf {
                    val focusKey = focusedCatalogSelection.value?.focusKey
                    val url = collectionHeroVideoUrlState.value?.takeIf { it.isNotBlank() }
                    if (focusKey != null && url != null) "$focusKey::${focusedHeroMediaNonce.intValue}::$url" else null
                }
            }
            val isScrollStoppedState = remember(verticalRowListState) {
                derivedStateOf { !verticalRowListState.isScrollInProgress }
            }
            val shouldPlayCatalogHeroTrailerState = remember(
                isScrollStoppedState,
                effectiveAutoplayEnabled,
                trailerPlaybackTarget,
                heroTrailerUrlsState,
                isSidebarExpanded,
                isRapidHorizontalNav
            ) {
                derivedStateOf {
                    isScrollStoppedState.value &&
                        effectiveAutoplayEnabled &&
                        !isSidebarExpanded.value &&
                        !isRapidHorizontalNav.value &&
                        trailerPlaybackTarget != FocusedPosterTrailerPlaybackTarget.EXPANDED_CARD &&
                        !heroTrailerUrlsState.value.first.isNullOrBlank()
                }
            }
            val shouldPlayCollectionHeroVideoState = remember(
                showingLive,
                isScrollStoppedState,
                collectionHeroVideoUrlState,
                collectionHeroVideoPlaybackKeyState,
                endedCollectionHeroVideoPlaybackKey,
                isSidebarExpanded
            ) {
                derivedStateOf {
                    val collectionUrl = collectionHeroVideoUrlState.value
                    val collectionPlaybackKey = collectionHeroVideoPlaybackKeyState.value
                    isScrollStoppedState.value &&
                        !isSidebarExpanded.value &&
                        !showingLive && !collectionUrl.isNullOrBlank() &&
                        collectionPlaybackKey != null &&
                        endedCollectionHeroVideoPlaybackKey != collectionPlaybackKey
                }
            }
            val heroMediaDataState = remember(shouldPlayCollectionHeroVideoState, collectionHeroVideoUrlState, heroTrailerUrlsState, collectionHeroVideoPlaybackKeyState) {
                derivedStateOf {
                    val shouldPlayCollectionHeroVideo = shouldPlayCollectionHeroVideoState.value
                    val (heroTrailerUrl, heroTrailerAudioUrl) = heroTrailerUrlsState.value
                    val url = if (shouldPlayCollectionHeroVideo) collectionHeroVideoUrlState.value else heroTrailerUrl
                    val audioUrl = if (shouldPlayCollectionHeroVideo) null else heroTrailerAudioUrl
                    val playbackKey = if (shouldPlayCollectionHeroVideo) collectionHeroVideoPlaybackKeyState.value else heroTrailerUrl
                    Triple(url, audioUrl, playbackKey)
                }
            }
            val shouldPlayHeroTrailerState = remember(shouldPlayCatalogHeroTrailerState, shouldPlayCollectionHeroVideoState) {
                derivedStateOf { shouldPlayCatalogHeroTrailerState.value || shouldPlayCollectionHeroVideoState.value }
            }
            val heroMediaMutedState = remember(uiState.focusedPosterBackdropTrailerMuted) {
                derivedStateOf { uiState.focusedPosterBackdropTrailerMuted }
            }
            var heroTrailerFirstFrameRendered by remember { mutableStateOf(false) }
            IsolatedReadScope {
                LaunchedEffect(heroMediaDataState.value.third) {
                    heroTrailerFirstFrameRendered = false
                }
            }

            val liveHeroSceneState = remember(
                activeCarouselItemState,
                resolvedHeroState,
                shouldPlayHeroTrailerState,
                heroMediaDataState,
                heroMediaMutedState,
                fullScreenBackdrop
            ) {
                derivedStateOf {
                    val (heroBackdrop, resolvedHero, enrichmentActive) = resolvedHeroState.value
                    val (heroMediaUrl, heroMediaAudioUrl, heroMediaPlaybackKey) = heroMediaDataState.value
                    val preview = if (enrichmentActive) null else resolvedHero
                    ModernHeroSceneState(
                        heroBackdrop = heroBackdrop,
                        preview = preview,
                        enrichmentActive = enrichmentActive,
                        shouldPlayTrailer = shouldPlayHeroTrailerState.value,
                        trailerFirstFrameRendered = heroTrailerFirstFrameRendered,
                        trailerUrl = heroMediaUrl,
                        trailerAudioUrl = heroMediaAudioUrl,
                        trailerPlaybackKey = heroMediaPlaybackKey,
                        trailerMuted = heroMediaMutedState.value,
                        fullScreenBackdrop = fullScreenBackdrop,
                        previewFinal = activeCarouselItemState.value?.payload is ModernPayload.CollectionFolder
                    )
                }
            }
            val stableHeroRef = remember { arrayOfNulls<ModernHeroSceneState>(1) }
            val latestLiveHeroSceneState = rememberUpdatedState(liveHeroSceneState)

            val heroSceneStateLambda = remember {
                {
                    val currentLive = latestLiveHeroSceneState.value.value
                    val isScrolling = latestVerticalRowListState.isScrollInProgress
                    val isRapidNav = isRapidHorizontalNav.value
                    stableHeroRef[0] = nextStableHeroSceneState(
                        currentLive = currentLive,
                        stable = stableHeroRef[0],
                        isScrolling = isScrolling,
                        isRapidNav = isRapidNav
                    )
                    resolveHeroSceneState(
                        currentLive = currentLive,
                        stable = stableHeroRef[0],
                        isScrolling = isScrolling,
                        isRapidNav = isRapidNav
                    )
                }
            }

            val isFullScreenState = remember {
                derivedStateOf { latestLiveHeroSceneState.value.value.fullScreenBackdrop }
            }
            val isFullScreenLambda = remember {
                { isFullScreenState.value }
            }

            val localDensity = LocalDensity.current
            val rowsViewportHeightFraction = if (useLandscapePosters) 0.49f else 0.52f
            val rowsViewportHeight = remember(screenHeight, rowsViewportHeightFraction) { screenHeight * rowsViewportHeightFraction }
            val rowTitleLineHeight = MaterialTheme.typography.titleMedium.lineHeight
            val rowTitleHeight = remember(rowTitleLineHeight, localDensity) {
                with(localDensity) {
                    runCatching { rowTitleLineHeight.toDp() }
                        .getOrDefault(NuvioTheme.spacing.xl)
                }
            }
            val heroBackdropHeight = remember(screenHeight, rowsViewportHeight, rowTitleHeight) { (screenHeight - rowsViewportHeight + rowTitleHeight + 14.dp).coerceAtMost(screenHeight) }
            val verticalRowBringIntoViewSpec = remember(localDensity, defaultBringIntoViewSpec) {
                val topInsetPx = with(localDensity) { MODERN_ROW_HEADER_FOCUS_INSET.toPx() }
                @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                object : BringIntoViewSpec {
                    override val scrollAnimationSpec: AnimationSpec<Float> = defaultBringIntoViewSpec.scrollAnimationSpec
                    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                        val currentLeadingEdge = offset
                        if (abs(currentLeadingEdge - topInsetPx) < 1f) return 0f
                        val distance = currentLeadingEdge - topInsetPx
                        if (distance < 0f && !verticalRowListState.canScrollBackward) return 0f
                        return distance
                    }
                }
            }
            val contentFocusRequester = LocalContentFocusRequester.current
            val heroMediaWidthPx = remember(screenWidth, localDensity, fullScreenBackdrop) {
                with(localDensity) {
                    if (fullScreenBackdrop) screenWidth.roundToPx()
                    else (screenWidth * MODERN_HERO_MEDIA_WIDTH_FRACTION).roundToPx()
                }.coerceAtLeast(1)
            }
            val heroMediaHeightPx = remember(heroBackdropHeight, screenHeight, localDensity, fullScreenBackdrop) {
                with(localDensity) {
                    if (fullScreenBackdrop) screenHeight.roundToPx()
                    else heroBackdropHeight.roundToPx()
                }.coerceAtLeast(1)
            }

            val heroMediaModifier = remember(heroBackdropHeight, screenHeight, fullScreenBackdrop) {
                if (fullScreenBackdrop) {
                    Modifier.align(Alignment.TopStart).fillMaxWidth().height(screenHeight)
                } else {
                    Modifier.align(Alignment.TopEnd).offset(x = NuvioTheme.spacing.huge).fillMaxWidth(MODERN_HERO_MEDIA_WIDTH_FRACTION).height(heroBackdropHeight)
                }
            }

            val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val artworkSpec = remember(backgroundMode, fullScreenBackdrop, screenWidth, screenHeight, heroBackdropHeight, artworkStartInset, isRtl) {
                heroArtworkSpec(
                    mode = backgroundMode,
                    fullScreen = fullScreenBackdrop,
                    screenWidth = screenWidth,
                    screenHeight = screenHeight,
                    backdropHeight = heroBackdropHeight,
                    startInset = artworkStartInset,
                    isRtl = isRtl
                )
            }

            val onTrailerEndedLambda = remember(shouldPlayCollectionHeroVideoState, collectionHeroVideoPlaybackKeyState) {
                {
                    val playbackKey = collectionHeroVideoPlaybackKeyState.value
                    if (shouldPlayCollectionHeroVideoState.value && playbackKey != null) {
                        endedCollectionHeroVideoPlaybackKey = playbackKey
                    } else {
                        endedHeroTrailerFocusKey = expandedCatalogFocusKey.value
                    }
                }
            }
            val onFirstFrameRenderedLambda = remember { { heroTrailerFirstFrameRendered = true } }
            val isHeroTrailerPlayingFullscreenState = remember(
                fullScreenBackdrop,
                shouldPlayCatalogHeroTrailerState,
                shouldPlayCollectionHeroVideoState
            ) {
                derivedStateOf {
                    fullScreenBackdrop &&
                        (shouldPlayCatalogHeroTrailerState.value || shouldPlayCollectionHeroVideoState.value) &&
                        heroTrailerFirstFrameRendered
                }
            }
            LaunchedEffect(isHeroTrailerPlayingFullscreenState) {
                androidx.compose.runtime.snapshotFlow { isHeroTrailerPlayingFullscreenState.value }.collect { playing ->
                    fullscreenHeroTrailerPlaying.value = playing
                }
            }
            androidx.compose.runtime.SideEffect {
                stopHeroTrailer.value = onTrailerEndedLambda
            }

            val echoHomeSourceKeys by EchoBannerPrefs.homeSourceKeys.collectAsState()
            val echoHomeShuffle by EchoBannerPrefs.homeShuffle.collectAsState()
            val echoStyle by EchoBannerPrefs.style.collectAsState()
            val echoShuffleSeed = EchoBannerPrefs.sessionShuffleSeed
            LaunchedEffect(carouselRows.list, isCollection) {
                if (!isCollection) {
                    val catalogSources = carouselRows.list
                        .filter { it.items.list.any { item -> item.metaPreview != null } && !com.nuvio.tv.livetv.home.isLiveHomeRowKey(it.key) }
                        .map { it.key to it.title }
                    EchoBannerPrefs.updateAvailableHomeSources(catalogSources)
                }
            }
            val liveEchoBannerPairs = remember(carouselRows.list, uiState.heroItems, enrichedPreviews.value, echoHomeSourceKeys, echoHomeShuffle, isCollection) {
                val enrichedMap = enrichedPreviews.value
                val candidateRows = if (!isCollection && echoHomeSourceKeys.isNotEmpty()) {
                    carouselRows.list.filter { it.key in echoHomeSourceKeys }.ifEmpty { carouselRows.list }
                } else {
                    carouselRows.list
                }
                val perRowPairs = candidateRows.map { row ->
                    row.items.list.mapNotNull { item ->
                        val base = item.metaPreview ?: return@mapNotNull null
                        val enriched = enrichedMap[base.id]
                        val mdbRatings = enriched?.mdbListRatings ?: base.mdbListRatings ?: item.heroPreview.mdbListRatings
                        val mdbOrder = (enriched?.mdbListRatingOrder ?: base.mdbListRatingOrder)
                            .ifEmpty { item.heroPreview.mdbListRatingOrder }
                            .ifEmpty { uiState.mdbListRatingOrder }
                        val merged = base.copy(
                            background = enriched?.background ?: base.background ?: item.heroPreview.backdrop,
                            logo = enriched?.logo ?: base.logo ?: item.heroPreview.logo,
                            description = enriched?.description ?: base.description ?: item.heroPreview.description,
                            imdbRating = enriched?.imdbRating ?: base.imdbRating ?: item.heroPreview.imdbText?.toFloatOrNull(),
                            mdbListRatings = mdbRatings,
                            mdbListRatingOrder = mdbOrder,
                        )
                        val addonUrl = (item.payload as? ModernPayload.Catalog)?.addonBaseUrl.orEmpty()
                        merged to addonUrl
                    }.filter { !it.first.backdropUrl.isNullOrBlank() }
                        .distinctBy { it.first.id }
                }.filter { it.isNotEmpty() }
                val fromRows = EchoBannerPrefs.interleaveGroups(perRowPairs)
                val baseList = if (fromRows.isNotEmpty()) fromRows
                else uiState.heroItems.distinctBy { it.id }.map { it to "" }
                val finalList = if (!isCollection && echoHomeShuffle && baseList.size > 1) {
                    baseList.shuffled(kotlin.random.Random(echoShuffleSeed))
                } else {
                    baseList
                }
                finalList.take(7)
            }
            LaunchedEffect(liveEchoBannerPairs, isCollection) {
                if (!isCollection && liveEchoBannerPairs.isNotEmpty()) {
                    kotlinx.coroutines.delay(500L)
                    EchoBannerPrefs.saveCachedHomePairs(echoContext, liveEchoBannerPairs)
                }
            }
            val echoBannerPairs = remember(liveEchoBannerPairs, cachedEchoHomePairs, isCollection) {
                if (liveEchoBannerPairs.isNotEmpty()) liveEchoBannerPairs
                else if (!isCollection) cachedEchoHomePairs
                else emptyList()
            }
            val echoAddonById = remember(echoBannerPairs) {
                echoBannerPairs.associate { it.first.id to it.second }
            }
            val echoMetaItems = remember(echoBannerPairs) {
                echoBannerPairs.map { it.first }
            }
            val echoActive = echoEnabled && !showingLive
            val echoBannerHeight = remember(screenHeight) {
                (screenHeight * 0.70f).coerceIn(240.dp, 388.dp)
            }
            // Hybrid Echo + Modern View: show the full Echo banner overlay at the top right from frame 1;
            // pressing Down transitions smoothly into full Modern View (dynamic hero + trailers + rows).
            // Pressing Up from the top row or pressing Home brings the full Echo banner back with Play focused!
            val showEchoOverlay = echoBannerMode && echoActive
            var pendingDownFocusNonce by remember { mutableIntStateOf(0) }
            val echoFocusManager = LocalFocusManager.current
            LaunchedEffect(showEchoOverlay, echoFocusRequestNonce) {
                if (!showEchoOverlay) {
                    echoBannerHadFocus = false
                    return@LaunchedEffect
                }
                if (contentHasFocus.value && !echoBannerHadFocus &&
                    verticalRowListState.firstVisibleItemIndex == 0 &&
                    verticalRowListState.firstVisibleItemScrollOffset <= 24
                ) {
                    runCatching { echoFocusManager.clearFocus(force = true) }
                }
                repeat(12) {
                    androidx.compose.runtime.withFrameNanos { }
                    val ok = runCatching { echoBannerFocusRequester.requestFocus(); true }.getOrDefault(false)
                    if (ok) return@LaunchedEffect
                }
            }
            // Safety guard: never allow the Echo banner to remain stuck over Continue Watching or scrolled rows.
            // Always increment pendingDownFocusNonce when dismissing so focus returns directly to the active movie card!
            LaunchedEffect(showEchoOverlay, echoBannerHadFocus, verticalRowListState) {
                if (!showEchoOverlay) return@LaunchedEffect
                snapshotFlow {
                    (echoBannerHadFocus && contentHasFocus.value) ||
                        verticalRowListState.firstVisibleItemIndex > 0 ||
                        verticalRowListState.firstVisibleItemScrollOffset > 24
                }.collect { shouldDismiss ->
                    if (shouldDismiss && echoBannerMode) {
                        echoBannerHadFocus = false
                        echoBannerMode = false
                        pendingDownFocusNonce++
                    }
                }
            }
            // Wait until Echo banner detaches from composition & rows become focusable, then focus the actual card directly!
            LaunchedEffect(pendingDownFocusNonce) {
                if (pendingDownFocusNonce == 0) return@LaunchedEffect
                repeat(3) { androidx.compose.runtime.withFrameNanos { } }
                val targetRowKey = activeRowKey.value
                    ?.takeIf { key -> carouselRows.list.any { it.key == key } }
                    ?: carouselRows.list.firstOrNull { !com.nuvio.tv.livetv.home.isLiveHomeRowKey(it.key) }?.key
                    ?: carouselRows.list.firstOrNull()?.key
                    ?: return@LaunchedEffect
                val targetIndex = focusedItemByRow[targetRowKey] ?: 0
                pendingRowFocusKey.value = targetRowKey
                pendingRowFocusIndex.value = targetIndex
                pendingRowFocusNonce.intValue++
            }
            // Restore focus ring / zoom directly onto the active movie card or Hero Banner when the top bar closes via Down or Back!
            var lastHandledTopBarRestore by remember { mutableIntStateOf(restoreFromTopBarNonce) }
            LaunchedEffect(restoreFromTopBarNonce, showEchoOverlay) {
                if (restoreFromTopBarNonce == lastHandledTopBarRestore) return@LaunchedEffect
                lastHandledTopBarRestore = restoreFromTopBarNonce
                repeat(4) { androidx.compose.runtime.withFrameNanos { } }
                if (showEchoOverlay) {
                    repeat(10) {
                        if (runCatching { echoBannerFocusRequester.requestFocus(); true }.getOrDefault(false)) {
                            return@LaunchedEffect
                        }
                        androidx.compose.runtime.withFrameNanos { }
                    }
                } else {
                    val targetRowKey = activeRowKey.value
                        ?.takeIf { key -> carouselRows.list.any { it.key == key } }
                        ?: carouselRows.list.firstOrNull { !com.nuvio.tv.livetv.home.isLiveHomeRowKey(it.key) }?.key
                        ?: carouselRows.list.firstOrNull()?.key
                        ?: return@LaunchedEffect
                    val targetIndex = focusedItemByRow[targetRowKey] ?: 0
                    pendingRowFocusKey.value = targetRowKey
                    pendingRowFocusIndex.value = targetIndex
                    pendingRowFocusNonce.intValue++
                }
            }
            val showEchoBanner: () -> Unit = {
                echoBannerHadFocus = false
                echoBannerMode = true
                echoFocusRequestNonce++
            }
            val dismissEchoBannerToRows: () -> Unit = {
                echoBannerHadFocus = false
                echoBannerMode = false
                pendingDownFocusNonce++
            }
            val showModernHero = !echoBannerMode && !showingLive
            // Removed boxy radial oval overlay behind Modern Hero (backdrop already provides clean glow).
            ModernHeroMediaLayer(
                livePreview = livePreview,
                showModernHero = showModernHero,
                onDemand = onDemand,
                screenHeight = screenHeight,
                rowsViewportHeight = rowsViewportHeight,
                topInset = topInset,
                heroSceneStateLambda = heroSceneStateLambda,
                isFullScreenLambda = isFullScreenLambda,
                heroMediaWidthPx = heroMediaWidthPx,
                heroMediaHeightPx = heroMediaHeightPx,
                heroMediaModifier = heroMediaModifier,
                onTrailerEndedLambda = onTrailerEndedLambda,
                onFirstFrameRenderedLambda = onFirstFrameRenderedLambda,
                artworkSpec = artworkSpec,
                artworkStartInset = artworkStartInset,
                scope = this,
            )

            val heroMetadataModifier = remember(rowHorizontalPadding, rowsViewportHeight) {
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = rowHorizontalPadding, end = NuvioTheme.spacing.xxxl, bottom = NuvioTheme.spacing.none + rowsViewportHeight + NuvioTheme.spacing.lg)
                    .fillMaxWidth(MODERN_HERO_TEXT_WIDTH_FRACTION)
            }

            // Live TV fork: a highlighted Live TV or Sports card gets its own text block (LiveHeroTitle).
            val liveHeroShownState = remember(livePreview) {
                derivedStateOf {
                    val liveKey = activeRowKey.value?.takeIf { com.nuvio.tv.livetv.home.isLiveHomeRowKey(it) }
                    videoHeroState.value ?: livePreview?.rowHero ?: liveRowHeroState.value?.takeIf { liveKey != null && it.rowKey == liveKey }
                }
            }
            IsolatedReadScope {
                // Only one title block owns this space. The movie block keeps its last
                // title during rapid navigation and must leave composition on a live row.
                val liveHero = liveHeroShownState.value
                if (liveHero != null) {
                    com.nuvio.tv.livetv.home.LiveHeroTitle(liveHero, heroMetadataModifier)
                } else if (showModernHero) {
                    HeroTitleBlock(
                        previewProvider = {
                            val state = heroSceneStateLambda()
                            if (isRapidHorizontalNav.value || state.enrichmentActive) null else state.preview
                        },
                        enrichmentActive = { !isRapidHorizontalNav.value && heroSceneStateLambda().enrichmentActive },
                        portraitMode = !useLandscapePosters,
                        showImdbRatings = uiState.homeImdbRatingsVisibility.showRatings,
                        mdbListShowOnHero = uiState.mdbListShowOnHero,
                        mdbListRatingOrder = uiState.mdbListRatingOrder,
                        descriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
                        modifier = heroMetadataModifier,
                        compact = topInset > 0.dp
                    )
                }
            }

            val latestOnFocusedRowKeyChanged by rememberUpdatedState(onFocusedRowKeyChanged)
            val onActiveRowKeyChangeLambda = remember {
                { key: String? ->
                    // Live TV fork: Live TV and Sports cards aren't movies, so the last movie
                    // highlighted (and its trailer) lets go when you move onto one of their rows.
                    if (key != null && com.nuvio.tv.livetv.home.isLiveHomeRowKey(key)) {
                        focusedCatalogSelection.value = null
                        expandedCatalogFocusKey.value = null
                    }
                    focusHolder.activeRowKey = key
                    activeRowKey.value = key
                    // saveFocusState only runs on dispose, which a system Home press never
                    // triggers, so report the focused row as it changes instead.
                    latestOnFocusedRowKeyChanged(key)
                }
            }
            val onActiveItemIndexChangeLambda = remember { { index: Int -> focusHolder.activeItemIndex = index; activeItemIndex.intValue = index } }
            val onLastHeroNavigationAtMsChangeLambda = remember { { ms: Long -> lastHeroNavigationAtMs.longValue = ms } }
            val onHeroFocusSettleDelayChangeLambda = remember { { delay: Long -> heroFocusSettleDelayMs.longValue = delay } }
            val onLastFocusedContinueWatchingIndexChangeLambda = remember { { index: Int -> lastFocusedContinueWatchingIndex.intValue = index } }
            val onFocusedCatalogSelectionChangeLambda = remember { { selection: FocusedCatalogSelection? -> focusedCatalogSelection.value = selection } }
            val onFocusedHeroMediaNonceChangeLambda = remember { { nonce: Int -> focusedHeroMediaNonce.intValue = nonce } }
            val onExpansionInteractionNonceChangeLambda = remember { { nonce: Int -> expansionInteractionNonce.intValue = nonce } }
            val onFastScrollingChangedLambda = remember { { scrolling: Boolean -> isFastScrolling.value = scrolling } }
            val onExpandedCatalogFocusKeyChangeLambda = remember { { key: String? -> expandedCatalogFocusKey.value = key } }
            val onBackdropInteractionLambda = remember { { expansionInteractionNonce.intValue++; Unit } }
            val onContinueWatchingOptionsLambda = remember { { item: ContinueWatchingItem -> optionsItem.value = item } }
            val onPendingRowFocusClearedLambda = remember {
                {
                    pendingRowFocusKey.value = null
                    pendingRowFocusIndex.value = null
                }
            }
            val onRowItemFocusedInternalLambda = remember(onRowItemFocusedPassedDown) {
                { rowKey: String, index: Int, isCw: Boolean ->
                    onRowItemFocusedPassedDown.value.invoke(rowKey, index, isCw)
                }
            }
            val stableExpandedTrailerPreviewUrl = remember(heroTrailerUrlsState) { { heroTrailerUrlsState.value.first } }
            val stableExpandedTrailerPreviewAudioUrl = remember(heroTrailerUrlsState) { { heroTrailerUrlsState.value.second } }
            val stableEnrichedPreviews = remember(enrichedPreviews) { derivedStateOf { enrichedPreviews.value.asStable() } }
            val stableTrailerPreviewUrls = remember(trailerPreviewUrls) { trailerPreviewUrls.asStable() }
            val stableTrailerPreviewAudioUrls = remember(trailerPreviewAudioUrls) { trailerPreviewAudioUrls.asStable() }

            val stableOnRequestLazyCatalogLoad = remember(onRequestLazyCatalogLoad) {
                { catalogKey: String -> onRequestLazyCatalogLoad(catalogKey) }
            }
            val stableOnItemFocus = remember(onItemFocus) { { item: MetaPreview -> onItemFocus(item) } }
            val stableOnPreloadAdjacentItem = remember(onPreloadAdjacentItem) { { item: MetaPreview -> onPreloadAdjacentItem(item) } }

            val effectiveRowsViewportHeight = if (showEchoOverlay) {
                val isFullBleedStyle = echoStyle == com.nuvio.tv.ui.components.HeroBannerStyle.FULL_BLEED
                val topUsed = if (isFullBleedStyle) 0.dp else echoTopInset
                val bottomGap = if (isFullBleedStyle) 0.dp else 4.dp
                (screenHeight - topUsed - echoBannerHeight - bottomGap).coerceAtLeast(130.dp)
            } else {
                rowsViewportHeight
            }
            val effectiveOnTopRowUp: (() -> Boolean)? = if (echoActive && !showEchoOverlay) {
                {
                    showEchoBanner()
                    true
                }
            } else {
                onTopRowUp
            }

            ModernHomeRowsList(
                homePreview = livePreview,
                carouselRows = carouselRows,
                verticalRowListState = verticalRowListState,
                focusedItemByRow = stableFocusedItemByRow,
                rowListStates = stableRowListStates,
                loadMoreRequestedTotals = stableLoadMoreRequestedTotals,
                focusState = focusState,
                activeRowKey = activeRowKey,
                activeItemIndex = activeItemIndex,
                isFastScrolling = isFastScrolling,
                onFastScrollingChanged = onFastScrollingChangedLambda,
                contentFocusRequester = if (showEchoOverlay) echoRowsDummyFocusRequester else contentFocusRequester,
                rowsViewportHeight = effectiveRowsViewportHeight,
                catalogBottomPadding = NuvioTheme.spacing.none,
                verticalRowBringIntoViewSpec = verticalRowBringIntoViewSpec,
                onRowItemFocusedInternal = onRowItemFocusedInternalLambda,
                onNavigateToDetail = onNavigateToDetail,
                onNavigateToFolderDetail = onNavigateToFolderDetail,
                onFolderLongPress = onFolderLongPress,
                onLoadMoreCatalog = onLoadMoreCatalog,
                onContinueWatchingClick = onContinueWatchingClick,
                onContinueWatchingOptions = onContinueWatchingOptionsLambda,
                onRequestLazyCatalogLoad = stableOnRequestLazyCatalogLoad,
                onBackdropInteraction = onBackdropInteractionLambda,
                onItemFocus = stableOnItemFocus,
                onPreloadAdjacentItem = stableOnPreloadAdjacentItem,
                onExpandedCatalogFocusKeyChange = onExpandedCatalogFocusKeyChangeLambda,
                isCatalogItemWatched = isCatalogItemWatched,
                onCatalogItemLongPress = onCatalogItemLongPress,
                enrichedCardArtStore = enrichedCardArtStore,
                targetFocusStore = targetFocusStore,
                onRapidHorizontalNavChange = onRapidHorizontalNavChangeLambda,
                trailerPreviewUrls = stableTrailerPreviewUrls,
                trailerPreviewAudioUrls = stableTrailerPreviewAudioUrls,
                useLandscapePosters = useLandscapePosters,
                alwaysShowLandscapeClearlogo = alwaysShowLandscapeClearlogo,
                showLabels = uiState.posterLabelsEnabled,
                posterCardCornerRadius = posterCardCornerRadius,
                focusedPosterBackdropTrailerMuted = uiState.focusedPosterBackdropTrailerMuted,
                effectiveExpandEnabled = effectiveExpandEnabled,
                effectiveAutoplayEnabled = effectiveAutoplayEnabled,
                trailerPlaybackTarget = trailerPlaybackTarget,
                expandedCatalogFocusKey = expandedCatalogFocusKey,
                expandedTrailerPreviewUrl = stableExpandedTrailerPreviewUrl,
                expandedTrailerPreviewAudioUrl = stableExpandedTrailerPreviewAudioUrl,
                portraitCatalogCardWidth = portraitCatalogCardWidth,
                portraitCatalogCardHeight = portraitCatalogCardHeight,
                landscapeCatalogCardWidth = landscapeCatalogCardWidth,
                landscapeCatalogCardHeight = landscapeCatalogCardHeight,
                continueWatchingCardWidth = continueWatchingCardWidth,
                continueWatchingCardHeight = continueWatchingCardHeight,
                blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
                useEpisodeThumbnails = uiState.useEpisodeThumbnailsInCw,
                continueWatchingCardStyle = continueWatchingStyle,
                continueWatchingCornerRadius = uiState.posterCardCornerRadiusDp.dp,
                pendingRowFocusKey = pendingRowFocusKey,
                pendingRowFocusIndex = pendingRowFocusIndex,
                pendingRowFocusNonce = pendingRowFocusNonce,
                onPendingRowFocusCleared = onPendingRowFocusClearedLambda,
                onActiveRowKeyChange = onActiveRowKeyChangeLambda,
                onActiveItemIndexChange = onActiveItemIndexChangeLambda,
                lastHeroNavigationAtMs = lastHeroNavigationAtMs,
                onLastHeroNavigationAtMsChange = onLastHeroNavigationAtMsChangeLambda,
                onHeroFocusSettleDelayChange = onHeroFocusSettleDelayChangeLambda,
                lastFocusedContinueWatchingIndex = lastFocusedContinueWatchingIndex,
                onLastFocusedContinueWatchingIndexChange = onLastFocusedContinueWatchingIndexChangeLambda,
                focusedCatalogSelection = focusedCatalogSelection,
                onFocusedCatalogSelectionChange = onFocusedCatalogSelectionChangeLambda,
                focusedHeroMediaNonce = focusedHeroMediaNonce,
                onFocusedHeroMediaNonceChange = onFocusedHeroMediaNonceChangeLambda,
                onExpansionInteractionNonceChange = onExpansionInteractionNonceChangeLambda,
                blockLeftOnFirstExpandedItem = blockLeftOnFirstExpandedItem,
                onTopRowUp = effectiveOnTopRowUp,
                isVerticalRowsScrollingState = isVerticalRowsScrollingState,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .then(if (artworkSpec == null) Modifier else Modifier.clipBesideSidebar(artworkStartInset))
                    .focusProperties { canFocus = !showEchoOverlay }
                    .onFocusChanged { contentHasFocus.value = it.hasFocus }
            )

            // Full unclipped Nuvio Echo hero banner overlay at the top — only shown before scrolling down
            // (and smoothly brought back whenever you press Up from the top row or press Home).
            // No AnimatedVisibility exit delay so pressing Down ALWAYS drops focus straight into Modern View!
            if (showEchoOverlay) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .zIndex(2f),
                ) {
                    EchoHeroBannerCard(
                        items = echoMetaItems,
                        bannerHeight = echoBannerHeight,
                        horizontalPadding = if (echoStyle == com.nuvio.tv.ui.components.HeroBannerStyle.FULL_BLEED) 0.dp else 16.dp,
                        topPadding = if (echoStyle == com.nuvio.tv.ui.components.HeroBannerStyle.FULL_BLEED) 0.dp else echoTopInset,
                        bottomPadding = if (echoStyle == com.nuvio.tv.ui.components.HeroBannerStyle.FULL_BLEED) 0.dp else 4.dp,
                        firstButtonFocusRequester = echoBannerFocusRequester,
                        secondaryButtonFocusRequester = contentFocusRequester,
                        mdbListRatingOrder = uiState.mdbListRatingOrder,
                        trailerPreviewUrls = trailerPreviewUrls,
                        trailerPreviewAudioUrls = trailerPreviewAudioUrls,
                        onRequestTrailerPreview = { item ->
                            onRequestTrailerPreview(item.id, item.name, item.releaseInfo, item.apiType)
                        },
                        onRequestEnrichment = { item ->
                            onItemFocus(item)
                        },
                        onWatchNow = { item ->
                            val addon = echoAddonById[item.id].orEmpty()
                            val playAction = EchoBannerActions.onPlayItem
                            if (playAction != null) playAction(item, addon, false)
                            else onNavigateToDetail(item.id, item.apiType, addon)
                        },
                        onPlayLongPress = { item ->
                            val addon = echoAddonById[item.id].orEmpty()
                            val playAction = EchoBannerActions.onPlayItem
                            if (playAction != null) playAction(item, addon, true)
                            else onNavigateToDetail(item.id, item.apiType, addon)
                        },
                        onMoreInfo = { item ->
                            onNavigateToDetail(item.id, item.apiType, echoAddonById[item.id].orEmpty())
                        },
                        onUpFromBanner = { onTopRowUp?.invoke() ?: false },
                        onDownFromBanner = dismissEchoBannerToRows,
                        onBannerFocused = { echoBannerHadFocus = true },
                    )
                }
            }
    }

    val selectedOptionsItem = optionsItem.value
    if (selectedOptionsItem != null) {
        ContinueWatchingOptionsDialog(
            item = selectedOptionsItem,
            onDismiss = { optionsItem.value = null },
            onRemove = {
                val targetIndex = if (uiState.continueWatchingItems.size <= 1) null
                else (lastFocusedContinueWatchingIndex.intValue).coerceAtMost(uiState.continueWatchingItems.size - 2).coerceAtLeast(0)
                pendingRowFocusKey.value = if (targetIndex != null) "continue_watching" else null
                pendingRowFocusIndex.value = targetIndex
                pendingRowFocusNonce.intValue++
                onRemoveContinueWatching(
                    selectedOptionsItem.contentId(),
                    selectedOptionsItem.season(),
                    selectedOptionsItem.episode(),
                    selectedOptionsItem is ContinueWatchingItem.NextUp
                )
                optionsItem.value = null
            },
            onDetails = {
                onContinueWatchingDetails(selectedOptionsItem)
                optionsItem.value = null
            },
            onStartFromBeginning = {
                onContinueWatchingStartFromBeginning(selectedOptionsItem)
                optionsItem.value = null
            },
            showPlayManually = showContinueWatchingManualPlayOption,
            onPlayManually = {
                onContinueWatchingPlayManually(selectedOptionsItem)
                optionsItem.value = null
            },
            onMarkWatched = {
                val targetIndex = if (uiState.continueWatchingItems.size <= 1) null
                else lastFocusedContinueWatchingIndex.intValue.coerceAtMost(uiState.continueWatchingItems.lastIndex)
                pendingRowFocusKey.value = if (targetIndex != null) "continue_watching" else null
                pendingRowFocusIndex.value = targetIndex
                pendingRowFocusNonce.intValue++
                onMarkContinueWatchingWatched(selectedOptionsItem)
                optionsItem.value = null
            }
        )
    }
}
@Composable
private fun ModernHeroSection(
    heroSceneState: () -> ModernHeroSceneState,
    isFullScreen: () -> Boolean,
    heroMediaWidthPx: Int,
    heroMediaHeightPx: Int,
    modifier: Modifier,
    onTrailerEnded: () -> Unit,
    onFirstFrameRendered: () -> Unit,
    artworkSpec: ArtworkBackgroundSpec?,
    artworkStartInset: Dp
) {
    val highlighterEnabled = LocalRecompositionHighlighterEnabled.current
    val bgColor = NuvioTheme.colors.Background
    ModernHeroScene(
        state = heroSceneState,
        isFullScreen = isFullScreen,
        bgColor = bgColor,
        modifier = modifier.then(if (highlighterEnabled) Modifier.recompositionHighlighter() else Modifier),
        requestWidthPx = heroMediaWidthPx,
        requestHeightPx = heroMediaHeightPx,
        onTrailerEnded = onTrailerEnded,
        onFirstFrameRendered = onFirstFrameRendered,
        artworkSpec = artworkSpec,
        artworkStartInset = artworkStartInset
    )
}

/**
 * Runs [content] in its own recompose scope. Snapshot state read inside it recomposes only this
 * block when it changes, instead of the composable that calls it. ModernHomeContent is large, and
 * several of its effects key on focus state that changes on every D-pad press.
 */
@Composable
private fun IsolatedReadScope(content: @Composable () -> Unit) {
    content()
}

@Composable
private fun ModernEmptyCarouselHero(
    uiState: HomeUiState,
    isCollection: Boolean,
    echoEnabled: Boolean,
    echoBannerMode: Boolean,
    echoTopInset: Dp,
    cachedEchoHomePairs: List<Pair<MetaPreview, String>>,
    onNavigateToDetail: (String, String, String) -> Unit,
    onItemFocus: (MetaPreview) -> Unit,
    onTopRowUp: (() -> Boolean)?
) {
    val earlyEchoItems = uiState.heroItems.ifEmpty {
        if (!isCollection) cachedEchoHomePairs.map { it.first } else emptyList()
    }
    if (echoEnabled && echoBannerMode && earlyEchoItems.isNotEmpty()) {
        Box(modifier = Modifier.fillMaxSize()) {
            EchoHeroBannerCard(
                items = earlyEchoItems,
                topPadding = echoTopInset,
                bannerHeight = 320.dp,
                onWatchNow = { item ->
                    val playAction = EchoBannerActions.onPlayItem
                    if (playAction != null) playAction(item, "", false)
                    else onNavigateToDetail(item.id, item.apiType, "")
                },
                onMoreInfo = { item -> onNavigateToDetail(item.id, item.apiType, "") },
                onUpFromBanner = { onTopRowUp?.invoke() ?: false },
            )
        }
    } else if (uiState.heroSectionEnabled && uiState.heroItems.isNotEmpty()) {
        Box(modifier = Modifier.fillMaxSize()) {
            com.nuvio.tv.ui.components.HeroCarousel(
                items = uiState.heroItems.asStable(),
                showImdbRatings = uiState.homeImdbRatingsVisibility.showRatings,
                descriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
                onItemClick = { item ->
                    onNavigateToDetail(item.id, item.apiType, "")
                },
                onItemFocus = { item -> onItemFocus(item) }
            )
        }
    }
}

@Composable
private fun ModernHeroMediaLayer(
    livePreview: com.nuvio.tv.livetv.home.HomePreview?,
    showModernHero: Boolean,
    onDemand: Boolean,
    screenHeight: Dp,
    rowsViewportHeight: Dp,
    topInset: Dp,
    heroSceneStateLambda: () -> ModernHeroSceneState,
    isFullScreenLambda: () -> Boolean,
    heroMediaWidthPx: Int,
    heroMediaHeightPx: Int,
    heroMediaModifier: Modifier,
    onTrailerEndedLambda: () -> Unit,
    onFirstFrameRenderedLambda: () -> Unit,
    artworkSpec: ArtworkBackgroundSpec?,
    artworkStartInset: Dp,
    scope: BoxScope
) {
    with(scope) {
        if (livePreview?.active == true) {
            com.nuvio.tv.livetv.home.HomePreviewSurface(
                livePreview,
                Modifier.align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 28.dp)
                    .height(screenHeight - rowsViewportHeight - 32.dp)
                    .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            )
        } else if (showModernHero) {
            val posterOnly = if (!onDemand) null else com.nuvio.tv.livetv.ondemand.rememberPosterOnlyHero {
                heroSceneStateLambda().let { s ->
                    s.preview?.takeIf { s.heroBackdrop.isNullOrBlank() }?.let { com.nuvio.tv.livetv.ondemand.NoWidePicture(it.poster) }
                }
            }
            ModernHeroSection(
                heroSceneState = heroSceneStateLambda,
                isFullScreen = isFullScreenLambda,
                heroMediaWidthPx = heroMediaWidthPx,
                heroMediaHeightPx = heroMediaHeightPx,
                modifier = if (posterOnly == null) heroMediaModifier else heroMediaModifier.graphicsLayer { alpha = posterOnly.pictureAlpha },
                onTrailerEnded = onTrailerEndedLambda,
                onFirstFrameRendered = onFirstFrameRenderedLambda,
                artworkSpec = artworkSpec,
                artworkStartInset = artworkStartInset
            )
            if (posterOnly != null) com.nuvio.tv.livetv.ondemand.OnDemandHeroPoster(
                posterOnly,
                Modifier.align(Alignment.TopEnd)
                    .padding(top = topInset + NuvioTheme.spacing.sm, end = 112.dp)
                    .height((screenHeight - rowsViewportHeight - topInset - NuvioTheme.spacing.xxl).coerceAtLeast(1.dp))
            )
        }
    }
}
