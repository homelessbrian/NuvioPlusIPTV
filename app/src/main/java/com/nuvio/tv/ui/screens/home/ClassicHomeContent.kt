package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.livetv.mui.LocalPageCoat
import com.nuvio.tv.livetv.mui.pageCoat
import com.nuvio.tv.livetv.mui.homeLayoutBackground
import com.nuvio.tv.ui.theme.NuvioTheme

import androidx.activity.compose.BackHandler
import com.nuvio.tv.LocalContentFocusRequester
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.tv.ui.util.dpadVerticalFastScroll
import com.nuvio.tv.ui.util.asStable
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.legacyKey
import com.nuvio.tv.domain.model.stableItemKeys
import com.nuvio.tv.domain.model.stableKey
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import com.nuvio.tv.ui.components.CatalogRowSection
import com.nuvio.tv.ui.components.CollectionRowSection
import com.nuvio.tv.ui.components.ContinueWatchingSection
import com.nuvio.tv.ui.components.EchoBannerActions
import com.nuvio.tv.ui.components.EchoBannerPrefs
import com.nuvio.tv.ui.components.EchoHeroBannerCard
import com.nuvio.tv.ui.components.LegacyTopBarPrefs
import com.nuvio.tv.ui.components.LocalLandscapePosterMode
import com.nuvio.tv.core.poster.withCustomPosterUrls
import com.nuvio.tv.domain.model.ContinueWatchingCardStyle
import com.nuvio.tv.ui.components.HeroCarousel
import com.nuvio.tv.ui.components.HeroCarouselBackdrop
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.LocalStartupSplashEnabled
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.components.continueWatchingImageModel
import com.nuvio.tv.ui.components.continueWatchingUsesEpisodeThumbnails
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.R

private class FocusSnapshot(
    var rowIndex: Int,
    var itemIndex: Int,
    var rowKey: String? = null
)

private const val CLASSIC_CATALOG_POSTER_SCALE = 1.35f
private const val CLASSIC_SECONDARY_ROW_POSTER_SCALE = 1.2f
private val CLASSIC_ROW_HEADER_FOCUS_INSET = 85.dp
private val CLASSIC_IMMERSIVE_FADE_DISTANCE = 180.dp

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ClassicHomeContent(
    uiState: HomeUiState,
    posterCardStyle: PosterCardStyle,
    focusState: HomeScreenFocusState,
    trailerPreviewUrls: Map<String, String>,
    trailerPreviewAudioUrls: Map<String, String>,
    onNavigateToDetail: (String, String, String) -> Unit,
    onContinueWatchingClick: (ContinueWatchingItem) -> Unit,
    onContinueWatchingDetails: (ContinueWatchingItem) -> Unit,
    onContinueWatchingStartFromBeginning: (ContinueWatchingItem) -> Unit = {},
    onContinueWatchingPlayManually: (ContinueWatchingItem) -> Unit = {},
    showContinueWatchingManualPlayOption: Boolean = false,
    onNavigateToCatalogSeeAll: (String, String, String) -> Unit,
    onNavigateToFolderDetail: (String, String) -> Unit = { _, _ -> },
    /** Holding OK on a collection folder (null = nothing happens, as on Home). */
    onFolderLongPress: ((String, String) -> Unit)? = null,
    onRemoveContinueWatching: (String, Int?, Int?, Boolean) -> Unit,
    onMarkContinueWatchingWatched: (ContinueWatchingItem) -> Unit = {},
    isCatalogItemWatched: (MetaPreview) -> Boolean = { false },
    onCatalogItemLongPress: (MetaPreview, String) -> Unit = { _, _ -> },
    onRequestTrailerPreview: (MetaPreview) -> Unit,
    onItemFocus: (MetaPreview) -> Unit = {},
    catalogSeeAllLabel: String? = null,
    onSaveFocusState: (Int, Int, String?, Map<String, String>, Map<String, Int>, Map<String, String>, Int, Int) -> Unit,
    onFocusedRowKeyChanged: (String?) -> Unit = {},
    scrollToTopTrigger: Int = 0,
    onRequestLazyCatalogLoad: (String) -> Unit = {},
    /** Live TV fork: room at the top for On Demand's top bar (the banner's picture still starts behind it). */
    topInset: androidx.compose.ui.unit.Dp = 0.dp
) {
    // Live TV fork: where the Live TV row goes (null = hidden).
    val homeVideos = com.nuvio.tv.mediaextras.rememberHomeVideos(uiState.continueWatchingEnabled)
    val liveTvRowAbove = com.nuvio.tv.livetv.home.rememberLiveTvHomeRowPosition()
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val density = LocalDensity.current
    val classicCatalogPosterCardStyle = remember(posterCardStyle) {
        posterCardStyle.copy(
            width = posterCardStyle.width * CLASSIC_CATALOG_POSTER_SCALE,
            height = posterCardStyle.height * CLASSIC_CATALOG_POSTER_SCALE
        )
    }
    val classicSecondaryPosterCardStyle = remember(posterCardStyle) {
        posterCardStyle.copy(
            width = posterCardStyle.width * CLASSIC_SECONDARY_ROW_POSTER_SCALE,
            height = posterCardStyle.height * CLASSIC_SECONDARY_ROW_POSTER_SCALE
        )
    }
    val classicLandscapeCatalogWidth = classicCatalogPosterCardStyle.height
    val classicLandscapeCatalogHeight = classicLandscapeCatalogWidth / (16f / 9f)
    val globalLandscape = LocalLandscapePosterMode.current
    val classicContinueWatchingCardWidth = remember(classicCatalogPosterCardStyle, classicSecondaryPosterCardStyle, uiState.continueWatchingCardStyle, globalLandscape) {
        when (uiState.continueWatchingCardStyle) {
            ContinueWatchingCardStyle.POSTER -> if (globalLandscape) classicLandscapeCatalogWidth else classicCatalogPosterCardStyle.width
            ContinueWatchingCardStyle.WIDE -> if (globalLandscape) classicLandscapeCatalogWidth else classicSecondaryPosterCardStyle.width * 2.5f
            ContinueWatchingCardStyle.CARD -> if (globalLandscape) classicLandscapeCatalogWidth else classicSecondaryPosterCardStyle.width * (16f / 9f)
        }
    }
    val classicContinueWatchingImageHeight = remember(classicCatalogPosterCardStyle, classicSecondaryPosterCardStyle, uiState.continueWatchingCardStyle, globalLandscape) {
        when (uiState.continueWatchingCardStyle) {
            ContinueWatchingCardStyle.POSTER -> if (globalLandscape) classicLandscapeCatalogHeight else classicCatalogPosterCardStyle.height
            ContinueWatchingCardStyle.WIDE -> if (globalLandscape) classicLandscapeCatalogHeight else classicSecondaryPosterCardStyle.width * 2.5f * 0.4f
            ContinueWatchingCardStyle.CARD -> if (globalLandscape) classicLandscapeCatalogHeight else classicSecondaryPosterCardStyle.width
        }
    }
    // Match catalog poster label style so CW poster titles look the same as catalog ones.
    val classicPosterTitleStyle = if (uiState.continueWatchingCardStyle == ContinueWatchingCardStyle.POSTER) {
        MaterialTheme.typography.titleMedium
    } else {
        null
    }

    // Nested prefetch: when LazyColumn prefetches a row ahead of scrolling,
    // pre-compose up to 2 ContentCards in its nested LazyRow across multiple frames.
    // This spreads the composition work and prevents frame spikes when a new row scrolls in.
    val nestedPrefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 2) }

    val scope = rememberCoroutineScope()
    val columnListState = rememberLazyListState(
        initialFirstVisibleItemIndex = focusState.verticalScrollIndex,
        initialFirstVisibleItemScrollOffset = focusState.verticalScrollOffset,
        prefetchStrategy = nestedPrefetchStrategy
    )
    val verticalBringIntoViewSpec = remember(density, defaultBringIntoViewSpec, columnListState) {
        val topInsetPx = with(density) { CLASSIC_ROW_HEADER_FOCUS_INSET.toPx() }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> =
                defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(
                offset: Float,
                size: Float,
                containerSize: Float
            ): Float {
                val distance = offset - topInsetPx
                if (kotlin.math.abs(distance) < 1f) return 0f
                if (distance < 0f && !columnListState.canScrollBackward) return 0f
                return distance
            }
        }
    }

    // Scroll to top when triggered from sidebar Home button.
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger > 0) {
            columnListState.scrollToItem(0, 0)
        }
    }

    LaunchedEffect(focusState.verticalScrollIndex, focusState.verticalScrollOffset) {
        val targetIndex = focusState.verticalScrollIndex
        val targetOffset = focusState.verticalScrollOffset
        if (columnListState.firstVisibleItemIndex == targetIndex &&
            columnListState.firstVisibleItemScrollOffset == targetOffset
        ) {
            return@LaunchedEffect
        }
        if (targetIndex > 0 || targetOffset > 0) {
            columnListState.scrollToItem(
                targetIndex,
                targetOffset
            )
        }
    }

    val currentFocusSnapshot = remember {
        FocusSnapshot(
            rowIndex = focusState.focusedRowIndex,
            itemIndex = focusState.focusedItemIndex,
            rowKey = focusState.focusedRowKey
        )
    }

    // Store scroll state for each row to persist position during recycling
    val rowStates = remember { mutableMapOf<String, LazyListState>() }
    val rowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val rowFocusedItemIndex = remember { mutableMapOf<String, Int>() }
    // Item keys of each row as they were when its focused index was last recorded, so the index
    // can be relocated when a refresh shifts the row instead of pointing at a new card.
    val previousRowItemKeys = remember { mutableMapOf<String, List<String>>() }
    val cwItemFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    val upcomingItemFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    val cwRowFocusRequester = remember { FocusRequester() }
    val upcomingRowFocusRequester = remember { FocusRequester() }
    // Saveable so the rows come back where they were left after navigating away and
    // returning. The restorer picks the first visible card when the remembered one is
    // off screen, so the scroll has to survive too, not just the index.
    val cwListState = rememberLazyListState()
    val upcomingListState = rememberLazyListState()
    val lastFocusedCwIndex = rememberSaveable { mutableIntStateOf(-1) }
    val lastFocusedUpcomingIndex = rememberSaveable { mutableIntStateOf(-1) }

    // Improved Back navigation: when focused item is not the first in a row,
    // scroll the row to the start and focus the first item instead of opening the sidebar.
    // Disabled when content doesn't have focus (e.g. sidebar is open).
    val contentHasFocus = remember { mutableStateOf(false) }
    val cwFocusedIndex = remember { mutableIntStateOf(-1) }
    // Observable version of currentFocusSnapshot.rowKey/itemIndex so BackHandler
    // tracks row/item focus via derivedStateOf without recomposing ClassicHomeContent.
    val activeRowKeyState = remember { mutableStateOf<String?>(null) }
    val activeRowItemIndexState = remember { mutableIntStateOf(0) }
    val cwPendingScrollToStart = remember { mutableIntStateOf(0) }
    val upcomingPendingScrollToStart = remember { mutableIntStateOf(0) }
    val legacyTopBarEnabled by com.nuvio.tv.ui.components.LegacyTopBarPrefs.enabled.collectAsState()
    val backToRowStartEnabled by remember {
        derivedStateOf {
            if (legacyTopBarEnabled) return@derivedStateOf false
            if (!contentHasFocus.value) return@derivedStateOf false
            val rowKey = activeRowKeyState.value ?: return@derivedStateOf false
            val isCwRow = rowKey == "continue_watching" || rowKey == "upcoming_section"
            val itemIndex = if (isCwRow) cwFocusedIndex.intValue else activeRowItemIndexState.intValue
            itemIndex > 0
        }
    }
    BackHandler(enabled = backToRowStartEnabled) {
        val rowKey = activeRowKeyState.value ?: return@BackHandler
        val isCw = rowKey == "continue_watching"
        val isUpcoming = rowKey == "upcoming_section"
        if (isCw || isUpcoming) {
            cwFocusedIndex.intValue = 0
            currentFocusSnapshot.itemIndex = 0
            if (isCw) cwPendingScrollToStart.intValue++ else upcomingPendingScrollToStart.intValue++
        } else {
            val listState = rowStates[rowKey]
            rowFocusedItemIndex[rowKey] = 0
            activeRowItemIndexState.intValue = 0
            currentFocusSnapshot.itemIndex = 0
            scope.launch {
                listState?.scrollToItem(0, 0)
                rowFocusRequesters[rowKey]?.let { runCatching { it.requestFocus() } }
            }
        }
    }

    var restoringFocus by remember { mutableStateOf(focusState.hasSavedFocus) }
    val heroFocusRequester = remember { FocusRequester() }
    val shouldRequestInitialFocus = remember(focusState) {
        !focusState.hasSavedFocus &&
            focusState.verticalScrollIndex == 0 &&
            focusState.verticalScrollOffset == 0
    }
    val visibleHomeRows = remember(uiState.homeRows, uiState.catalogRows) {
        if (uiState.homeRows.isNotEmpty()) {
            uiState.homeRows
        } else {
            uiState.catalogRows.filter { it.items.isNotEmpty() }.map { HomeRow.Catalog(it) }
        }
    }
    val visibleRowKeys = remember(visibleHomeRows) {
        visibleHomeRows.mapTo(mutableSetOf()) { row ->
            when (row) {
                is HomeRow.Catalog -> row.row.stableKey()
                is HomeRow.CollectionRow -> "collection_${row.collection.id}"
                is HomeRow.PlaceholderCatalog -> row.stableCatalogKey
                is HomeRow.LiveRow -> row.key
            }
        }
    }

    LaunchedEffect(visibleRowKeys) {
        rowStates.keys.retainAll(visibleRowKeys)
        rowFocusRequesters.keys.retainAll(visibleRowKeys)
    }

    DisposableEffect(Unit) {
        onDispose {
            onSaveFocusState(
                columnListState.firstVisibleItemIndex,
                columnListState.firstVisibleItemScrollOffset,
                currentFocusSnapshot.rowKey,
                emptyMap(), // Classic doesn't use ID-based restoration for inner rows yet
                focusState.catalogRowScrollStates + rowStates.mapValues { it.value.firstVisibleItemIndex },
                focusState.catalogRowScrollAnchors,
                currentFocusSnapshot.rowIndex,
                currentFocusSnapshot.itemIndex
            )
        }
    }

    val echoContext = LocalContext.current
    LaunchedEffect(echoContext) {
        EchoBannerPrefs.ensureLoaded(echoContext)
        LegacyTopBarPrefs.ensureLoaded(echoContext)
    }
    val echoHomeEnabled by EchoBannerPrefs.homeEnabled.collectAsState()
    val topBarEnabled by LegacyTopBarPrefs.enabled.collectAsState()
    val heroVisible = (uiState.heroSectionEnabled || echoHomeEnabled) && uiState.heroItems.isNotEmpty()

    val heroExpected = uiState.heroSectionEnabled
    val heroResolved = !heroExpected || heroVisible
    var heroDeferTimedOut by remember { mutableStateOf(false) }
    LaunchedEffect(shouldRequestInitialFocus, heroExpected) {
        if (!shouldRequestInitialFocus || !heroExpected) return@LaunchedEffect
        delay(2000)
        heroDeferTimedOut = true
    }
    val deferContentFocus = shouldRequestInitialFocus && !heroResolved && !heroDeferTimedOut

    LaunchedEffect(shouldRequestInitialFocus, heroVisible) {
        if (!shouldRequestInitialFocus || !heroVisible) return@LaunchedEffect
        columnListState.scrollToItem(0)
        repeat(8) {
            withFrameNanos { }
            val focused = runCatching { heroFocusRequester.requestFocus(); true }
                .getOrDefault(false)
            if (focused) return@LaunchedEffect
        }
    }

    val shouldRestoreHeroFocus = restoringFocus && heroVisible &&
        focusState.focusedRowKey == "hero_carousel"
    LaunchedEffect(shouldRestoreHeroFocus) {
        if (!shouldRestoreHeroFocus) return@LaunchedEffect
        columnListState.scrollToItem(0)
        repeat(8) {
            withFrameNanos { }
            val focused = runCatching { heroFocusRequester.requestFocus(); true }
                .getOrDefault(false)
            if (focused) {
                restoringFocus = false
                return@LaunchedEffect
            }
        }
    }

    val contentFocusRequester = LocalContentFocusRequester.current

    // Surfaced from [Modifier.dpadVerticalFastScroll] so cards inside the
    // LazyColumn can hide their focus chrome while the list is being dragged
    // by a held DPAD_UP / DPAD_DOWN (see [LocalFastScrollActive] below).
    val isFastScrollingState = remember { mutableStateOf(false) }
    var isFastScrolling by isFastScrollingState

    // Stabilize map references to avoid recomposing every row when a single trailer URL changes.
    val stableTrailerPreviewUrls = remember { androidx.compose.runtime.mutableStateOf(trailerPreviewUrls) }
        .apply { value = trailerPreviewUrls }
    val stableTrailerPreviewAudioUrls = remember { androidx.compose.runtime.mutableStateOf(trailerPreviewAudioUrls) }
        .apply { value = trailerPreviewAudioUrls }
    var focusedArtwork by remember { mutableStateOf<ClassicFocusArtwork?>(null) }
    val savedHeroIndex = rememberSaveable { mutableIntStateOf(0) }
    var activeHeroItem by remember(uiState.heroItems.firstOrNull()?.id) {
        mutableStateOf(uiState.heroItems.getOrNull(savedHeroIndex.intValue) ?: uiState.heroItems.firstOrNull())
    }
    val latestOnItemFocus by rememberUpdatedState(onItemFocus)
    val latestOnRequestTrailerPreview by rememberUpdatedState(onRequestTrailerPreview)

    // Track focused catalog item for trailer preview requests (mirrors ModernHomeContent behavior).
    var focusedCatalogItem by remember { mutableStateOf<MetaPreview?>(null) }
    LaunchedEffect(uiState.focusedPosterBackdropTrailerEnabled) {
        if (!uiState.focusedPosterBackdropTrailerEnabled) return@LaunchedEffect
        snapshotFlow { focusedCatalogItem }.collectLatest { item ->
            if (item == null) return@collectLatest
            if (stableTrailerPreviewUrls.value.containsKey(item.id)) return@collectLatest
            delay(150)
            com.nuvio.tv.RemoteMotion.awaitIdle()
            if (focusedCatalogItem?.id != item.id) return@collectLatest
            latestOnRequestTrailerPreview(item)
        }
    }

    val handleMetaFocus: (MetaPreview) -> Unit = remember(uiState.classicFocusGradientEnabled, uiState.focusedPosterBackdropExpandEnabled, uiState.focusedPosterBackdropTrailerEnabled, globalLandscape) {
        { item ->
            if (uiState.classicFocusGradientEnabled) {
                focusedArtwork = item.toClassicFocusArtwork(uiState.focusedPosterBackdropExpandEnabled, useLandscape = globalLandscape)
            }
            if (uiState.focusedPosterBackdropTrailerEnabled) {
                focusedCatalogItem = item
            }
            latestOnItemFocus(item)
        }
    }

    val handleHeroFocus: (MetaPreview) -> Unit = remember(uiState.classicFocusGradientEnabled) {
        { item ->
            currentFocusSnapshot.rowIndex = -2
            currentFocusSnapshot.itemIndex = 0
            currentFocusSnapshot.rowKey = "hero_carousel"
            activeRowKeyState.value = null
            if (uiState.classicFocusGradientEnabled) {
                focusedArtwork = null
            }
            latestOnItemFocus(item)
        }
    }

    LaunchedEffect(uiState.classicFocusGradientEnabled) {
        if (!uiState.classicFocusGradientEnabled) {
            focusedArtwork = null
        }
    }

    if (deferContentFocus) {
        // When the startup splash is active it already shows a spinner,
        // so skip the redundant loading indicator underneath.
        if (!LocalStartupSplashEnabled.current) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                LoadingIndicator()
            }
        }
        return
    }

    // Lazy catalog loading: trigger load when rows approach visibility
    val latestOnRequestLazyCatalogLoad = rememberUpdatedState(onRequestLazyCatalogLoad)
    val latestVisibleHomeRows = rememberUpdatedState(visibleHomeRows)
    LaunchedEffect(columnListState) {
        val prefetchAhead = 1
        snapshotFlow {
            val info = columnListState.layoutInfo
            val firstVisible = info.visibleItemsInfo.firstOrNull()?.index ?: -1
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            firstVisible to lastVisible
        }.collectLatest { (firstVisible, lastVisible) ->
            if (lastVisible < 0) return@collectLatest
            // Debounce: restarts on every new emission during rapid scroll.
            // Only fires when visible indices stabilize for 240ms.
            delay(240)
            val rows = latestVisibleHomeRows.value
            // Offset for hero + CW sections that precede homeRows in LazyColumn
            val heroOffset = if (uiState.heroSectionEnabled && uiState.heroItems.isNotEmpty()) 1 else 0
            val cwOffset = if (uiState.continueWatchingEnabled && uiState.continueWatchingItems.isNotEmpty()) 1 else 0
            val rowsOffset = heroOffset + cwOffset + (if (homeVideos.isNotEmpty()) 1 else 0)
            for (idx in firstVisible.coerceAtLeast(0)..(lastVisible + prefetchAhead)) {
                val rowIdx = idx - rowsOffset
                val row = rows.getOrNull(rowIdx) ?: continue
                if (row is HomeRow.Catalog && row.row.isLoading &&
                    row.row.items.firstOrNull()?.id?.startsWith("__placeholder_") == true
                ) {
                    val key = row.row.legacyKey()
                    latestOnRequestLazyCatalogLoad.value(key)
                }
            }
        }
    }

    val isVerticalScrollingState = remember(columnListState) {
        derivedStateOf { columnListState.isScrollInProgress }
    }
    val immersiveFadeDistancePx = remember(density) {
        with(density) { CLASSIC_IMMERSIVE_FADE_DISTANCE.toPx() }
    }
    val immersiveBackdropAlpha = remember(columnListState, immersiveFadeDistancePx) {
        derivedStateOf {
            if (columnListState.firstVisibleItemIndex > 0) {
                0f
            } else {
                1f - (columnListState.firstVisibleItemScrollOffset / immersiveFadeDistancePx)
                    .coerceIn(0f, 1f)
            }
        }
    }
    val catalogFocusBackdropVisible = remember(immersiveBackdropAlpha, heroVisible) {
        derivedStateOf { !heroVisible || immersiveBackdropAlpha.value <= 0f }
    }
    val immersiveBackdropVisible = remember(immersiveBackdropAlpha) {
        derivedStateOf { immersiveBackdropAlpha.value > 0f }
    }
    val backgroundColor = NuvioTheme.colors.Background
    // Live TV fork: On Demand's own background (null on Home).
    val pageCoat = LocalPageCoat.current
    CompositionLocalProvider(
        LocalBringIntoViewSpec provides verticalBringIntoViewSpec,
        LocalFastScrollActive provides isFastScrollingState,
        LocalVerticalRowsScrolling provides isVerticalScrollingState
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .homeLayoutBackground()
    ) {
    if (heroVisible && !echoHomeEnabled) {
        ClassicImmersiveHeroBackdrop(
            activeHeroItemProvider = { activeHeroItem },
            immersiveBackdropVisible = immersiveBackdropVisible
        )
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (pageCoat == null) Modifier.drawBehind {
                    val coverAlpha = 1f - immersiveBackdropAlpha.value
                    if (coverAlpha > 0f && coverAlpha < 1f) {
                        drawRect(color = backgroundColor, alpha = coverAlpha)
                    }
                } else Modifier.pageCoat(pageCoat) {
                    val coverAlpha = 1f - immersiveBackdropAlpha.value
                    if (coverAlpha < 1f) coverAlpha else 0f
                }
            )
    )
    ClassicFocusGradientBackdrop(
        artworkProvider = { focusedArtwork },
        enabled = uiState.classicFocusGradientEnabled,
        visibleProvider = { catalogFocusBackdropVisible.value },
        updatesPausedProvider = { isFastScrolling },
        modifier = Modifier.fillMaxSize()
    )
    LazyColumn(
        state = columnListState,
        modifier = Modifier
            .fillMaxSize()
            .padding(top = topInset)
            .onFocusChanged { contentHasFocus.value = it.hasFocus }
            .focusRequester(contentFocusRequester)
            .focusRestorer()
            .dpadVerticalFastScroll(
                scrollableState = columnListState,
                onFastScrollingChanged = { isFastScrolling = it },
                resolveVerticalLanding = { sign ->
                    // Pick the item currently occupying the leading edge of
                    // the viewport, then map its LazyColumn key back to the
                    // matching FocusRequester. Hero has its own requester;
                    // row items carry requesters in [rowFocusRequesters].
                    // Continue Watching is a full-width section with no direct
                    // requester, so if it ends up at the edge we fall through
                    // to the nearest requester-bearing neighbour instead of
                    // dropping focus.
                    val layoutInfo = columnListState.layoutInfo
                    val visibleItems = layoutInfo.visibleItemsInfo
                    val lastIdx = layoutInfo.totalItemsCount - 1
                    val viewportEnd = layoutInfo.viewportEndOffset
                    val lastItemAtBottom = lastIdx >= 0 &&
                        visibleItems.lastOrNull { it.index == lastIdx }?.let {
                            it.offset + it.size <= viewportEnd
                        } == true
                    val upwardTopItem = if (sign < 0) {
                        visibleItems.firstOrNull()?.takeIf {
                            it.offset > -it.size / 2
                        }
                    } else null
                    val target = when {
                        lastItemAtBottom -> visibleItems.lastOrNull { it.index == lastIdx }
                        upwardTopItem != null -> upwardTopItem
                        else ->
                            visibleItems.firstOrNull { it.offset >= 0 }
                                ?: visibleItems.firstOrNull()
                    }
                    fun requesterForKey(k: String?): FocusRequester? = when {
                        k == null -> null
                        k == "hero_carousel" -> heroFocusRequester
                        rowFocusRequesters.containsKey(k) -> rowFocusRequesters[k]
                        else -> {
                            val baseKey = k.substringBeforeLast('_')
                            rowFocusRequesters[baseKey]
                        }
                    }
                    val requester = if (target == null) null
                    else requesterForKey(target.key as? String)
                        ?: visibleItems.firstNotNullOfOrNull { requesterForKey(it.key as? String) }

                    requester?.let { req ->
                        scope.launch {
                            repeat(6) {
                                val ok = runCatching { req.requestFocus(FocusDirection.Enter) }
                                    .getOrDefault(false)
                                if (ok) return@launch
                                withFrameNanos { }
                            }
                        }
                    }
                    null // Classic uses imperative requestFocus
                },
            ),
        contentPadding = PaddingValues(top = if (heroVisible) NuvioTheme.spacing.none else NuvioTheme.spacing.xl, bottom = NuvioTheme.spacing.xl),
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxl)
    ) {
        if (heroVisible) {
            item(key = "hero_carousel", contentType = "hero") {
                if (echoHomeEnabled) {
                    EchoHeroBannerCard(
                        items = uiState.heroItems,
                        bannerHeight = 372.dp,
                        horizontalPadding = 16.dp,
                        topPadding = 10.dp,
                        bottomPadding = 4.dp,
                        firstButtonFocusRequester = if (shouldRequestInitialFocus || shouldRestoreHeroFocus) heroFocusRequester else null,
                        mdbListRatingOrder = uiState.mdbListRatingOrder,
                        trailerPreviewUrls = trailerPreviewUrls,
                        trailerPreviewAudioUrls = trailerPreviewAudioUrls,
                        onRequestTrailerPreview = onRequestTrailerPreview,
                        onWatchNow = { item ->
                            val playAction = EchoBannerActions.onPlayItem
                            if (playAction != null) playAction(item, "", false)
                            else onNavigateToDetail(item.id, item.apiType, "")
                        },
                        onPlayLongPress = { item ->
                            val playAction = EchoBannerActions.onPlayItem
                            if (playAction != null) playAction(item, "", true)
                            else onNavigateToDetail(item.id, item.apiType, "")
                        },
                        onMoreInfo = { item -> onNavigateToDetail(item.id, item.apiType, "") },
                        onBannerFocused = {
                            scope.launch { columnListState.animateScrollToItem(0, 0) }
                        },
                    )
                } else {
                    HeroCarousel(
                        items = uiState.heroItems.asStable(),
                        focusRequester = if (shouldRequestInitialFocus || shouldRestoreHeroFocus) heroFocusRequester else null,
                        showImdbRatings = uiState.homeImdbRatingsVisibility.showRatings,
                        mdbListShowOnHero = uiState.mdbListShowOnHero,
                        mdbListRatingOrder = uiState.mdbListRatingOrder,
                        descriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
                        onActiveItemChanged = { item ->
                            activeHeroItem = item
                            val idx = uiState.heroItems.indexOfFirst { it.id == item.id }
                            if (idx >= 0) savedHeroIndex.intValue = idx
                        },
                        showBackdrop = false,
                        height = 400.dp - topInset,
                        onItemFocus = handleHeroFocus,
                        initialActiveIndex = savedHeroIndex.intValue,
                        onItemClick = { item ->
                            onNavigateToDetail(
                                item.id,
                                item.apiType,
                                ""
                            )
                        }
                    )
                }
            }
        }

        // Live TV fork: the Live TV row, above Continue watching (when set so).
        if (liveTvRowAbove == true) item(key = "live_tv_home_above", contentType = "live_tv_home") {
            com.nuvio.tv.livetv.home.LiveTvHomeRow(above = true, startPadding = NuvioTheme.spacing.xxxl, titleStyle = MaterialTheme.typography.headlineMedium)
        }
        if (uiState.continueWatchingEnabled && uiState.continueWatchingItems.isNotEmpty()) {
            item(key = "continue_watching", contentType = "continue_watching") {
            androidx.compose.runtime.CompositionLocalProvider(com.nuvio.tv.livetv.home.LocalLiveTvHintHere provides (liveTvRowAbove == true)) {
                LaunchedEffect(cwPendingScrollToStart.intValue) {
                    if (cwPendingScrollToStart.intValue > 0) {
                        cwListState.scrollToItem(0, 0)
                        cwRowFocusRequester.let { runCatching { it.requestFocus() } }
                        cwPendingScrollToStart.intValue = 0
                    }
                }
                val cardItems = remember(
                    uiState.continueWatchingItems,
                    uiState.customPosterUrlPattern,
                    uiState.customPosterEnabledScreens,
                ) {
                    uiState.continueWatchingItems.withCustomPosterUrls(
                        com.nuvio.tv.core.poster.patternForScreen(uiState.customPosterUrlPattern, com.nuvio.tv.core.poster.CustomPosterScreen.CONTINUE_WATCHING, uiState.customPosterEnabledScreens)
                    )
                }
                ContinueWatchingSection(
                    items = cardItems,
                    onItemClick = { item ->
                        onContinueWatchingClick(item)
                    },
                    onStartFromBeginning = onContinueWatchingStartFromBeginning,
                    showManualPlayOption = showContinueWatchingManualPlayOption,
                    onPlayManually = onContinueWatchingPlayManually,
                    onDetailsClick = onContinueWatchingDetails,
                    onMarkWatched = onMarkContinueWatchingWatched,
                    onRemoveItem = { item ->
                        val contentId = when (item) {
                            is ContinueWatchingItem.InProgress -> item.progress.contentId
                            is ContinueWatchingItem.NextUp -> item.info.contentId
                        }
                        val season = when (item) {
                            is ContinueWatchingItem.InProgress -> item.progress.season
                            is ContinueWatchingItem.NextUp -> item.info.seedSeason
                        }
                        val episode = when (item) {
                            is ContinueWatchingItem.InProgress -> item.progress.episode
                            is ContinueWatchingItem.NextUp -> item.info.seedEpisode
                        }
                        val isNextUp = item is ContinueWatchingItem.NextUp
                        onRemoveContinueWatching(contentId, season, episode, isNextUp)
                    },
                    focusedItemIndex = when {
                        focusState.hasSavedFocus && focusState.focusedRowIndex == -1 -> focusState.focusedItemIndex
                        shouldRequestInitialFocus && !heroVisible -> 0
                        else -> -1
                    },
                    onItemFocused = { itemIndex ->
                        currentFocusSnapshot.rowIndex = -1
                        currentFocusSnapshot.itemIndex = itemIndex
                        currentFocusSnapshot.rowKey = "continue_watching"
                        activeRowKeyState.value = "continue_watching"
                        cwFocusedIndex.intValue = itemIndex
                        onFocusedRowKeyChanged(null)
                        if (uiState.classicFocusGradientEnabled) {
                            focusedArtwork = cardItems.getOrNull(itemIndex)
                                ?.toClassicFocusArtwork(uiState.continueWatchingCardStyle, uiState.useEpisodeThumbnailsInCw)
                        }
                    },
                    blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
                    useEpisodeThumbnails = uiState.useEpisodeThumbnailsInCw,
                    focusRequesters = cwItemFocusRequesters,
                    rowFocusRequester = cwRowFocusRequester,
                    lastFocusedIndexState = lastFocusedCwIndex,
                    cardWidth = classicContinueWatchingCardWidth,
                    imageHeight = classicContinueWatchingImageHeight,
                    cardStyle = uiState.continueWatchingCardStyle,
                    cornerRadius = posterCardStyle.cornerRadius,
                    posterTitleOverride = classicPosterTitleStyle,
                    listState = cwListState
                )
            }
}
        }

        // Live TV fork: the Live TV row, below Continue watching (the default).
        if (liveTvRowAbove == false) item(key = "live_tv_home_below", contentType = "live_tv_home") {
            com.nuvio.tv.livetv.home.LiveTvHomeRow(above = false, startPadding = NuvioTheme.spacing.xxxl, titleStyle = MaterialTheme.typography.headlineMedium)
        }
        if (homeVideos.isNotEmpty()) item(key = "media_videos") {
            com.nuvio.tv.mediaextras.VideoHomeRow(homeVideos, NuvioTheme.spacing.xxxl, cornerRadius = posterCardStyle.cornerRadius, titleStyle = MaterialTheme.typography.headlineMedium, titleBottom = NuvioTheme.spacing.md)
        }
        if (uiState.continueWatchingEnabled && uiState.upcomingItems.isNotEmpty()) {
            item(key = "upcoming_section", contentType = "upcoming_section") {
                LaunchedEffect(upcomingPendingScrollToStart.intValue) {
                    if (upcomingPendingScrollToStart.intValue > 0) {
                        upcomingListState.scrollToItem(0, 0)
                        upcomingRowFocusRequester.let { runCatching { it.requestFocus() } }
                        upcomingPendingScrollToStart.intValue = 0
                    }
                }
                val cardItems = remember(
                    uiState.upcomingItems,
                    uiState.customPosterUrlPattern,
                    uiState.customPosterEnabledScreens,
                ) {
                    uiState.upcomingItems.withCustomPosterUrls(
                        com.nuvio.tv.core.poster.patternForScreen(uiState.customPosterUrlPattern, com.nuvio.tv.core.poster.CustomPosterScreen.CONTINUE_WATCHING, uiState.customPosterEnabledScreens)
                    )
                }
                ContinueWatchingSection(
                    items = cardItems,
                    title = stringResource(R.string.upcoming_section_title),
                    onItemClick = { item ->
                        onContinueWatchingClick(item)
                    },
                    onStartFromBeginning = onContinueWatchingStartFromBeginning,
                    showManualPlayOption = showContinueWatchingManualPlayOption,
                    onPlayManually = onContinueWatchingPlayManually,
                    onDetailsClick = onContinueWatchingDetails,
                    onMarkWatched = onMarkContinueWatchingWatched,
                    onRemoveItem = { item ->
                        val contentId = when (item) {
                            is ContinueWatchingItem.InProgress -> item.progress.contentId
                            is ContinueWatchingItem.NextUp -> item.info.contentId
                        }
                        val season = when (item) {
                            is ContinueWatchingItem.InProgress -> item.progress.season
                            is ContinueWatchingItem.NextUp -> item.info.seedSeason
                        }
                        val episode = when (item) {
                            is ContinueWatchingItem.InProgress -> item.progress.episode
                            is ContinueWatchingItem.NextUp -> item.info.seedEpisode
                        }
                        val isNextUp = item is ContinueWatchingItem.NextUp
                        onRemoveContinueWatching(contentId, season, episode, isNextUp)
                    },
                    blurUnwatchedEpisodes = uiState.blurUnwatchedEpisodes,
                    useEpisodeThumbnails = uiState.useEpisodeThumbnailsInCw,
                    focusRequesters = upcomingItemFocusRequesters,
                    rowFocusRequester = upcomingRowFocusRequester,
                    lastFocusedIndexState = lastFocusedUpcomingIndex,
                    onItemFocused = { itemIndex ->
                        currentFocusSnapshot.rowIndex = -1
                        currentFocusSnapshot.itemIndex = itemIndex
                        currentFocusSnapshot.rowKey = "upcoming_section"
                        activeRowKeyState.value = "upcoming_section"
                        cwFocusedIndex.intValue = itemIndex
                        onFocusedRowKeyChanged(null)
                        if (uiState.classicFocusGradientEnabled) {
                            focusedArtwork = cardItems.getOrNull(itemIndex)
                                ?.toClassicFocusArtwork(uiState.continueWatchingCardStyle, uiState.useEpisodeThumbnailsInCw)
                        }
                    },
                    cardWidth = classicContinueWatchingCardWidth,
                    imageHeight = classicContinueWatchingImageHeight,
                    cardStyle = uiState.continueWatchingCardStyle,
                    cornerRadius = posterCardStyle.cornerRadius,
                    posterTitleOverride = classicPosterTitleStyle,
                    listState = upcomingListState
                )
            }
        }

        itemsIndexed(
            items = visibleHomeRows,
            key = { index, item ->
                when (item) {
                    is HomeRow.Catalog -> {
                        val r = item.row
                        "${r.stableKey()}_$index"
                    }
                    is HomeRow.CollectionRow -> "collection_${item.collection.id}"
                    is HomeRow.PlaceholderCatalog -> "${item.stableCatalogKey}_$index"
                    is HomeRow.LiveRow -> item.key
                }
            },
            contentType = { _, item ->
                when (item) {
                    is HomeRow.Catalog -> "catalog_row"
                    is HomeRow.CollectionRow -> "collection_row"
                    is HomeRow.PlaceholderCatalog -> "catalog_row"
                    is HomeRow.LiveRow -> "live_home_row"
                }
            }
        ) { index, homeRow ->
            when (homeRow) {
                is HomeRow.Catalog -> {
                    val catalogRow = homeRow.row
                    val catalogKey = remember(catalogRow) { catalogRow.stableKey() }
                    val currentItemKeys = remember(catalogRow) { catalogRow.stableItemKeys() }
                    rowFocusedItemIndex[catalogKey]?.let { storedIdx ->
                        previousRowItemKeys[catalogKey]
                            ?.getOrNull(storedIdx)
                            ?.let { currentItemKeys.indexOf(it) }
                            ?.takeIf { it >= 0 && it != storedIdx }
                            ?.let { relocatedIdx ->
                                rowFocusedItemIndex[catalogKey] = relocatedIdx
                                Snapshot.withoutReadObservation {
                                    if (activeRowKeyState.value == catalogKey) {
                                        activeRowItemIndexState.intValue = relocatedIdx
                                        currentFocusSnapshot.itemIndex = relocatedIdx
                                    }
                                }
                            }
                    }
                    previousRowItemKeys[catalogKey] = currentItemKeys
                    // Match by saved row key first, fall back to index
                    val shouldRestoreFocus = restoringFocus &&
                        (currentFocusSnapshot.rowKey == catalogKey || index == focusState.focusedRowIndex)
                    val shouldInitialFocusFirstCatalogRow =
                        shouldRequestInitialFocus &&
                            !heroVisible &&
                            (!uiState.continueWatchingEnabled || uiState.continueWatchingItems.isEmpty()) &&
                            // Live TV fork: the first poster row (a Live TV row may be above it).
                            index == visibleHomeRows.indexOfFirst { it is HomeRow.Catalog }
                    val focusedItemIndex = when {
                        shouldRestoreFocus -> focusState.focusedItemIndex
                        shouldInitialFocusFirstCatalogRow -> 0
                        else -> -1
                    }

                    val listState = rowStates.getOrPut(catalogKey) {
                        LazyListState(
                            firstVisibleItemIndex = focusState.catalogRowScrollStates[catalogKey] ?: 0
                        )
                    }
                    val rowFocusRequester = rowFocusRequesters.getOrPut(catalogKey) { FocusRequester() }

                    androidx.compose.runtime.CompositionLocalProvider(com.nuvio.tv.livetv.home.LocalLiveTvHintHere provides (liveTvRowAbove == true && index == 0 && !(uiState.continueWatchingEnabled && uiState.continueWatchingItems.isNotEmpty()))) {
                    CatalogRowSection(
                        catalogRow = catalogRow,
                        posterCardStyle = classicCatalogPosterCardStyle,
                        showPosterLabels = uiState.posterLabelsEnabled,
                        showImdbRatings = uiState.homeImdbRatingsVisibility.showRatings,
                        showAddonName = uiState.catalogAddonNameEnabled,
                        showCatalogTypeSuffix = uiState.catalogTypeSuffixEnabled,
                        focusedPosterBackdropExpandEnabled = uiState.focusedPosterBackdropExpandEnabled,
                        focusedPosterBackdropExpandDelaySeconds = uiState.focusedPosterBackdropExpandDelaySeconds,
                        focusedPosterBackdropTrailerEnabled = uiState.focusedPosterBackdropTrailerEnabled,
                        focusedPosterBackdropTrailerMuted = uiState.focusedPosterBackdropTrailerMuted,
                        descriptionAutoScrollEnabled = uiState.heroDescriptionAutoScrollEnabled,
                        trailerPreviewUrls = stableTrailerPreviewUrls.value,
                        trailerPreviewAudioUrls = stableTrailerPreviewAudioUrls.value,
                        onRequestTrailerPreview = onRequestTrailerPreview,
                        onItemFocus = handleMetaFocus,
                        isItemWatched = isCatalogItemWatched,
                        onItemLongPress = onCatalogItemLongPress,
                        seeAllLabel = catalogSeeAllLabel,
                        onItemClick = { id, type, addonBaseUrl ->
                            onNavigateToDetail(id, type, addonBaseUrl)
                        },
                        onSeeAll = {
                            onNavigateToCatalogSeeAll(
                                catalogRow.catalogId,
                                catalogRow.addonId,
                                catalogRow.apiType
                            )
                        },
                        rowFocusRequester = rowFocusRequester,
                        listState = listState,
                        enableRowFocusRestorer = true,
                        focusedItemIndex = focusedItemIndex,
                        restorerFocusedIndex = rowFocusedItemIndex[catalogKey] ?: focusedItemIndex,
                        onItemFocused = { itemIndex ->
                            if (!shouldRestoreFocus || itemIndex == focusedItemIndex) {
                                if (restoringFocus) restoringFocus = false
                                currentFocusSnapshot.rowIndex = index
                                currentFocusSnapshot.itemIndex = itemIndex
                                currentFocusSnapshot.rowKey = catalogKey
                                activeRowKeyState.value = catalogKey
                                activeRowItemIndexState.intValue = itemIndex
                                onFocusedRowKeyChanged(catalogKey)
                                rowFocusedItemIndex[catalogKey] = itemIndex
                            }
                        }
                    )
                    }
                }

                is HomeRow.CollectionRow -> {
                    val collectionKey = "collection_${homeRow.collection.id}"
                    // Match by saved row key first, fall back to index
                    val shouldRestoreCollectionFocus = restoringFocus &&
                        (currentFocusSnapshot.rowKey == collectionKey || index == focusState.focusedRowIndex)
                    val collectionFocusedItemIndex = if (shouldRestoreCollectionFocus) {
                        focusState.focusedItemIndex
                    } else {
                        -1
                    }
                    val listState = rowStates.getOrPut(collectionKey) {
                        LazyListState(
                            firstVisibleItemIndex = focusState.catalogRowScrollStates[collectionKey] ?: 0
                        )
                    }

                    CollectionRowSection(
                        collection = homeRow.collection,
                        onFolderClick = onNavigateToFolderDetail,
                        onFolderLongPress = onFolderLongPress,
                        listState = listState,
                        posterCardStyle = classicSecondaryPosterCardStyle,
                        focusedItemIndex = collectionFocusedItemIndex,
                        rowFocusRequester = rowFocusRequesters.getOrPut(collectionKey) { FocusRequester() },
                        onItemFocused = { itemIndex ->
                            if (restoringFocus) restoringFocus = false
                            currentFocusSnapshot.rowIndex = index
                            currentFocusSnapshot.itemIndex = itemIndex
                            currentFocusSnapshot.rowKey = collectionKey
                            activeRowKeyState.value = collectionKey
                            activeRowItemIndexState.intValue = itemIndex
                            onFocusedRowKeyChanged(null)
                            rowFocusedItemIndex[collectionKey] = itemIndex
                            if (uiState.classicFocusGradientEnabled) {
                                focusedArtwork = homeRow.collection.folders.getOrNull(itemIndex)
                                    ?.toClassicFocusArtwork(uiState.focusedPosterBackdropExpandEnabled)
                            }
                        }
                    )
                }

                is HomeRow.PlaceholderCatalog -> { }

                // Live TV fork: a Live TV or Sports row, sized like this layout's posters.
                is HomeRow.LiveRow -> {
                    com.nuvio.tv.livetv.home.HomeLiveRowSection(
                        rowKey = homeRow.key,
                        style = com.nuvio.tv.livetv.home.HomeLiveRowStyle.fromPoster(
                            posterWidth = classicCatalogPosterCardStyle.width,
                            posterHeight = classicCatalogPosterCardStyle.height,
                            startPadding = NuvioTheme.spacing.xxxl,
                            cornerRadius = classicCatalogPosterCardStyle.cornerRadius,
                            titleStyle = MaterialTheme.typography.headlineMedium,
                            cardSpacing = NuvioTheme.spacing.lg
                        ).copy(landscape = globalLandscape)
                    )
                }
            }
        }
    }
    }
    } // CompositionLocalProvider
}

@Composable
private fun ClassicImmersiveHeroBackdrop(
    activeHeroItemProvider: () -> MetaPreview?,
    immersiveBackdropVisible: androidx.compose.runtime.State<Boolean>
) {
    val item = activeHeroItemProvider() ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                if (immersiveBackdropVisible.value) {
                    drawContent()
                }
            }
    ) {
        HeroCarouselBackdrop(
            item = item,
            fullPage = true,
            modifier = Modifier.fillMaxSize()
        )
    }
}

internal fun MetaPreview.toClassicFocusArtwork(useBackdrop: Boolean, useLandscape: Boolean = false): ClassicFocusArtwork {
    return ClassicFocusArtwork(
        imageUrl = if (useLandscape) {
            landscapePoster ?: background ?: poster
        } else if (useBackdrop) {
            background ?: landscapePoster ?: poster
        } else {
            poster ?: landscapePoster ?: background
        },
        seed = "$id|$name|$apiType",
        fallbackImageUrl = poster
    )
}

private fun ContinueWatchingItem.toClassicFocusArtwork(
    cardStyle: ContinueWatchingCardStyle,
    useEpisodeThumbnails: Boolean
): ClassicFocusArtwork {
    val cardImageUrl = continueWatchingImageModel(
        item = this,
        useEpisodeThumbnails = continueWatchingUsesEpisodeThumbnails(cardStyle, useEpisodeThumbnails),
        preferPosterArtwork = cardStyle != ContinueWatchingCardStyle.CARD
    )
    return when (this) {
        is ContinueWatchingItem.InProgress -> ClassicFocusArtwork(
            imageUrl = cardImageUrl,
            seed = "${progress.contentId}|${progress.name}|${progress.contentType}",
            fallbackImageUrl = originalPoster ?: progress.backdrop ?: progress.poster
        )
        is ContinueWatchingItem.NextUp -> ClassicFocusArtwork(
            imageUrl = cardImageUrl,
            seed = "${info.contentId}|${info.name}|${info.contentType}",
            fallbackImageUrl = originalPoster ?: info.backdrop ?: info.poster
        )
    }
}

private fun CollectionFolder.toClassicFocusArtwork(useBackdrop: Boolean): ClassicFocusArtwork {
    return ClassicFocusArtwork(
        imageUrl = if (useBackdrop) {
            heroBackdropUrl ?: coverImageUrl
        } else {
            coverImageUrl ?: heroBackdropUrl
        },
        seed = "$id|$title",
        fallbackImageUrl = coverImageUrl
    )
}
