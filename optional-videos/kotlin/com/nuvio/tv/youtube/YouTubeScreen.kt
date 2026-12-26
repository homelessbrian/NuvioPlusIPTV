/*
 * Nuvio One by zoga2o3-ops, samde and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/youtube/YouTubeScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import com.nuvio.tv.livetv.mui.muiBackRow
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.muiWideRow
import com.nuvio.tv.livetv.mui.LocalMuiK
import com.nuvio.tv.livetv.mui.LocalMuiScaled
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTheme
import com.nuvio.tv.livetv.mui.MuiTopBarClockGap
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.MuiTopClock
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.muiTopBarRow
import com.nuvio.tv.livetv.mui.muiTopBarInset
import com.nuvio.tv.livetv.mui.MuiChrome
import com.nuvio.tv.livetv.mui.MuiTopBarRowHeight
import com.nuvio.tv.livetv.modern.ModernPrefs
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.ui.platform.LocalConfiguration

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.livetv.ui.LoadReportDialog
import java.util.Date
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import coil3.compose.AsyncImage
import com.nuvio.tv.core.qr.QrCodeGenerator

/** Live badges, errors and the signed-in mark: the new look's red. */
private val YtRed: Color get() = Mui.Live
/** Cards and buttons: the new look's card colour, so NuTube follows the theme like the other pages. */
private val CardBg: Color get() = Mui.Card
/** The page is laid out at 90% density, so the same number of dp covers more of the screen. */
private const val YouTubeContentScale = 0.90f
/** Space between feed rows. */
private const val ROW_GAP_DP = 14f
/** Everything in a feed row except the picture: name 22 + gap 6 + card text 7+19+2+16+7 + row gap 14, plus a little room. */
private const val ROW_CHROME_DP = 22f + 6f + 51f + ROW_GAP_DP + 4f
/** How many feed rows fit on one screen: two whole rows. */
private const val ROWS_PER_SCREEN = 2f
/** A row that arrives with fewer cards than this (YouTube's Home often sends only 5) loads its next page by itself. */
private const val ROW_FILL_ITEMS = 12
/** Small edge margin for the page. The side menu's own room comes from LocalForkPageInset. */
private val YouTubeEdgeInset = 28.dp

/**
 * The YouTube page: its own section in the side menu, laid out like the YouTube app: feeds along
 * the top, then rows or a grid. Videos play in Nuvio's own player via [onPlay]; nothing here feeds
 * Home or Continue Watching.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun YouTubeScreen(
    onPlay: (YtPlayable) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: YouTubeViewModel,
    accountViewModel: YouTubeAccountViewModel,
    /** The settings panel is open over this page. */
    settingsOpen: Boolean = false
) {
    val state by viewModel.state.collectAsState()
    val error by viewModel.error.collectAsState()
    val cardMenu by viewModel.menu.collectAsState()

    // YouTube changes its recommendations over time. A TV app can stay in memory for days, so
    // reload a stale feed when the app comes back instead of showing the same rows forever.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        // A new observer is told about the resume that already happened. That isn't the app coming back: it's this
        // page returning after a video, which keeps the feed and your place in it.
        var watching = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && watching) viewModel.refreshIfStale()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        watching = true
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var query by remember { mutableStateOf("") }
    // NuTube sits slightly smaller than the rest of the app, so a 1080p TV shows more cards
    // and the header/tabs stop feeling oversized. Everything inside the page scales together,
    // and follows Interface size like the other pages.
    val baseDensity = LocalDensity.current
    val sizeFactor = ModernPrefs.sizeFactor
    val contentDensity = remember(baseDensity, sizeFactor) {
        Density(baseDensity.density * YouTubeContentScale * sizeFactor, baseDensity.fontScale)
    }

    // Signing in happens on this page: the code shows here.
    val account by accountViewModel.state.collectAsState()
    var showAccounts by remember { mutableStateOf(false) }
    var suggestionsOpen by remember { mutableStateOf(false) }
    val suggestions by viewModel.suggestions.collectAsState()
    val firstSuggestion = remember { FocusRequester() }
    // Search stays a magnifier until it's opened, so the header isn't dominated by a text box.
    var searchExpanded by remember { mutableStateOf(false) }
    var searchEditing by remember { mutableStateOf(false) }
    var collapseToSearchIcon by remember { mutableStateOf(false) }
    // Scrolling down through the cards collapses the header and tab strip so more cards fit.
    var headerHidden by remember { mutableStateOf(false) }
    var headerHideSuppressedUntil by remember { mutableLongStateOf(0L) }
    var focusHeaderAfterBack by remember { mutableStateOf(false) }
    var showDebugReport by remember { mutableStateOf(false) }
    val selectedTabFocus = remember { FocusRequester() }
    val searchIconFocus = remember { FocusRequester() }
    // Down from any tab should land on the first video card, not whichever card happens
    // to sit underneath that tab.
    val firstCardFocus = remember { FocusRequester() }
    var feedScrollToTopTick by remember { mutableIntStateOf(0) }
    val hasFeed = state.rows.isNotEmpty() || state.grid.isNotEmpty() || state.subs != null
    val focusFeedFromTabs = {
        if (hasFeed) feedScrollToTopTick++
    }
    val tabsDownFocus = if (hasFeed) firstCardFocus else null
    // Down from the header should land on the tab you're actually on, not whichever tab
    // happens to sit underneath the search icon.
    val headerDownFocus = if (state.subTitle == null) selectedTabFocus else null
    // Kept outside the collapsing band so the tab strip doesn't jump back to the start when the
    // header is shown again.
    val tabScrollState = rememberScrollState()
    // Keep focused tabs where they are when they're already fully visible. The default
    // bring-into-view spec centres them, which used to scroll Home off-screen just for pressing
    // Up on the first card.
    val tabDensity = contentDensity
    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val tabBringIntoViewSpec = remember(tabDensity, defaultBringIntoViewSpec) {
        val margin = with(tabDensity) { 8.dp.toPx() }
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = defaultBringIntoViewSpec.scrollAnimationSpec
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                if (containerSize <= 0f) return 0f
                val end = offset + abs(size)
                return when {
                    offset < margin -> offset - margin
                    end > containerSize - margin -> end - (containerSize - margin)
                    else -> 0f
                }
            }
        }
    }

    // The tabs you've left on in Settings. Read each time you come to the page, or close its settings panel.
    val appContext = androidx.compose.ui.platform.LocalContext.current
    // The centred logo needs room either side of it; on a narrower TV the account chip steps
    // aside while the search box is open instead of colliding with the title.
    val compactHeader = appContext.resources.configuration.screenWidthDp < 1100
    val tabs = remember(settingsOpen) { YouTubeSettings.visibleTabs(appContext) }
    var pinnedPlaylists by remember { mutableStateOf(YouTubeSettings.pinnedPlaylists(appContext)) }
    // Pinning or unpinning happens in the card menu; refresh the row when that closes.
    LaunchedEffect(cardMenu) {
        if (cardMenu == null) pinnedPlaylists = YouTubeSettings.pinnedPlaylists(appContext)
    }
    // The pinned playlists sit between the top bar and the cards, so Up and Down stop there on the way.
    val pinnedFocus = remember { FocusRequester() }
    val firstPinnedFocus = remember { FocusRequester() }
    val pinnedShown = pinnedPlaylists.isNotEmpty() && state.subTitle == null
    LaunchedEffect(tabs) {
        // A tab you've since turned off can't stay open.
        if (state.tab !in tabs) viewModel.selectTab(tabs.first())
    }
    LaunchedEffect(Unit) { accountViewModel.refresh() }
    // Signing in, adding or switching an account, and signing out (here or in the settings panel) load that account's feed.
    val accountInUse = if (account.signedIn) account.accounts.firstOrNull { it.selected }?.id ?: 0 else null
    LaunchedEffect(account.checked, accountInUse) {
        if (account.checked) viewModel.useAccount(accountInUse)
    }
    // A sign-in that YouTube's account list didn't answer keeps the token but not the name yet.
    var nameRefreshTried by remember { mutableStateOf(false) }
    LaunchedEffect(account.checked, account.signedIn, account.accountName) {
        if (account.checked && account.signedIn && account.accountName == null && !nameRefreshTried) {
            nameRefreshTried = true
            accountViewModel.refreshAccountInfo()
        }
    }
    // An error from a card action is useful for a moment, then it should get out of the way.
    LaunchedEffect(error) {
        if (error != null) {
            delay(6000)
            viewModel.clearError()
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val sidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val openNuvioSidebar = com.nuvio.tv.LocalOpenSidebar.current
    // Room for the side menu only while it is showing, plus a small edge margin. This keeps
    // the first poster clear of the rail without leaving black bands when the menu is hidden.
    val pageStartInset = com.nuvio.tv.LocalForkPageInset.current + YouTubeEdgeInset
    val pageEndInset = YouTubeEdgeInset

    // Leaving the search behind (another tab, a card, settings) should put the magnifier back,
    // not leave a text box sitting in the header of the next page.
    fun collapseSearch() {
        keyboard?.hide()
        suggestionsOpen = false
        searchEditing = false
        searchExpanded = false
        query = ""
    }

    // After the search box closes, the remote's highlight goes back to the magnifier.
    LaunchedEffect(collapseToSearchIcon) {
        if (collapseToSearchIcon) {
            runCatching { searchIconFocus.requestFocus() }
            collapseToSearchIcon = false
        }
    }

    // Back goes up from a channel, playlist or search before it leaves the page.
    // Like Home: the first Back takes the highlight to the first card of its row, the next one opens the menu.
    val rowBack = com.nuvio.tv.livetv.mui.rememberMuiRowBack()
    BackHandler(enabled = state.subTitle == null && !showAccounts && !suggestionsOpen && !sidebarExpanded) { if (!rowBack()) openNuvioSidebar() }
    BackHandler(enabled = state.subTitle != null) {
        viewModel.back()
        // Put focus back on the tab strip so Down can enter the restored feed. Without this,
        // focus stayed on the removed channel/playlist page and the remote seemed stuck.
        headerHidden = false
        focusHeaderAfterBack = true
    }
    BackHandler(enabled = showAccounts) { showAccounts = false }
    BackHandler(enabled = suggestionsOpen) { suggestionsOpen = false }
    BackHandler(
        enabled = headerHidden && state.subTitle == null && !showAccounts &&
            !suggestionsOpen && !sidebarExpanded
    ) {
        // Back to the row's first card brings the top bar back with it; already there, the top bar takes the highlight.
        val moved = rowBack()
        headerHidden = false
        headerHideSuppressedUntil = android.os.SystemClock.elapsedRealtime() + 700L
        if (!moved) focusHeaderAfterBack = true
    }

    LaunchedEffect(focusHeaderAfterBack, headerHidden) {
        if (focusHeaderAfterBack && !headerHidden) {
            // The header expands with an animation, so the selected tab may not be placed on
            // the first frame. Keep asking across a few frames until focus actually lands.
            repeat(8) {
                delay(30)
                if (runCatching { selectedTabFocus.requestFocus() }.isSuccess) {
                    focusHeaderAfterBack = false
                    return@LaunchedEffect
                }
            }
            focusHeaderAfterBack = false
        }
    }

    // The top bar sits where the other new-look pages put theirs (see the bar below); once it has slid away,
    // the cards keep a small gap from the top of the screen.
    val feedTopGap by androidx.compose.animation.core.animateDpAsState(if (headerHidden) 16.dp else 0.dp, label = "feedTopGap")
    CompositionLocalProvider(LocalDensity provides contentDensity) {
    Column(Modifier.fillMaxSize().padding(start = pageStartInset, end = pageEndInset, top = feedTopGap)) {
        // The header and tab strip share one collapsing band, so the cards get the full screen
        // height while browsing and the whole header comes back on one press.
        AnimatedVisibility(
            visible = !headerHidden,
            enter = expandVertically(tween(220)) + fadeIn(tween(160)),
            exit = shrinkVertically(tween(200)) + fadeOut(tween(120))
        ) {
            Column {
                // The same top bar as the other new-look pages (Calendar, Recordings, Downloads): the tabs as round
                // buttons on the left (the one you're on shows its name), then Search, the account, a plain round ⚙
                // and the clock on the right. Drawn at the new look's scale, so it matches those pages.
                NuTubeMuiScale {
                    val downToFeed = Modifier
                        .focusProperties {
                            if (pinnedShown) down = pinnedFocus else if (tabsDownFocus != null) down = tabsDownFocus
                        }
                        .onPreviewKeyEvent { event ->
                            if (!pinnedShown && tabsDownFocus != null && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                focusFeedFromTabs(); true
                            } else false
                        }
                    Row(
                        // Same height from the top as Live TV, On Demand, Recordings and Calendar (level with the
                        // navigation pill, or 27 from the top); it used to sit higher than those pages.
                        Modifier.muiTopBarInset(MuiChrome.reserveNavPill, 27.dp, MuiTopBarRowHeight)
                            .muiTopBarRow().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)
                    ) {
                        if (!searchExpanded) {
                          // The tabs (and a channel's name) get all the room up to Search. A separate spacer
                          // used to share that room with them, so the tabs stopped halfway and were cut off.
                          Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            // NuTube logo at the start of the bar (not focusable). The extra end room covers the
                            // tab row's shift to the left for its highlight ring.
                            Image(
                                painterResource(R.drawable.nutube_logo), contentDescription = "NuTube",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.height(36.dp).width(124.dp)
                            )
                            Spacer(Modifier.width(MuiTopBarGap + 8.dp + TabRingRoom))
                            // With every tab switched on the row can be wider than the TV, so it scrolls. The
                            // padding inside keeps the highlight ring of the first and last tab from being trimmed.
                            CompositionLocalProvider(LocalBringIntoViewSpec provides tabBringIntoViewSpec) {
                            Row(
                                Modifier.weight(1f, fill = false).offset(x = -TabRingRoom)
                                    .horizontalScroll(tabScrollState).padding(horizontal = TabRingRoom),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)
                            ) {
                                tabs.forEachIndexed { index, tab ->
                                    val current = state.tab == tab && state.subTitle == null
                                    val leftEdge = if (index == 0) Modifier.onPreviewKeyEvent { event ->
                                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                                            openNuvioSidebar(); true
                                        } else false
                                    } else Modifier
                                    MuiTopRound(
                                        tab.icon, stringResource(tab.titleRes),
                                        selected = current, showName = current,
                                        modifier = leftEdge.then(downToFeed),
                                        requester = if (state.tab == tab) selectedTabFocus else null,
                                    ) {
                                        query = ""
                                        collapseSearch()
                                        viewModel.selectTab(tab)
                                    }
                                }
                            }
                            }
                            // A channel or playlist you opened: its name, after the tabs.
                            state.subTitle?.let {
                                MuiText(it, size = 20, weight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).widthIn(max = 360.dp))
                            }
                          }
                        } else Spacer(Modifier.weight(1f))
                        if (!searchExpanded) {
                            MuiTopRound(
                                Icons.Default.Search, stringResource(R.string.nutube_search),
                                modifier = downToFeed, requester = searchIconFocus,
                            ) {
                                searchExpanded = true
                                // Open straight into typing: the field takes focus and the
                                // keyboard comes up without an extra OK press.
                                searchEditing = true
                            }
                        } else {
                            // The box is selected like any other item on the page (it's just something the arrows land on),
                            // and only starts taking text, with the keyboard, once OK is pressed on it.
                            var boxFocused by remember { mutableStateOf(false) }
                            var boxHadFocus by remember { mutableStateOf(false) }
                            var textPlaced by remember { mutableStateOf(false) }
                            // The field gets a focus-lost callback as it enters composition. Only
                            // leave typing mode after it has actually held focus and then lost it.
                            var hadTextFocus by remember { mutableStateOf(false) }
                            val textFocus = remember { FocusRequester() }
                            val clearFocus = remember { FocusRequester() }
                            LaunchedEffect(searchEditing, textPlaced) {
                                if (searchEditing && textPlaced) {
                                    // Focus restoration after the search icon disappears can land on the
                                    // account chip. Keep asking for the field across a few frames until
                                    // it actually owns focus.
                                    repeat(6) {
                                        delay(30)
                                        if (runCatching { textFocus.requestFocus() }.isSuccess) {
                                            keyboard?.show()
                                            return@LaunchedEffect
                                        }
                                    }
                                    keyboard?.show()
                                }
                            }
                            // Back out of the search: the keyboard goes, the suggestions close, and the
                            // magnifier takes its place again. The query is kept for the next time it opens.
                            BackHandler {
                                keyboard?.hide()
                                suggestionsOpen = false
                                searchEditing = false
                                searchExpanded = false
                                query = ""
                                collapseToSearchIcon = true
                            }
                            Box(
                                Modifier
                                    .width(280.dp)
                                    .focusRequester(searchIconFocus)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(CardBg)
                                    .border(2.dp, if (boxFocused || searchEditing) Mui.accent else Color.Transparent, RoundedCornerShape(24.dp))
                                    // Down from the box goes into the suggestions when they're showing.
                                    .focusProperties {
                                        if (query.isNotEmpty()) right = clearFocus
                                        if (suggestionsOpen && suggestions.isNotEmpty()) down = firstSuggestion
                                        else if (headerDownFocus != null) down = headerDownFocus
                                    }
                                    .onFocusChanged { focusState ->
                                        boxFocused = focusState.isFocused
                                        // Moving focus out to the page (not down into a visible
                                        // suggestion list) means the search is done: collapse it.
                                        if (boxHadFocus && !focusState.hasFocus &&
                                            !(suggestionsOpen && suggestions.isNotEmpty())
                                        ) {
                                            searchEditing = false
                                            searchExpanded = false
                                        }
                                        boxHadFocus = focusState.hasFocus
                                    }
                                    .clickable(
                                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                        indication = null
                                    ) { searchEditing = true }
                                    .padding(horizontal = 20.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    BasicTextField(
                                        value = query,
                                        onValueChange = {
                                            query = it
                                            viewModel.suggest(it)
                                        },
                                        singleLine = true,
                                        textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                                        cursorBrush = SolidColor(Color.White),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = {
                                            // Close the keyboard and move on to the results.
                                            keyboard?.hide()
                                            suggestionsOpen = false
                                            searchEditing = false
                                            focusManager.moveFocus(FocusDirection.Down)
                                            viewModel.search(query)
                                            query = ""
                                        }),
                                        modifier = Modifier
                                            .weight(1f)
                                            .onPlaced { textPlaced = true }
                                            .focusRequester(textFocus)
                                            // Only while typing: the arrows never land inside the text field by themselves.
                                            .focusProperties {
                                                canFocus = searchEditing
                                                if (suggestionsOpen && suggestions.isNotEmpty()) {
                                                    down = firstSuggestion
                                                } else if (headerDownFocus != null) {
                                                    down = headerDownFocus
                                                }
                                            }
                                            .onFocusChanged {
                                                if (it.isFocused) {
                                                    hadTextFocus = true
                                                    suggestionsOpen = true
                                                    viewModel.suggest(query)
                                                } else if (hadTextFocus && searchEditing) {
                                                    // Focus left the box (down into the suggestions, say): done typing.
                                                    hadTextFocus = false
                                                    searchEditing = false
                                                    // With no suggestion list to browse, the arrows have moved on to the
                                                    // page itself, so put the magnifier back instead of leaving the box open.
                                                    if (!(suggestionsOpen && suggestions.isNotEmpty())) {
                                                        searchExpanded = false
                                                    }
                                                }
                                            },
                                        decorationBox = { inner ->
                                            if (query.isEmpty()) Text(stringResource(R.string.nutube_search_hint), color = Color.Gray, fontSize = 18.sp)
                                            inner()
                                        }
                                    )
                                    if (query.isNotEmpty()) {
                                        var clearFocused by remember { mutableStateOf(false) }
                                        Box(
                                            Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (clearFocused) Color.White.copy(alpha = 0.16f)
                                                    else Color.Transparent
                                                )
                                                .focusRequester(clearFocus)
                                                .onFocusChanged { clearFocused = it.isFocused }
                                                .clickable {
                                                    query = ""
                                                    viewModel.suggest("")
                                                    if (searchEditing) {
                                                        runCatching { textFocus.requestFocus() }
                                                    } else {
                                                        runCatching { searchIconFocus.requestFocus() }
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = stringResource(R.string.nutube_clear_search),
                                                tint = if (clearFocused) Color.White else Color.Gray,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        val accountLabel = when {
                            account.signedIn -> account.accountName ?: stringResource(R.string.nutube_account)
                            !account.checked -> stringResource(R.string.nutube_account)
                            else -> stringResource(R.string.nutube_sign_in)
                        }
                        // Filled in the theme colour while signed in.
                        MuiTopRound(
                            Icons.Default.AccountCircle, accountLabel,
                            selected = account.signedIn, modifier = downToFeed,
                        ) {
                            if (account.signedIn) showAccounts = !showAccounts
                            else accountViewModel.startSignIn()
                        }
                        MuiTopRound(Icons.Default.Settings, stringResource(R.string.nutube_settings_title), modifier = downToFeed) {
                            collapseSearch()
                            onOpenSettings()
                        }
                        if (YouTubeSettings.showClock(appContext)) MuiTopClock(Modifier.padding(start = MuiTopBarClockGap - MuiTopBarGap))
                    }
                    // Room under the bar, so the first row's title isn't pressed up against the tabs.
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

        // Playlists pinned from their card menu, so they're one press away from the top of the page.
        if (pinnedShown) {
            LazyRow(
                Modifier.padding(bottom = 10.dp).focusRequester(pinnedFocus).muiRememberFocus(firstPinnedFocus),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Text(stringResource(R.string.nutube_pinned), color = Color.Gray, fontSize = 14.sp)
                }
                itemsIndexed(pinnedPlaylists) { index, (id, title) ->
                    TabChip(
                        title,
                        selected = false,
                        focusRequester = if (index == 0) firstPinnedFocus else null,
                        upFocusRequester = if (!headerHidden) selectedTabFocus else null,
                        downFocusRequester = tabsDownFocus,
                        onDownKey = focusFeedFromTabs
                    ) {
                        query = ""
                        collapseSearch()
                        viewModel.openPlaylistById(id, title)
                    }
                }
            }
        }

        // Search results get YouTube's filter chips (All, Videos, Shorts, Channels, Live). Picking one swaps the results in
        // place; Down goes to the first result, Up to the top bar.
        state.search?.let { search ->
            NuTubeMuiScale {
                LazyRow(
                    Modifier.padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(YtSearchFilter.entries.toList()) { filter ->
                        com.nuvio.tv.livetv.mui.MuiPill(
                            stringResource(filter.labelRes),
                            selected = search.filter == filter,
                            height = 40.dp,
                            modifier = Modifier.onPreviewKeyEvent { event ->
                                if (hasFeed && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                    focusFeedFromTabs(); true
                                } else false
                            },
                            onClick = { viewModel.setSearchFilter(filter) }
                        )
                    }
                }
            }
        }

        error?.let {
            Text(it, color = YtRed, modifier = Modifier.padding(bottom = 8.dp).clickable { viewModel.clearError() })
        }

        // A failed sign-in used to be silent: the code screen closed and nothing said why.
        account.error?.let {
            Text(it, color = YtRed, modifier = Modifier.padding(bottom = 8.dp))
        }

        if (suggestionsOpen && suggestions.isNotEmpty()) {
            SuggestionList(
                modifier = Modifier.weight(1f, fill = false),
                items = suggestions,
                recent = query.isBlank(),
                first = firstSuggestion,
                onPick = { text ->
                    query = text
                    suggestionsOpen = false
                    keyboard?.hide()
                    viewModel.search(text)
                },
                onClearHistory = {
                    viewModel.clearSearchHistory()
                    suggestionsOpen = false
                }
            )
        } else Content(
            state = state,
            account = account,
            viewModel = viewModel,
            pageStartInset = pageStartInset,
            pageEndInset = pageEndInset,
            onPlay = { playable ->
                collapseSearch()
                onPlay(playable)
            },
            onSignIn = { accountViewModel.startSignIn() },
            onCancelSignIn = { accountViewModel.cancelSignIn() },
            showAccounts = showAccounts,
            onSelectAccount = { id ->
                showAccounts = false
                accountViewModel.selectAccount(id)
            },
            onAddAccount = {
                showAccounts = false
                accountViewModel.startSignIn()
            },
            onShare = accountViewModel::setShared,
            onSignOut = {
                showAccounts = false
                accountViewModel.signOut()
            },
            // Up from the first row should land on the tab that's actually selected, not
            // whichever tab happens to sit under the card by geometry. A channel or playlist
            // has no selected tab, so there is nothing to point at then. Pinned playlists come first.
            tabsFocus = if (pinnedShown) pinnedFocus else if (!headerHidden && state.subTitle == null) selectedTabFocus else null,
            firstCardFocus = firstCardFocus,
            feedScrollToTopTick = feedScrollToTopTick,
            // The top bar stays put while scrolling, like the other new-look pages.
            onScrollPosition = { _, _ -> }
        )
    }
    }

    // Download from a card's menu (hold OK): the same side menu as the player's Download button.
    var downloadTarget by remember { mutableStateOf<YtDownloadTarget?>(null) }
    downloadTarget?.let { target ->
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { downloadTarget = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            NuTubeDownloadSheet(target, viewModel) { downloadTarget = null }
        }
    }
    cardMenu?.let { open ->
        YouTubeItemMenuDialog(
            menu = open,
            onClose = { viewModel.closeMenu() },
            onDownload = {
                open.item.videoId?.let { id ->
                    downloadTarget = YtDownloadTarget(
                        videoId = id, title = open.item.title, channel = open.item.author,
                        channelId = open.item.channelId, thumbnail = open.item.thumbnail,
                        durationSec = badgeSeconds(open.item.badge),
                    )
                }
                viewModel.closeMenu()
            },
            onOpenChannel = {
                open.item.channelId?.let { id ->
                    viewModel.openChannel(id, open.item.author?.takeIf { it.isNotBlank() } ?: open.item.title)
                }
                viewModel.closeMenu()
            },
            onOpenItem = {
                viewModel.open(open.item)
                viewModel.closeMenu()
            },
            onToggleSubscribe = { viewModel.menuToggleSubscribe() },
            onTogglePlaylist = { viewModel.menuTogglePlaylist(it) },
            onNewPlaylist = { viewModel.menuCreatePlaylist(it) },
            onTogglePinned = { viewModel.menuTogglePinned() },
            onDeletePlaylist = { viewModel.menuDeletePlaylist() },
            onNotInterested = { viewModel.menuNotInterested() },
            onBlockChannel = { viewModel.menuBlockChannel() }
        )
    }

    if (showDebugReport) {
        LoadReportDialog(onDismiss = { showDebugReport = false })
    }
}

@Composable
private fun Content(
    state: YtUiState,
    account: YouTubeAccountState,
    viewModel: YouTubeViewModel,
    onPlay: (YtPlayable) -> Unit,
    onSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    showAccounts: Boolean,
    onSelectAccount: (Int) -> Unit,
    onAddAccount: () -> Unit,
    onShare: (Boolean) -> Unit,
    onSignOut: () -> Unit,
    pageStartInset: androidx.compose.ui.unit.Dp,
    pageEndInset: androidx.compose.ui.unit.Dp,
    tabsFocus: FocusRequester? = null,
    firstCardFocus: FocusRequester? = null,
    feedScrollToTopTick: Int = 0,
    onScrollPosition: (Int, Int) -> Unit = { _, _ -> }
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Grids follow the "Posters per row" setting; rows are 16:9 and get their own width so
    // about four cards fit on a 1080p TV, with the next one peeking in at the edge.
    val columnCount = YouTubeSettings.posterColumns(context)
    // Width in the page's own density, so a row fills the space between the two insets.
    val screenWidthDp = context.resources.configuration.screenWidthDp / YouTubeContentScale
    // The same "Posters per row" choice drives horizontal feed rows and grids. It used to
    // affect only grids, so changing it from 5 to 3 or 4 left the Home rows looking identical.
    val rowCardWidth = run {
        val gapDp = 16f * (columnCount - 1).coerceAtLeast(0)
        ((screenWidthDp - (pageStartInset + pageEndInset).value - gapDp) / columnCount.toFloat())
            .coerceIn(150f, 340f)
            .dp
    }
    var needsInitialFocus by remember { mutableStateOf(true) }
    // The row whose cards last held focus. Re-running the vertical animate-scroll for every
    // horizontal focus move made the whole feed bounce while browsing a row.
    var lastFocusedRow by remember(state.tab, state.subTitle) { mutableStateOf(-1) }
    val canRequestInitialFocus = needsInitialFocus && !com.nuvio.tv.LocalSidebarExpanded.current
    val restoreId = viewModel.lastPlayedVideoId
    val firstRowWithVideo = state.rows.indexOfFirst { row -> row.items.any { it.kind == YtKind.VIDEO } }
    val restoredRow = state.rows.indexOfFirst { row -> row.items.any { it.kind == YtKind.VIDEO && it.videoId == restoreId } }
    val targetRow = if (restoredRow >= 0) restoredRow else firstRowWithVideo
    val targetRowVideo = state.rows.getOrNull(targetRow)?.items?.let { items ->
        items.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == restoreId }.takeIf { it >= 0 }
            ?: items.indexOfFirst { it.kind == YtKind.VIDEO }
    } ?: -1
    val restoredGridIndex = state.grid.indexOfFirst { it.kind == YtKind.VIDEO && it.videoId == restoreId }
    val targetGridIndex = if (restoredGridIndex >= 0) restoredGridIndex else state.grid.indexOfFirst { it.kind == YtKind.VIDEO }
    // Down from the tabs always goes to the first row on the page, even when that row is not
    // made of videos (Gaming's "Top live games", for example). Use its first video if it has
    // one, otherwise its first card.
    val firstRowIndex = state.rows.indexOfFirst { it.items.isNotEmpty() }.takeIf { it >= 0 } ?: 0
    val firstRowCardIndex = state.rows.getOrNull(firstRowIndex)?.items?.let { items ->
        items.indexOfFirst { it.kind == YtKind.VIDEO }.takeIf { it >= 0 } ?: 0
    } ?: -1
    val firstGridCardIndex = state.grid.indexOfFirst { it.kind == YtKind.VIDEO }.takeIf { it >= 0 }
        ?: if (state.grid.isNotEmpty()) 0 else -1
    when {
        account.code != null -> SignInPanel(account, onCancelSignIn)

        showAccounts -> AccountsPanel(account, onSelectAccount, onAddAccount, onShare, onSignOut)

        state.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Mui.accent) }

        state.error == null && !account.checked && !state.signedIn && state.subTitle == null && (state.tab.needsSignIn || state.tab == YtTab.HOME) ->
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Mui.accent) }

        state.tab.needsSignIn && !state.signedIn && state.subTitle == null -> Message(
            stringResource(R.string.nutube_sign_in_to_see, stringResource(state.tab.titleRes)),
            account.error ?: stringResource(R.string.nutube_code_hint, account.url),
            stringResource(R.string.nutube_sign_in),
            upFocusRequester = tabsFocus,
            onAction = onSignIn
        )

        state.error != null && state.isEmpty -> Message(
            state.error,
            stringResource(R.string.nutube_check_connection),
            stringResource(R.string.nutube_try_again),
            upFocusRequester = tabsFocus
        ) {
            // Take the remote back to the content once it loads, rather than leaving it on the
            // header after the button disappears.
            needsInitialFocus = true
            viewModel.retry()
        }

        state.isEmpty && !state.signedIn && state.tab == YtTab.HOME && state.subTitle == null -> Message(
            stringResource(R.string.nutube_home_picked),
            stringResource(R.string.nutube_home_picked_sub),
            stringResource(R.string.nutube_sign_in),
            upFocusRequester = tabsFocus,
            onAction = onSignIn
        )

        state.isEmpty -> Message(
            stringResource(R.string.nutube_nothing_here),
            stringResource(R.string.nutube_nothing_here_sub),
            stringResource(R.string.nutube_try_again),
            upFocusRequester = tabsFocus
        ) {
            needsInitialFocus = true
            viewModel.retry()
        }

        state.rows.isNotEmpty() -> {
          val rowsState = rememberLazyListState()
          val rowsScope = rememberCoroutineScope()
          LaunchedEffect(state.subTitle) {
              if (state.subTitle != null && state.rows.isNotEmpty()) rowsState.scrollToItem(0)
          }
          LaunchedEffect(needsInitialFocus, targetRow) {
              if (needsInitialFocus && targetRow >= 0) rowsState.scrollToItem(targetRow)
          }
          LaunchedEffect(feedScrollToTopTick) {
              if (feedScrollToTopTick > 0) {
                  rowsState.scrollToItem(0)
                  firstCardFocus?.requestFocusSoon()
              }
          }
          LaunchedEffect(rowsState) {
              snapshotFlow {
                  rowsState.firstVisibleItemIndex to rowsState.firstVisibleItemScrollOffset
              }.collect { (index, offset) -> onScrollPosition(index, offset) }
          }
          BoxWithConstraints(Modifier.fillMaxSize()) {
          // Cards are sized so two rows fit at the default Interface size: the row name, the
          // gap and the card's text lines take ROW_CHROME_DP, the rest of the row's share of the page is
          // the 16:9 picture. A bigger Interface size makes everything bigger, so fewer rows fit (and more
          // with a smaller size), as on the other pages. "Posters per row" can still make the cards
          // bigger (3 or 4 across), but never small enough for more rows to fit.
          val defaultSizeHeight = maxHeight.value * ModernPrefs.sizeFactor
          val fitCardWidth = (((defaultSizeHeight / ROWS_PER_SCREEN) - ROW_CHROME_DP) * 16f / 9f).coerceAtLeast(150f).dp
          val cardWidth = maxOf(rowCardWidth, fitCardWidth)
          LazyColumn(
              Modifier.fillMaxSize(),
              state = rowsState,
              contentPadding = PaddingValues(bottom = 24.dp),
              verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)
          ) {
            itemsIndexed(state.rows) { rowIndex, row ->
                val rowState = rememberLazyListState()
                LaunchedEffect(needsInitialFocus, targetRow, targetRowVideo) {
                    if (needsInitialFocus && rowIndex == targetRow && targetRowVideo >= 0) rowState.scrollToItem(targetRowVideo)
                }
                // YouTube's Home sends some rows with only a handful of cards, which left a gap at the end
                // until you moved along the row. Fill a short row as soon as it's on screen.
                LaunchedEffect(row.items.size, row.canLoadMore, row.moreFailed) {
                    if (!row.moreFailed && row.canLoadMore && row.items.size < ROW_FILL_ITEMS) viewModel.loadMoreRow(rowIndex)
                }
                // Down from the top bar: the first row goes back to the card it lands on.
                LaunchedEffect(feedScrollToTopTick) {
                    if (feedScrollToTopTick > 0 && rowIndex == firstRowIndex && firstRowCardIndex >= 0) rowState.scrollToItem(firstRowCardIndex)
                }
                Column {
                    if (row.title.isNotBlank()) {
                        Text(
                            row.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        NuTubeCardRow(rowState, row.items.size) { i, modifier ->
                            val v = row.items[i]
                            ItemCard(
                                v, viewModel, modifier.width(cardWidth),
                                requestInitialFocus = canRequestInitialFocus && rowIndex == targetRow && i == targetRowVideo,
                                upFocusRequester = if (rowIndex == 0) tabsFocus else null,
                                externalFocusRequester = if (rowIndex == firstRowIndex && i == firstRowCardIndex) firstCardFocus else null,
                                onInitialFocus = { needsInitialFocus = false },
                                onFocused = {
                                    viewModel.prefetch(v)
                                    // Bring the row to the top only when focus enters it.
                                    if (lastFocusedRow != rowIndex) {
                                        lastFocusedRow = rowIndex
                                        rowsScope.launch { rowsState.animateScrollToItem(rowIndex) }
                                    }
                                    if (row.canLoadMore && !row.moreFailed && i >= row.items.size - 6) viewModel.loadMoreRow(rowIndex)
                                },
                                onLongClick = { viewModel.openMenu(v) },
                            ) { viewModel.activate(v, row.items, onPlay) }
                        }
                        RowScrollCues(rowState)
                    }
                    if (row.moreFailed) Text(stringResource(R.string.action_retry), color = Mui.accent,
                        modifier = Modifier.clickable { viewModel.loadMoreRow(rowIndex) }.padding(8.dp))
                }
            }
          }
          }
        }

        state.tab == YtTab.SUBSCRIPTIONS && state.subTitle == null && state.subs != null ->
            SubscriptionsSplit(state, viewModel, onPlay, canRequestInitialFocus, firstCardFocus, feedScrollToTopTick) { needsInitialFocus = false }

        else -> {
            val gridState = rememberLazyGridState()
            LaunchedEffect(state.subTitle) {
                if (state.subTitle != null && state.grid.isNotEmpty()) gridState.scrollToItem(0)
            }
            LaunchedEffect(needsInitialFocus, targetGridIndex) {
                if (needsInitialFocus && targetGridIndex >= 0) gridState.scrollToItem(targetGridIndex)
            }
            LaunchedEffect(feedScrollToTopTick) {
                if (feedScrollToTopTick > 0) {
                    gridState.scrollToItem(0)
                    firstCardFocus?.requestFocusSoon()
                }
            }
            // Keep loading as you near the end, like an endless feed.
            LaunchedEffect(gridState, state.canLoadMore, state.moreFailed) {
                gridState.nearEnd(8).collect { nearEnd -> if (nearEnd && !state.moreFailed) viewModel.loadMore() }
            }
            LaunchedEffect(gridState) {
                snapshotFlow {
                    gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                }.collect { (index, offset) -> onScrollPosition(index, offset) }
            }
            // Shorts now use the same 16:9 card shape as regular videos, so the same column count.
            val gridColumnCount = columnCount
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(gridColumnCount),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                gridItemsIndexed(state.grid) { index, v ->
                    ItemCard(v, viewModel, Modifier, requestInitialFocus = canRequestInitialFocus && index == targetGridIndex, upFocusRequester = if (index < gridColumnCount) tabsFocus else null, externalFocusRequester = if (index == firstGridCardIndex) firstCardFocus else null, onInitialFocus = { needsInitialFocus = false }, onFocused = { viewModel.prefetch(v) }, onLongClick = { viewModel.openMenu(v) }) { viewModel.activate(v, state.grid, onPlay) }
                }
                if (state.moreFailed) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(stringResource(R.string.action_retry), color = Mui.accent,
                        modifier = Modifier.clickable { viewModel.loadMore() }.padding(12.dp))
                }
            }
        }
    }
}

/**
 * Whether one of the last [margin] items is showing. Said again whenever the list gets longer: when your filters hide
 * most of a page, the end can still be on screen after more has loaded.
 */
private fun LazyGridState.nearEnd(margin: Int): Flow<Boolean> = snapshotFlow {
    val info = layoutInfo
    info.totalItemsCount to ((info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - margin)
}.map { it.second }

// A row sliding into view can otherwise land on the partly visible card at its far edge.
// Remember only an index so scrolling a row off screen need not keep its cards alive.
@Composable
internal fun NuTubeCardRow(
    state: LazyListState,
    count: Int,
    card: @Composable (Int, Modifier) -> Unit,
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val entry = remember { FocusRequester() }
    com.nuvio.tv.livetv.mui.MuiRowScroll(0.dp) {
        LazyRow(
            modifier = Modifier.muiBackRow().focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) {
                        if (state.layoutInfo.visibleItemsInfo.any { it.index == selected }) {
                            entry.requestFocus(FocusDirection.Enter)
                        }
                    }
                }
            },
            state = state,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(count) { index ->
                val target = if (index == selected) Modifier.focusRequester(entry) else Modifier
                card(index, target.onFocusChanged { if (it.isFocused) selected = index })
            }
        }
    }
}

/** The Subscriptions channel list's "All" line (YouTube's newest-from-everyone page). */
private const val SUBS_ALL = "all"

/** One line of the Subscriptions channel list: "All" ([channel] null) or a channel. */
private class SubsEntry(val key: String, val channel: YtItem?)

private fun YtItem.channelKey(): String = previewKey()

/**
 * Subscriptions, laid out like YouTube's: your channels down the left (All, the channels YouTube lists first, then
 * A–Z), and beside them what's picked. All shows "Most relevant", the Shorts from your channels and then everything
 * newest first; a channel shows its videos with its Shorts after the first row. The list shrinks to the channel
 * pictures while the highlight is in the videos, so they get the width, and comes back with Left or Back.
 */
@Composable
private fun SubscriptionsSplit(
    state: YtUiState,
    viewModel: YouTubeViewModel,
    onPlay: (YtPlayable) -> Unit,
    needsInitialFocus: Boolean,
    firstFocus: FocusRequester? = null,
    scrollToTopTick: Int = 0,
    onInitialFocus: () -> Unit
) {
    val subs = state.subs ?: YtSubsPage()
    val preview by viewModel.preview.collectAsState()
    val entries = remember(subs.topChannels, subs.channels) {
        buildList {
            add(SubsEntry(SUBS_ALL, null))
            subs.topChannels.forEach { add(SubsEntry("t:" + it.channelKey(), it)) }
            subs.channels.forEach { add(SubsEntry("a:" + it.channelKey(), it)) }
        }
    }
    val azStart = 1 + subs.topChannels.size
    // Kept by the view model, since this page goes away while a video plays.
    var pickedKey by remember { mutableStateOf(viewModel.subscriptionsPick ?: SUBS_ALL) }
    val pickedIndex = entries.indexOfFirst { it.key == pickedKey }.takeIf { it >= 0 } ?: 0
    val picked = entries[pickedIndex]
    val pickedChannel = picked.channel
    // The highlight is somewhere in the videos: the list shrinks to its pictures.
    var inRows by remember { mutableStateOf(false) }
    val listWidth by androidx.compose.animation.core.animateDpAsState(
        if (inRows) 64.dp else 300.dp, tween(220), label = "subsList"
    )
    val pickedFocus = remember { FocusRequester() }
    val rowsEntry = remember { FocusRequester() }
    var focusRowsWhenReady by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun pick(entry: SubsEntry) {
        pickedKey = entry.key
        viewModel.subscriptionsPick = entry.key
        entry.channel?.let { viewModel.previewChannel(it) }
        focusRowsWhenReady = true
    }
    suspend fun focusPicked() {
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == pickedIndex }) listState.scrollToItem(pickedIndex)
        pickedFocus.requestFocusSoon()
    }
    // A channel picked before (this page was rebuilt): show its videos again.
    LaunchedEffect(pickedKey) {
        pickedChannel?.let { if (viewModel.preview.value.key != it.previewKey()) viewModel.previewChannel(it) }
    }
    val restoreId = viewModel.lastPlayedVideoId
    val shown = if (pickedChannel == null) subs.relevant + subs.shorts + state.grid
        else if (preview.key == pickedChannel.previewKey()) preview.items else emptyList()
    val returningToVideo = needsInitialFocus && restoreId != null && shown.any { it.videoId == restoreId }
    // Opening the page: the highlight starts on the picked line (All the first time), unless you're coming back
    // from one of the videos, which takes it itself.
    LaunchedEffect(entries.size > 1 || shown.isNotEmpty()) {
        if (needsInitialFocus && !returningToVideo) {
            focusPicked()
            onInitialFocus()
        }
    }
    // Down from the top bar: onto the picked line.
    var handledTick by remember { mutableIntStateOf(scrollToTopTick) }
    LaunchedEffect(scrollToTopTick) {
        if (scrollToTopTick > handledTick) {
            handledTick = scrollToTopTick
            focusPicked()
        }
    }
    // OK on a line: once its videos are there, the highlight moves onto the first one.
    val rightReady = pickedChannel == null || (preview.title == pickedChannel.title && preview.items.isNotEmpty())
    LaunchedEffect(focusRowsWhenReady, rightReady, pickedKey) {
        if (focusRowsWhenReady && rightReady) {
            focusRowsWhenReady = false
            rowsEntry.requestFocusSoon()
        }
    }
    // Back from the videos brings the list back, onto the picked line.
    BackHandler(enabled = inRows) { scope.launch { focusPicked() } }

    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.width(listWidth).fillMaxHeight().focusProperties {
                // Coming into the list from the videos (Left) or the top bar lands on the picked line.
                onEnter = {
                    if (listState.layoutInfo.visibleItemsInfo.any { it.index == pickedIndex }) {
                        pickedFocus.requestFocus(FocusDirection.Enter)
                    }
                }
            },
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(bottom = 36.dp)
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, entry ->
                Column {
                    if (i == azStart && subs.channels.isNotEmpty()) SubsListHeading(collapsed = inRows)
                    val isPicked = entry.key == pickedKey ||
                        (entry.channel != null && pickedChannel != null && entry.channel.channelKey() == pickedChannel.channelKey())
                    SubsChannelLine(
                        entry = entry,
                        picked = isPicked,
                        collapsed = inRows,
                        modifier = Modifier
                            .then(if (i == pickedIndex) Modifier.focusRequester(pickedFocus) else Modifier)
                            .then(if (i == pickedIndex && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier),
                        onPick = { pick(entry) },
                        onHold = { entry.channel?.let(viewModel::openMenu) }
                    )
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().onFocusChanged { inRows = it.hasFocus }) {
            val context = LocalContext.current
            val gap = 14.dp
            val cols = (YouTubeSettings.posterColumns(context) - if (inRows) 0 else 1).coerceAtLeast(2)
            val cardWidth = (maxWidth - gap * (cols - 1)) / cols
            if (pickedChannel == null) {
                SubsAllFeed(state, subs, viewModel, onPlay, cols, cardWidth, gap, rowsEntry, restoreId.takeIf { returningToVideo }, onInitialFocus)
            } else {
                SubsChannelFeed(pickedChannel, preview, viewModel, onPlay, cols, cardWidth, gap, rowsEntry, restoreId.takeIf { returningToVideo }, onInitialFocus)
            }
        }
    }
}

/** The "A–Z" heading above every channel in the list (a short line while the list is shrunk). */
@Composable
private fun SubsListHeading(collapsed: Boolean) {
    if (collapsed) {
        Box(Modifier.padding(vertical = 8.dp).width(28.dp).height(1.dp).background(Mui.Line))
    } else {
        Text(
            stringResource(R.string.nutube_subs_az),
            color = Mui.Dim,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)
        )
    }
}

/** One line of the channel list: All or a channel. OK picks it; holding OK opens a channel's menu. */
@Composable
private fun SubsChannelLine(
    entry: SubsEntry,
    picked: Boolean,
    collapsed: Boolean,
    modifier: Modifier,
    onPick: () -> Unit,
    onHold: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    var held by remember(entry.key) { mutableStateOf(false) }
    var longFired by remember(entry.key) { mutableStateOf(false) }
    LaunchedEffect(held, longFired) {
        if (held && !longFired && entry.channel != null) {
            delay(550)
            if (held && !longFired) {
                longFired = true
                onHold()
            }
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .then(if (collapsed) Modifier.width(52.dp) else Modifier.fillMaxWidth())
            .height(if (entry.channel == null) 52.dp else 48.dp)
            .clip(shape)
            .background(if (focused) Mui.Focus else if (picked) Mui.Raised else Color.Transparent)
            .border(3.dp, if (focused) Mui.accent else Color.Transparent, shape)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) {
                    held = false
                    longFired = false
                }
            }
            .onPreviewKeyEvent { e ->
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!isOk) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> if (e.nativeKeyEvent.repeatCount == 0) {
                        held = true
                        longFired = false
                    }
                    KeyEventType.KeyUp -> {
                        if (held && !longFired) onPick()
                        held = false
                        longFired = false
                    }
                }
                true
            }
            .clickable(interactionSource = null, indication = null) { onPick() }
            .padding(horizontal = if (collapsed) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (collapsed) Arrangement.Center else Arrangement.Start
    ) {
        val channel = entry.channel
        Box {
            if (channel == null) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Mui.Raised), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GridView, contentDescription = null, tint = Mui.Text, modifier = Modifier.size(20.dp))
                }
            } else {
                AsyncImage(
                    model = channel.thumbnail,
                    contentDescription = if (collapsed) channel.title else null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(36.dp).clip(CircleShape)
                )
            }
            // New videos since you last looked (YouTube's dot); on the picture while the list is shrunk.
            if (collapsed && channel?.hasNew == true) {
                Box(Modifier.align(Alignment.TopEnd).size(10.dp).clip(CircleShape).background(Mui.Bg).padding(2.dp).clip(CircleShape).background(Mui.accent))
            }
        }
        if (!collapsed) {
            Text(
                channel?.title ?: stringResource(R.string.nutube_subs_all),
                color = Mui.Text,
                fontSize = if (channel == null) 16.sp else 15.sp,
                fontWeight = if (channel == null) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 12.dp)
            )
            if (channel?.hasNew == true) {
                Box(Modifier.padding(start = 8.dp).size(8.dp).clip(CircleShape).background(Mui.accent))
            }
        }
    }
}

/** A section heading in the Subscriptions videos (Most relevant, Shorts, Latest). */
@Composable
private fun SubsHeading(text: String, icon: ImageVector? = null) {
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Mui.Text, modifier = Modifier.size(20.dp).padding(end = 6.dp))
        Text(text, color = Mui.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

/** A row of cards across the Subscriptions videos (Most relevant, Shorts). */
@Composable
private fun SubsCardRow(
    items: List<YtItem>,
    viewModel: YouTubeViewModel,
    onPlay: (YtPlayable) -> Unit,
    cardWidth: androidx.compose.ui.unit.Dp,
    tall: Boolean,
    entry: FocusRequester?,
    restoreId: String?,
    onInitialFocus: () -> Unit
) {
    val start = restoreId?.let { id -> items.indexOfFirst { it.videoId == id } }?.takeIf { it >= 0 } ?: 0
    val rowState = rememberLazyListState(initialFirstVisibleItemIndex = start)
    NuTubeCardRow(rowState, items.size) { i, modifier ->
        val v = items[i]
        ItemCard(
            v, viewModel, modifier.width(cardWidth),
            requestInitialFocus = restoreId != null && v.videoId == restoreId,
            externalFocusRequester = if (i == 0) entry else null,
            onInitialFocus = onInitialFocus,
            onFocused = { viewModel.prefetch(v) },
            onLongClick = { viewModel.openMenu(v) },
            tall = tall
        ) { viewModel.activate(v, items, onPlay) }
    }
}

/** All: YouTube's "Most relevant" row, the Shorts from your channels, then everything newest first. */
@Composable
private fun SubsAllFeed(
    state: YtUiState,
    subs: YtSubsPage,
    viewModel: YouTubeViewModel,
    onPlay: (YtPlayable) -> Unit,
    cols: Int,
    cardWidth: androidx.compose.ui.unit.Dp,
    gap: androidx.compose.ui.unit.Dp,
    entry: FocusRequester,
    restoreId: String?,
    onInitialFocus: () -> Unit
) {
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, state.canLoadMore, state.moreFailed) {
        gridState.nearEnd(8).collect { nearEnd -> if (nearEnd && !state.moreFailed) viewModel.loadMore() }
    }
    val restoredGrid = restoreId?.let { id -> state.grid.indexOfFirst { it.videoId == id } } ?: -1
    val headerCount = (if (subs.relevant.isNotEmpty()) 2 else 0) + (if (subs.shorts.isNotEmpty()) 2 else 0) + 1
    LaunchedEffect(restoredGrid) { if (restoredGrid >= 0) gridState.scrollToItem(headerCount + restoredGrid) }
    val shortsWidth = cardWidth * 0.56f
    val gridEntry = subs.relevant.isEmpty() && subs.shorts.isEmpty()
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(cols),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 36.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope) -> GridItemSpan = { GridItemSpan(it.maxLineSpan) }
        if (subs.relevant.isNotEmpty()) {
            item(key = "h-relevant", span = full) {
                SubsHeading(subs.relevantTitle ?: stringResource(R.string.nutube_subs_most_relevant))
            }
            item(key = "relevant", span = full) {
                SubsCardRow(subs.relevant, viewModel, onPlay, cardWidth, tall = false, entry = entry, restoreId = restoreId, onInitialFocus = onInitialFocus)
            }
        }
        if (subs.shorts.isNotEmpty()) {
            item(key = "h-shorts", span = full) { SubsHeading(stringResource(R.string.nutube_tab_shorts), Icons.Default.Smartphone) }
            item(key = "shorts", span = full) {
                SubsCardRow(subs.shorts, viewModel, onPlay, shortsWidth, tall = true,
                    entry = if (subs.relevant.isEmpty()) entry else null, restoreId = restoreId, onInitialFocus = onInitialFocus)
            }
        }
        if (state.grid.isNotEmpty()) {
            item(key = "h-latest", span = full) { SubsHeading(stringResource(R.string.nutube_subs_latest)) }
            gridItemsIndexed(state.grid, key = { i, v -> "l:" + (v.videoId ?: i.toString()) }) { index, v ->
                ItemCard(
                    v, viewModel, Modifier,
                    requestInitialFocus = restoreId != null && v.videoId == restoreId,
                    externalFocusRequester = if (gridEntry && index == 0) entry else null,
                    onInitialFocus = onInitialFocus,
                    onFocused = { viewModel.prefetch(v) },
                    onLongClick = { viewModel.openMenu(v) }
                ) { viewModel.activate(v, state.grid, onPlay) }
            }
        }
        if (state.moreFailed) item(key = "retry-more", span = full) {
            Text(stringResource(R.string.action_retry), color = Mui.accent, modifier = Modifier.clickable { viewModel.loadMore() }.padding(12.dp))
        }
    }
}

/** A channel: its name and Subscribe, then its videos with its Shorts after the first row. */
@Composable
private fun SubsChannelFeed(
    channel: YtItem,
    preview: YouTubeViewModel.ChannelPreview,
    viewModel: YouTubeViewModel,
    onPlay: (YtPlayable) -> Unit,
    cols: Int,
    cardWidth: androidx.compose.ui.unit.Dp,
    gap: androidx.compose.ui.unit.Dp,
    entry: FocusRequester,
    restoreId: String?,
    onInitialFocus: () -> Unit
) {
    val items = if (preview.key == channel.previewKey()) preview.items else emptyList()
    val videos = remember(items) { items.filterNot { it.isShorts } }
    val shorts = remember(items) { items.filter { it.isShorts } }
    val gridState = rememberLazyGridState()
    LaunchedEffect(channel.channelKey()) {
        // Back from one of these videos: start where it is, so it can take the highlight.
        gridState.scrollToItem(restoreId?.let { subsChannelFeedIndex(it, videos, shorts, cols) } ?: 0)
    }
    LaunchedEffect(gridState, preview.canLoadMore, preview.key, preview.moreFailed) {
        gridState.nearEnd(6).collect { nearEnd -> if (nearEnd && !preview.moreFailed) viewModel.previewMore() }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.muiWideRow().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = channel.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(48.dp).clip(CircleShape)
            )
            Text(
                channel.title, color = Mui.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp, end = 14.dp).weight(1f, fill = false)
            )
            channel.channelId?.let { id -> SubsSubscribeButton(id, viewModel) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(cols),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope) -> GridItemSpan = { GridItemSpan(it.maxLineSpan) }
                if (videos.isNotEmpty()) item(key = "h-videos", span = full) { SubsHeading(stringResource(R.string.nutube_subs_latest_videos)) }
                fun videoCard(scope: androidx.compose.foundation.lazy.grid.LazyGridScope, from: Int, to: Int) {
                    for (index in from until to) {
                        val v = videos[index]
                        scope.item(key = "v:" + (v.videoId ?: index.toString())) {
                            ItemCard(
                                v, viewModel, Modifier,
                                requestInitialFocus = restoreId != null && v.videoId == restoreId,
                                externalFocusRequester = if (index == 0) entry else null,
                                onInitialFocus = onInitialFocus,
                                onFocused = { viewModel.prefetch(v) },
                                onLongClick = { viewModel.openMenu(v) }
                            ) { viewModel.activate(v, videos, onPlay) }
                        }
                    }
                }
                val firstRow = minOf(cols, videos.size)
                videoCard(this, 0, firstRow)
                if (shorts.isNotEmpty()) {
                    item(key = "h-shorts", span = full) { SubsHeading(stringResource(R.string.nutube_tab_shorts), Icons.Default.Smartphone) }
                    item(key = "shorts", span = full) {
                        SubsCardRow(shorts, viewModel, onPlay, cardWidth * 0.56f, tall = true,
                            entry = if (videos.isEmpty()) entry else null, restoreId = restoreId, onInitialFocus = onInitialFocus)
                    }
                }
                videoCard(this, firstRow, videos.size)
                if (preview.moreFailed && preview.key == channel.previewKey()) item(span = full) {
                    Text(stringResource(R.string.action_retry), color = Mui.accent,
                        modifier = Modifier.clickable { viewModel.previewMore() }.padding(12.dp))
                }
            }
            if (preview.loading && items.isEmpty()) {
                CircularProgressIndicator(color = Mui.accent, modifier = Modifier.align(Alignment.Center))
            }
            if (!preview.loading && items.isEmpty() && preview.title == channel.title) {
                Text(stringResource(R.string.nutube_nothing_here), color = Mui.Dim, fontSize = 16.sp, modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

/** Where the video [id] is in a channel's list: a heading, the first row, the Shorts (a heading and a row), then the rest. */
internal fun subsChannelFeedIndex(id: String, videos: List<YtItem>, shorts: List<YtItem>, cols: Int): Int? {
    val firstRow = minOf(cols, videos.size)
    val heading = if (videos.isEmpty()) 0 else 1
    val at = videos.indexOfFirst { it.videoId == id }
    return when {
        at >= firstRow -> heading + at + if (shorts.isEmpty()) 0 else 2
        at >= 0 -> heading + at
        shorts.any { it.videoId == id } -> heading + firstRow + 1
        else -> null
    }
}

/** The channel heading's Subscribed / Subscribe button. Everyone in this list starts subscribed. */
@Composable
private fun SubsSubscribeButton(channelId: String, viewModel: YouTubeViewModel) {
    val unsubscribed by viewModel.unsubscribed.collectAsState()
    val subscribed = channelId !in unsubscribed
    var busy by remember(channelId) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .height(38.dp)
            .clip(shape)
            .background(if (focused) Mui.Focus else if (subscribed) Mui.Raised else Mui.accent)
            .border(3.dp, if (focused) Mui.accent else Color.Transparent, shape)
            .onFocusChanged { focused = it.isFocused }
            .clickable(interactionSource = null, indication = null) {
                if (busy) return@clickable
                busy = true
                viewModel.setSubscribed(channelId, !subscribed) { busy = false }
            }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            stringResource(if (subscribed) R.string.nutube_subs_subscribed else R.string.nutube_subscribe),
            color = if (!subscribed && !focused) Mui.onAccent else Mui.Text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SignInPanel(account: YouTubeAccountState, onCancel: () -> Unit) {
    val qr = remember(account.activateLink) {
        account.activateLink?.let { link ->
            runCatching { QrCodeGenerator.generate(link, 480, margin = 1).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            qr?.let {
                Image(it, contentDescription = stringResource(R.string.nutube_qr_sign_in), modifier = Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)))
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.nutube_sign_in_title), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (qr != null) stringResource(R.string.nutube_scan_code_hint, account.url)
                    else stringResource(R.string.nutube_phone_code_hint, account.url),
                    color = Color.Gray,
                    fontSize = 16.sp
                )
                Text(account.code.orEmpty(), color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.nutube_waiting_approval), color = Color.Gray, fontSize = 14.sp)
                TabChip(stringResource(R.string.action_cancel), selected = false, onClick = onCancel)
            }
        }
    }
}

@Composable
private fun SuggestionList(
    items: List<String>,
    recent: Boolean,
    first: FocusRequester,
    onPick: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    // A long history (or a long list of suggestions) scrolls instead of running off the bottom of the screen.
    Column(modifier.width(520.dp).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (recent) stringResource(R.string.nutube_recent_searches) else stringResource(R.string.nutube_suggestions), color = Color.Gray, fontSize = 14.sp)
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(items) { i, text ->
                AccountRow(text, null, null, if (i == 0) Modifier.focusRequester(first) else Modifier) { onPick(text) }
            }
            if (recent) item {
                AccountRow(stringResource(R.string.nutube_clear_search_history), null, null, Modifier) { onClearHistory() }
            }
        }
    }
}

@Composable
private fun AccountsPanel(
    account: YouTubeAccountState,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onShare: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
        Column(Modifier.width(520.dp).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.nutube_whos_watching), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            account.accounts.forEachIndexed { i, a ->
                AccountRow(
                    title = if (a.selected) "${a.name}   \u2713" else a.name,
                    detail = a.detail,
                    avatar = a.avatar,
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier
                ) { onSelect(a.id) }
            }
            AccountRow(stringResource(R.string.nutube_add_account), null, null, Modifier) { onAdd() }
            if (account.canShare) AccountRow(
                stringResource(R.string.account_applies_to),
                stringResource(if (account.shared) R.string.sharing_all_profiles else R.string.sharing_this_profile),
                null, Modifier
            ) { onShare(!account.shared) }
            AccountRow(
                stringResource(
                    R.string.nutube_sign_out_of,
                    account.accountName ?: stringResource(R.string.nutube_this_account)
                ),
                null, null, Modifier
            ) { onSignOut() }
        }
    }
}

@Composable
private fun AccountRow(title: String, detail: String?, avatar: String?, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CardBg)
            .border(2.dp, if (focused) Mui.accent else Color.Transparent, RoundedCornerShape(12.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (avatar != null) {
            AsyncImage(
                model = avatar,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
            )
        }
        Column {
            Text(title, color = Color.White, fontSize = 17.sp)
            detail?.let { Text(it, color = Color.Gray, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun Message(
    title: String,
    detail: String?,
    action: String?,
    upFocusRequester: FocusRequester? = null,
    onAction: () -> Unit
) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            detail?.let { Text(it, color = Color.Gray, fontSize = 16.sp, textAlign = TextAlign.Center) }
            if (action != null) TabChip(action, selected = true, upFocusRequester = upFocusRequester, onClick = onAction)
        }
    }
}

@Composable
private fun TabChip(
    label: String,
    selected: Boolean,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onDownKey: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Text(
        label,
        // The accent is nearly white on the white theme, so text on it uses the colour made for it.
        color = if (selected && !focused) Mui.onAccent else Mui.Text,
        fontSize = 16.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (!selected) CardBg else if (focused) Mui.Focus else Mui.accent)
            .border(2.dp, if (focused) Mui.accent else Color.Transparent, RoundedCornerShape(20.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                if (upFocusRequester != null) up = upFocusRequester
                if (downFocusRequester != null) down = downFocusRequester
            }
            .onPreviewKeyEvent { event ->
                if (onDownKey != null && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                    onDownKey()
                    true
                } else {
                    false
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

/** A round, focusable icon button, for the remote's header actions. */
@Composable
private fun IconChip(
    icon: ImageVector,
    label: String,
    focusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(CardBg)
            .border(2.dp, if (focused) Mui.accent else Color.Transparent, CircleShape)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { if (downFocusRequester != null) down = downFocusRequester }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** The time at the start of the header, in this device's 12/24-hour form. */
@Composable
private fun HeaderClock(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val format = remember(context) { DateFormat.getTimeFormat(context) }
    var time by remember(format) { mutableStateOf(format.format(Date())) }
    // Check once a second but only recompose when the shown minute actually changes.
    LaunchedEffect(format) {
        while (true) {
            val now = format.format(Date())
            if (now != time) time = now
            delay(1000)
        }
    }
    Text(
        time,
        color = Color(0xFFA8A8A8),
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier
    )
}

/** The account pill at the end of the header: avatar, then the name or stringResource(R.string.nutube_sign_in). */
@Composable
private fun AccountChip(
    label: String,
    signedIn: Boolean,
    downFocusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Row(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(if (focused) Mui.Focus else CardBg)
            .border(2.dp, if (focused) Mui.accent else Color.Transparent, RoundedCornerShape(24.dp))
            .focusProperties { if (downFocusRequester != null) down = downFocusRequester }
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(if (signedIn) YtRed else Mui.Focus),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (signedIn) initial else "?",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun YouTubeItemMenuDialog(
    menu: YtItemMenu,
    onClose: () -> Unit,
    onDownload: () -> Unit,
    onOpenChannel: () -> Unit,
    onOpenItem: () -> Unit,
    onToggleSubscribe: () -> Unit,
    onTogglePlaylist: (YtPlaylistRow) -> Unit,
    onNewPlaylist: (String) -> Unit,
    onTogglePinned: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onNotInterested: () -> Unit,
    onBlockChannel: () -> Unit
) {
    val menuKey = menu.item.videoId ?: menu.item.channelId ?: menu.item.title
    var showPlaylists by remember(menuKey) { mutableStateOf(false) }
    var creatingPlaylist by remember(menuKey) { mutableStateOf(false) }
    var confirmingDelete by remember(menuKey) { mutableStateOf(false) }
    var newPlaylistName by remember(menuKey) { mutableStateOf("") }
    val firstRow = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(menuKey, creatingPlaylist, confirmingDelete) {
        kotlinx.coroutines.yield()
        if (creatingPlaylist) {
            runCatching { nameFocus.requestFocus() }
            keyboard?.show()
        } else {
            runCatching { firstRow.requestFocus() }
        }
    }
    val isVideo = menu.item.kind == YtKind.VIDEO
    val isChannel = menu.item.kind == YtKind.CHANNEL
    val hasChannel = menu.item.channelId != null

    if (creatingPlaylist) {
        BackHandler {
            creatingPlaylist = false
            newPlaylistName = ""
            keyboard?.hide()
        }
    }
    if (confirmingDelete) {
        BackHandler { confirmingDelete = false }
    }

    fun create() {
        if (newPlaylistName.isBlank()) return
        onNewPlaylist(newPlaylistName)
        creatingPlaylist = false
        newPlaylistName = ""
        keyboard?.hide()
    }

    NuvioDialog(
        onDismiss = onClose,
        title = if (creatingPlaylist) stringResource(R.string.nutube_new_playlist) else menu.item.title,
        subtitle = when {
            creatingPlaylist -> stringResource(R.string.nutube_video_added)
            // A channel card's own title is its channel name; videos carry the author.
            menu.item.kind == YtKind.CHANNEL ->
                menu.item.author?.takeIf { it.isNotBlank() } ?: menu.item.title
            else -> menu.item.author
        },
        width = 480.dp
    ) {
        if (creatingPlaylist) {
            OutlinedTextField(
                value = newPlaylistName,
                onValueChange = { newPlaylistName = it },
                singleLine = true,
                label = { Text(stringResource(R.string.nutube_playlist_name)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { create() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color.White,
                    focusedBorderColor = Mui.accent,
                    unfocusedBorderColor = Color.Gray,
                    focusedLabelColor = Mui.accent,
                    unfocusedLabelColor = Color.Gray
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(nameFocus)
            )
            MenuRow(stringResource(R.string.nutube_save_to_new_playlist), enabled = newPlaylistName.isNotBlank() && !menu.busy) { create() }
            MenuRow(stringResource(R.string.action_cancel)) {
                creatingPlaylist = false
                newPlaylistName = ""
                keyboard?.hide()
            }
        } else if (confirmingDelete) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    stringResource(R.string.nutube_delete_video_confirm, menu.item.title),
                    color = Color.White,
                    fontSize = 14.sp
                )
                MenuRow(stringResource(R.string.nutube_delete_playlist), firstRow, enabled = !menu.busy, onClick = onDeletePlaylist)
                MenuRow(stringResource(R.string.action_cancel)) { confirmingDelete = false }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isVideo && !hasChannel && menu.loadingChannel) {
                    Text(stringResource(R.string.nutube_looking_up_channel), color = Color.Gray, fontSize = 14.sp)
                }
                if (isVideo && hasChannel) {
                    MenuRow(stringResource(R.string.nutube_open_channel), firstRow, onClick = onOpenChannel)
                }
                if (isVideo && !menu.item.isLive && menu.item.videoId != null) {
                    MenuRow(stringResource(R.string.nutube_download), if (hasChannel) null else firstRow, onClick = onDownload)
                }
                if (menu.item.kind == YtKind.CHANNEL) {
                    MenuRow(stringResource(R.string.nutube_open_channel), firstRow, onClick = onOpenItem)
                }
                if (menu.item.kind == YtKind.PLAYLIST) {
                    MenuRow(stringResource(R.string.nutube_open_playlist), firstRow, onClick = onOpenItem)
                    MenuRow(
                        if (menu.pinned) stringResource(R.string.nutube_unpin) else stringResource(R.string.nutube_pin),
                        enabled = !menu.busy,
                        onClick = onTogglePinned
                    )
                    MenuRow(stringResource(R.string.nutube_delete_playlist), enabled = !menu.busy) { confirmingDelete = true }
                }
                if ((isVideo || isChannel) && hasChannel && menu.subscribed != null) {
                    MenuRow(
                        if (menu.subscribed == true) stringResource(R.string.nutube_unsubscribe) else stringResource(R.string.nutube_subscribe),
                        enabled = !menu.busy,
                        onClick = onToggleSubscribe
                    )
                }
                if (isVideo) {
                    when {
                        menu.loadingPlaylists -> Text(stringResource(R.string.nutube_loading_playlists), color = Color.Gray, fontSize = 14.sp)
                        menu.playlists != null -> {
                            MenuRow(
                                if (showPlaylists) stringResource(R.string.nutube_hide_playlists) else stringResource(R.string.nutube_add_to_playlist),
                                enabled = !menu.busy
                            ) { showPlaylists = !showPlaylists }
                            if (showPlaylists) {
                                menu.playlists.forEach { row ->
                                    MenuRow(
                                        (if (row.contains) "✓  " else "   ") + row.title,
                                        enabled = !menu.busy
                                    ) { onTogglePlaylist(row) }
                                }
                            }
                            MenuRow(stringResource(R.string.nutube_new_playlist), enabled = !menu.busy) {
                                creatingPlaylist = true
                            }
                        }
                    }
                }
                if ((isVideo || isChannel) && hasChannel) {
                    MenuRow(stringResource(R.string.nutube_block_channel), enabled = !menu.busy, onClick = onBlockChannel)
                }
                if (isVideo) {
                    MenuRow(stringResource(R.string.nutube_not_interested), enabled = !menu.busy, onClick = onNotInterested)
                }
            }
        }
        menu.message?.let {
            Text(it, color = Color(0xFFFF9A9A), fontSize = 13.sp)
        }
    }
}

@Composable
private fun MenuRow(
    label: String,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    // Whether the OK press currently ending began while this row had focus.
    var pressedHere by remember { mutableStateOf(false) }
    Text(
        label,
        color = if (enabled) Color.White else Color.Gray,
        fontSize = 16.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) Mui.Focus else Color.Transparent)
            .border(2.dp, if (focused) Mui.accent else Color.Transparent, RoundedCornerShape(8.dp))
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) pressedHere = false
            }
            // The OK press that opened this menu was already down when the row took focus.
            // Swallow that release so it cannot activate the row.
            .onPreviewKeyEvent { e ->
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!isOk) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (e.nativeKeyEvent.repeatCount == 0) pressedHere = true
                        false
                    }
                    KeyEventType.KeyUp -> {
                        val beganHere = pressedHere
                        pressedHere = false
                        !beganHere
                    }
                    else -> false
                }
            }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    )
}

/** Separators YouTube puts between the parts of a card's second line. */
private val YOUTUBE_INFO_SEPARATOR = Regex("\\s+[.·•|]\\s+|\\s*[•·|]\\s*|\\n")

/** Bidi and zero-width marks the engine wraps around these parts; they stop "@" checks matching. */
private val YOUTUBE_INVISIBLE = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u061C\\uFEFF]")

private fun String.cleanYouTubeText(): String = replace(YOUTUBE_INVISIBLE, "").trim()

private fun youtubeInfoSegments(meta: String): List<String> =
    meta.split(YOUTUBE_INFO_SEPARATOR).map { it.cleanYouTubeText() }.filter { it.isNotBlank() }

/** Case and spacing don't matter when deciding whether two info parts are the same channel. */
private fun youtubeInfoKey(value: String): String =
    value.lowercase().filter { it.isLetterOrDigit() }

/**
 * The channel in a card's channel line, for telling channels apart by name. Some feeds add the handle, views and time
 * to that line; those are left out. Empty when there is no name.
 */
internal fun youtubeChannelKey(author: String?): String {
    val parts = youtubeInfoSegments(author.orEmpty()).filterNot { it.startsWith("@") }
    val name = parts.take(1) + parts.drop(1).takeWhile { !looksLikeYouTubeCount(it) && !looksLikeYouTubeTime(it) }
    return youtubeInfoKey(name.joinToString(""))
}

/** Whether a card is from a hidden channel: by its channel id, or by the channel's name when the card has no id. */
internal fun fromHiddenChannel(channelId: String?, author: String?, ids: Set<String>, names: Set<String>): Boolean =
    if (channelId != null) channelId in ids else names.isNotEmpty() && youtubeChannelKey(author) in names

/** A views line rather than a channel name. */
private fun looksLikeYouTubeCount(value: String): Boolean =
    value.any { it.isDigit() } && (
        value.contains("view", ignoreCase = true) ||
            value.contains("watch", ignoreCase = true) ||
            Regex("\\b\\d+(\\.\\d+)?\\s*[KMB]\\b", RegexOption.IGNORE_CASE).containsMatchIn(value)
        )

/** Whether a segment is a posted-time phrase rather than a count or channel. */
private fun looksLikeYouTubeTime(value: String): Boolean =
    value.contains("ago", ignoreCase = true) ||
        value.contains("yesterday", ignoreCase = true) ||
        value.contains("today", ignoreCase = true) ||
        Regex("\\b(19|20)\\d{2}\\b").containsMatchIn(value)

/** Small edge chevrons, so a row with more cards off-screen says so without a stringResource(R.string.nutube_see_all) button. */
@Composable
private fun BoxScope.RowScrollCues(state: LazyListState) {
    if (state.canScrollBackward) RowScrollCue(Alignment.CenterStart, Icons.AutoMirrored.Filled.KeyboardArrowLeft)
    if (state.canScrollForward) RowScrollCue(Alignment.CenterEnd, Icons.AutoMirrored.Filled.KeyboardArrowRight)
}

@Composable
private fun BoxScope.RowScrollCue(alignment: Alignment, icon: ImageVector) {
    Box(
        Modifier
            .align(alignment)
            .padding(horizontal = 4.dp)
            .size(32.dp)
            .clip(CircleShape)
            .background(Color(0xB3000000)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(23.dp)
        )
    }
}

@Composable
private fun ItemCard(item: YtItem, viewModel: YouTubeViewModel, modifier: Modifier, requestInitialFocus: Boolean = false, upFocusRequester: FocusRequester? = null, externalFocusRequester: FocusRequester? = null, onInitialFocus: () -> Unit = {}, onFocused: () -> Unit, onLongClick: (() -> Unit)? = null, tall: Boolean = false, onClick: () -> Unit) {
    var focused by remember(item.videoId) { mutableStateOf(false) }
    var opened by remember(item.videoId) { mutableStateOf(false) }
    // OK is held down on this poster (and whether that already counted as a long press).
    var held by remember(item.videoId) { mutableStateOf(false) }
    var longFired by remember(item.videoId) { mutableStateOf(false) }
    val longAction by rememberUpdatedState(onLongClick)
    // Some remotes (the projector included) never send key repeats, so measure the hold
    // ourselves instead of waiting for a repeated key event.
    LaunchedEffect(held, longFired) {
        if (held && !longFired && longAction != null) {
            delay(550)
            if (held && !longFired) {
                longFired = true
                longAction?.invoke()
            }
        }
    }
    // The side menu covers the page, so a preview should not keep playing behind it.
    val sidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val localFocusRequester = remember { FocusRequester() }
    val focusRequester = externalFocusRequester ?: localFocusRequester
    LaunchedEffect(requestInitialFocus) {
        if (requestInitialFocus) {
            kotlinx.coroutines.yield()
            runCatching { focusRequester.requestFocus() }
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    // What this device has played, or what your account says, whichever is further along.
    val watched = remember(item.videoId) {
        maxOf(item.percentWatched, YouTubeProgress.localPercent(context, item.videoId))
    }
    // A video that is being looked up shows a spinner, so a slow start is visible and repeated presses
    // are not needed.
    val resolving by viewModel.resolving.collectAsState()
    Column(
        modifier
            .focusRequester(focusRequester)
            .focusProperties { if (upFocusRequester != null) up = upFocusRequester }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) {
                    opened = false
                    held = false
                    longFired = false
                }
                if (it.isFocused && requestInitialFocus) onInitialFocus()
                if (it.isFocused) onFocused()
            }
            // Holding OK opens the poster's options menu; a plain press still plays it.
            .onPreviewKeyEvent { e ->
                if (onLongClick == null) return@onPreviewKeyEvent false
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!isOk) return@onPreviewKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (e.nativeKeyEvent.flags and android.view.KeyEvent.FLAG_LONG_PRESS != 0) {
                            held = true
                            longFired = true
                            onLongClick?.invoke()
                            return@onPreviewKeyEvent true
                        }
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            held = true
                            longFired = false
                        }
                    }
                    KeyEventType.KeyUp -> {
                        // A plain press plays the video; a long press already did its own action.
                        // Remotes that don't mark a held OK: judge it by how long OK was down.
                        val heldLong = e.nativeKeyEvent.eventTime - e.nativeKeyEvent.downTime >=
                            android.view.ViewConfiguration.getLongPressTimeout()
                        if (held && !longFired && heldLong) {
                            onLongClick?.invoke()
                        } else if (held && !longFired) {
                            opened = true
                            onClick()
                        }
                        held = false
                        longFired = false
                    }
                }
                true
            }
            .clickable(interactionSource = null, indication = null) { opened = true; onClick() }
    ) {
        // Shorts keep the regular 16:9 card shape: the vertical thumbnail is letterboxed
        // instead of making the whole row taller. A Shorts row ([tall]) uses the upright shape instead.
        // No panel behind the text: the title and channel sit on the page, and the highlight goes
        // around the picture.
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (tall) 9f / 16f else 16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(3.dp, if (focused) Mui.accent else Color.Transparent, RoundedCornerShape(14.dp))
        ) {
            AsyncImage(
                model = item.thumbnail,
                contentDescription = null,
                contentScale = if (item.isShorts && !tall) ContentScale.Fit else ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (focused && !opened && !sidebarExpanded && item.kind == YtKind.VIDEO && YouTubeSettings.videoPreviews(context)) {
                YouTubeThumbnailPreview(item, viewModel)
            }
            // With previews off, the focused card still needs a clear "press OK to play" cue.
            if (focused && !opened && item.kind == YtKind.VIDEO && !YouTubeSettings.videoPreviews(context)) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Color(0xB3000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            if (watched in 5..94 && item.kind == YtKind.VIDEO && !item.isLive) {
                Text(
                    stringResource(R.string.nutube_resume),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            if (watched > 0 && item.kind == YtKind.VIDEO && !item.isLive) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x99000000))
                ) {
                    Box(Modifier.fillMaxWidth(if (watched >= 95) 1f else watched / 100f).height(4.dp).background(Mui.accent))
                }
            }
            val badge = when {
                item.isLive -> stringResource(R.string.nutube_live_badge)
                item.kind == YtKind.CHANNEL -> stringResource(R.string.nutube_channel_tag)
                item.kind == YtKind.PLAYLIST -> stringResource(R.string.nutube_playlist_tag)
                else -> item.badge
            }
            if (!badge.isNullOrBlank()) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(if (item.isLive) YtRed else Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            if (item.videoId != null && resolving == item.videoId) {
                YouTubeLoadingGlow(Modifier.fillMaxSize())
            }
        }
        Column(Modifier.padding(horizontal = 4.dp, vertical = 7.dp)) {
            // One title line (a second line never fit on a TV and only left a gap); a long title
            // scrolls while the card has focus, like the TV YouTube app.
            Text(
                item.title,
                color = Color.White,
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = if (focused) TextOverflow.Clip else TextOverflow.Ellipsis,
                modifier = if (focused) Modifier.basicMarquee() else Modifier
            )
            Spacer(Modifier.height(2.dp))
            // One info line: the channel, then views and post time. Some feeds put the whole
            // "channel . @handle . channel . views" string in one field and add invisible bidi
            // marks around the parts, so clean and split both fields together.
            val dimColor = Mui.Dim
            val infoLine = remember(item.author, item.meta, item.postTime, dimColor) {
            val infoSegments = buildList {
                item.author?.let { addAll(youtubeInfoSegments(it)) }
                item.meta?.let { addAll(youtubeInfoSegments(it)) }
            }
            val channel = infoSegments.firstOrNull { !it.startsWith("@") && !looksLikeYouTubeCount(it) }
            val channelKey = channel?.let(::youtubeInfoKey)
            val details = infoSegments
                .filter { !it.startsWith("@") }
                .filter { channelKey == null || youtubeInfoKey(it) != channelKey }
                .distinctBy { youtubeInfoKey(it) }
            val channelText = channel
            // History/Subscriptions and Music sometimes leave the post time or count out of the
            // second line; the engine's production date text still has them.
            val fallback = item.postTime
                ?.let(::youtubeInfoSegments)
                .orEmpty()
                .filter { !it.startsWith("@") && (looksLikeYouTubeTime(it) || looksLikeYouTubeCount(it)) }
                .filter { channelKey == null || youtubeInfoKey(it) != channelKey }
            val detailText = (details + fallback)
                .distinctBy { youtubeInfoKey(it) }
                .joinToString("  ·  ")
            androidx.compose.ui.text.buildAnnotatedString {
                if (!channelText.isNullOrBlank()) {
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFA8A8A8)))
                    append(channelText)
                    pop()
                }
                if (detailText.isNotBlank()) {
                    if (!channelText.isNullOrBlank()) append("   ")
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = dimColor))
                    append(detailText)
                    pop()
                }
            }
            }
            // Always one line tall, even when the feed has no channel or details.
            Text(infoLine, fontSize = 12.sp, lineHeight = 16.sp, minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Each tab's icon on the round top-bar buttons. */
private val YtTab.icon: ImageVector get() = when (this) {
    YtTab.HOME -> Icons.Default.Home
    YtTab.SUBSCRIPTIONS -> Icons.Default.Subscriptions
    YtTab.HISTORY -> Icons.Default.History
    YtTab.PLAYLISTS -> Icons.Default.PlaylistPlay
    YtTab.LIVE -> Icons.Default.LiveTv
    YtTab.MUSIC -> Icons.Default.MusicNote
    YtTab.GAMING -> Icons.Default.SportsEsports
    YtTab.NEWS -> Icons.Default.Newspaper
    YtTab.SPORTS -> Icons.Default.SportsSoccer
    YtTab.SHORTS -> Icons.Default.Smartphone
}

/**
 * Lays the top bar out at the new look's scale ([com.nuvio.tv.livetv.mui.MuiScale]'s 1280-wide design, following
 * Interface size), although the rest of the NuTube page is drawn at its own size.
 */
/** Room inside the tab row for the highlight ring, which is drawn just outside a tab. */
private val TabRingRoom = 6.dp

/** Asks for the highlight over the next few frames, until the card has been placed and takes it. */
private suspend fun FocusRequester.requestFocusSoon() {
    repeat(10) {
        withFrameNanos { }
        if (runCatching { requestFocus() }.getOrDefault(false)) return
    }
}

@Composable
private fun NuTubeMuiScale(content: @Composable () -> Unit) {
    val configuration = LocalConfiguration.current
    val screenDensity = LocalContext.current.resources.displayMetrics.density
    val k = (minOf(configuration.screenWidthDp / 1280f, configuration.screenHeightDp / 720f) * ModernPrefs.sizeFactor)
        .coerceIn(0.5f, 2.4f)
    val fontScale = LocalDensity.current.fontScale
    MuiTheme {
        CompositionLocalProvider(
            LocalDensity provides Density(screenDensity * k, fontScale),
            LocalMuiK provides k,
            LocalMuiScaled provides true,
        ) { content() }
    }
}

/** A card's length badge ("12:34", "1:02:03") in seconds; 0 when it isn't one. */
internal fun badgeSeconds(badge: String?): Int {
    val parts = badge?.trim()?.split(':')?.takeIf { it.size in 2..3 } ?: return 0
    val numbers = parts.map { it.toIntOrNull() ?: return 0 }
    return numbers.fold(0) { total, n -> total * 60 + n }
}
