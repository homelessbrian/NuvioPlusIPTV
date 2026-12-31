@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.ondemand

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.livetv.mui.LocalMuiK
import com.nuvio.tv.ui.components.LocalAlwaysBackdropWithLogo
import com.nuvio.tv.livetv.calendar.keepFocusIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.mui.muiBottomFade
import com.nuvio.tv.livetv.mui.muiEdgeFade
import com.nuvio.tv.livetv.mui.muiFade
import com.nuvio.tv.livetv.mui.MuiGlowRoom
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.muiBackRow
import com.nuvio.tv.livetv.mui.MuiTopBarHeight
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.muiTopBarRow

/*
 * On Demand with Tidy View on, in the Modern Interface (the approved "On Demand — Tidy View" board):
 * the top bar (playlist, Movies / Series / Downloads, the Tidy View switch, search and a labelled
 * settings button), then the Trending, Popular and Top Rated rows of the kind picked, the Genres
 * tiles (Adult last, with its lock) and the Directors, under the hero of Home's layout (OnDemandHero).
 * The rows are only drawn while Tidy View is on: with it off, and inside a genre or director's own page,
 * On Demand keeps Home's layout (trailers, Classic / Grid / Modern). The top bar is the same in both.
 * What everything does is the page's own (OnDemandHomeScreen passes it in).
 */

/** Where the highlight was, so coming back from a title's page lands on the same card. */
internal object MuiTidyFocus {
    @Volatile var key: String? = null
    @Volatile var spot: TidySpot? = null
    /** Set when a card, folder or See all leaves the page; anything else that shows the page starts on the first card. */
    @Volatile var leftFromCard: Boolean = false
}

@Composable
internal fun MuiTidyHeader(
    playlist: (@Composable () -> Unit)?,
    moviesSelected: Boolean,
    showKinds: Boolean,
    onMovies: () -> Unit,
    onSeries: () -> Unit,
    onDownloads: () -> Unit,
    downloadsFocus: FocusRequester,
    tidyOn: Boolean,
    onTidy: () -> Unit,
    tidyFocus: FocusRequester,
    onSearch: () -> Unit,
    searchFocus: FocusRequester,
    onSettings: () -> Unit,
) {
    Row(Modifier.muiTopBarRow(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap)) {
        playlist?.invoke()
        if (showKinds) {
            // The picked kind shows its name; the other is a round icon until highlighted.
            MuiTopRound(Icons.Filled.Movie, stringResource(R.string.iptv_od_movies), selected = moviesSelected, showName = moviesSelected, onClick = onMovies)
            MuiTopRound(Icons.Filled.VideoLibrary, stringResource(R.string.iptv_od_series), selected = !moviesSelected, showName = !moviesSelected, onClick = onSeries)
        }
        MuiTopRound(Icons.Filled.Download, stringResource(R.string.iptv_od_downloads), requester = downloadsFocus, onClick = onDownloads)
        Spacer(Modifier.weight(1f))
        MuiTidySwitch(tidyOn, tidyFocus, onTidy)
        MuiTopRound(Icons.Default.Search, stringResource(R.string.nav_search), requester = searchFocus, onClick = onSearch)
        // A plain round ⚙ like the other round buttons; its name shows beside it while highlighted.
        MuiTopRound(Icons.Default.Settings, stringResource(R.string.mui_od_settings), onClick = onSettings)
    }
}

/** "Tidy View" with a small switch in the accent colour. */
@Composable
private fun MuiTidySwitch(on: Boolean, requester: FocusRequester, onClick: () -> Unit) {
    MuiFocusBox(shape = RoundedCornerShape(50), scale = 1f, requester = requester, onClick = onClick) { _ ->
        Row(
            Modifier.height(MuiTopBarHeight).clip(RoundedCornerShape(50)).background(Mui.Card).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.width(34.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Mui.accent else Mui.Track).padding(3.dp),
                contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.size(14.dp).clip(CircleShape).background(Color.White)) }
            MuiText(stringResource(R.string.iptv_od_tidy_view), size = 14)
        }
    }
}

/** The playlist button's look in the Modern Interface: "Playlist  All playlists ▾". */
@Composable
internal fun MuiPlaylistButton(label: String, onClick: () -> Unit) {
    MuiFocusBox(shape = RoundedCornerShape(50), scale = 1f, onClick = onClick) { _ ->
        Row(
            Modifier.height(MuiTopBarHeight).clip(RoundedCornerShape(50)).background(Mui.Card).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MuiText(stringResource(R.string.iptv_od_playlist), size = 15, color = Mui.Dim)
            MuiText(label, size = 15, strong = true)
            Icon(Icons.Default.KeyboardArrowDown, null, tint = Mui.Dim, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
internal fun MuiTidyBody(
    rows: List<CatalogRow>,
    collections: List<Collection>,
    showLabels: Boolean,
    isWatched: (MetaPreview) -> Boolean,
    folderCount: (String) -> Int?,
    contentFocus: FocusRequester,
    onOpen: (String) -> Unit,
    onLong: (MetaPreview) -> Unit,
    onCardFocus: (MetaPreview) -> Unit,
    onSeeAll: (String) -> Unit,
    onLoadMore: (String) -> Unit,
    onFolder: (String, String) -> Unit,
    onFolderLong: ((String, String) -> Unit)?,
    pageState: LazyListState = rememberLazyListState(),
    /** The highlighted row stays at the top of the list (under the hero), as on Home, instead of moving just into view. */
    pinRows: Boolean = false,
    /** What is highlighted, for the Modern layout's hero. */
    onSpot: (TidySpot) -> Unit = {},
    /** The Classic and Grid layouts' banner, above the first row. */
    banner: (@Composable (FocusRequester, onFocus: () -> Unit) -> Unit)? = null,
) {
    // Coming back from a title, folder or See all: the card you were on. Opening the page any other way
    // (from the menu, a fresh start): the first card of the first row, not a card from an earlier visit.
    remember {
        if (!MuiTidyFocus.leftFromCard) MuiTidyFocus.key = null
        MuiTidyFocus.leftFromCard = false
    }
    val openIt: (String) -> Unit = { MuiTidyFocus.leftFromCard = true; onOpen(it) }
    val seeAllIt: (String) -> Unit = { MuiTidyFocus.leftFromCard = true; onSeeAll(it) }
    val folderIt: (String, String) -> Unit = { c, f -> MuiTidyFocus.leftFromCard = true; onFolder(c, f) }
    // One requester per thing on screen, by key, so the highlight can come back to where it was.
    val reqs = remember { HashMap<String, FocusRequester>() }
    @Composable
    fun reqFor(key: String): FocusRequester {
        val r = remember(key) { FocusRequester() }
        DisposableEffect(key) {
            reqs[key] = r
            onDispose { if (reqs[key] === r) reqs.remove(key) }
        }
        return r
    }
    val firstKey = if (banner != null) BANNER_KEY else rows.firstOrNull()?.items?.firstOrNull()?.let { "c:" + rows.first().catalogId + ":" + it.id }
        ?: collections.firstOrNull()?.folders?.firstOrNull()?.let { "f:" + collections.first().id + ":" + it.id }
    LaunchedEffect(firstKey) {
        // Back from a title: the card you were on (once it's on screen).
        val k = MuiTidyFocus.key ?: return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        reqs[k]?.let { runCatching { it.requestFocus() } }
    }
    // Rows running off the bottom of the screen fade out instead of being cut off (only while there is more below),
    // and the highlighted row is kept clear of the fade. Going back up, a row stops where the first row sits
    // when the page opens (its name showing, the same gap under the top bar) instead of sliding up to it.
    FadeRoom(start = TOP_ROOM, end = BOTTOM_ROOM, pinned = pageState.takeIf { pinRows }) {
        LazyColumn(
            Modifier.fillMaxSize().muiGlowRoom().muiBottomFade(if (pageState.canScrollForward) muiFade() else 0.dp, beyond = MuiGlowRoom)
                .focusRequester(contentFocus)
                .focusProperties { enter = { (MuiTidyFocus.key?.let { reqs[it] } ?: firstKey?.let { reqs[it] }) ?: FocusRequester.Default } }
                .focusGroup(),
            state = pageState,
            // (Under a hero, the row above is all the way off the list, its glow room included.)
            verticalArrangement = Arrangement.spacedBy(if (pinRows) 22.dp + MuiGlowRoom else 22.dp),
            contentPadding = muiGlowPadding(top = 4.dp, bottom = 40.dp),
        ) {
            if (banner != null) item(key = BANNER_KEY) { banner(reqFor(BANNER_KEY)) { MuiTidyFocus.key = BANNER_KEY } }
            items(rows, key = { "row:" + it.catalogId }) { row ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MuiText(row.catalogName, size = 20, strong = true)
                    val state = rememberLazyListState()
                    LaunchedEffect(row.catalogId, row.hasMore, row.items.size) {
                        snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                            if (row.hasMore && last >= row.items.size - 8) onLoadMore(row.catalogId)
                        }
                    }
                    FadeRoom(start = SIDE_ROOM, end = SIDE_ROOM) {
                        LazyRow(Modifier.muiGlowRoom().rowEdgeFade(state).muiRememberFocus().keepFocusIn(right = true).muiBackRow(), state = state, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = muiGlowPadding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                            items(row.items, key = { it.id }) { card ->
                                val key = "c:" + row.catalogId + ":" + card.id
                                MuiPosterCard(
                                    card = card, showLabel = showLabels, watched = isWatched(card), requester = reqFor(key),
                                    onFocus = { MuiTidyFocus.key = key; onSpot(TidySpot(row.catalogId, card.id)); onCardFocus(card) },
                                    onClick = { openIt(card.id) }, onLong = { onLong(card) },
                                )
                            }
                            if (row.hasMore || row.items.size > 6) item(key = "seeall") {
                                val key = "s:" + row.catalogId
                                MuiFocusBox(requester = reqFor(key), shape = RoundedCornerShape(LocalTidyCard.current.radius), onFocusChange = { if (it) MuiTidyFocus.key = key }, onClick = { seeAllIt(row.catalogId) }) { _ ->
                                    val at = LocalTidyCard.current
                                    Box(Modifier.width(at.width).height(at.height).clip(RoundedCornerShape(at.radius)).background(Mui.Card), contentAlignment = Alignment.Center) {
                                        MuiText(stringResource(R.string.iptv_od_see_all), size = 15, strong = true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            items(collections, key = { "col:" + it.id }) { col ->
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MuiText(col.title, size = 20, strong = true)
                    val directors = col.id == TidyIds.DIRECTORS
                    val colState = rememberLazyListState()
                    FadeRoom(start = SIDE_ROOM, end = SIDE_ROOM) {
                        LazyRow(Modifier.muiGlowRoom().rowEdgeFade(colState).muiRememberFocus().keepFocusIn(right = true).muiBackRow(), state = colState, horizontalArrangement = Arrangement.spacedBy(if (directors) 22.dp else 14.dp), contentPadding = muiGlowPadding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                            items(col.folders, key = { it.id }) { f ->
                                val key = "f:" + col.id + ":" + f.id
                                val req = reqFor(key)
                                val focus = { MuiTidyFocus.key = key; onSpot(TidySpot(col.id, f.id)) }
                                val long = onFolderLong?.let { l -> { l(col.id, f.id) } }
                                if (directors && f.id.startsWith("dir")) MuiDirector(f, req, focus, { folderIt(col.id, f.id) }, long)
                                else MuiFolderTile(f, folderCount(f.id), req, focus, { folderIt(col.id, f.id) }, long)
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val BANNER_KEY = "banner"

/**
 * Tidy View's cards at Home's size. [scale] sizes the rows under the top bar as a whole (names, genres and directors go
 * with the posters); the rest is in the page's own measure, where an upright poster is always 132 wide.
 */
internal class TidyCardSize(val scale: Float, val width: Dp, val height: Dp, val radius: Dp, val landscape: Boolean)

private val LocalTidyCard = androidx.compose.runtime.compositionLocalOf { TidyCardSize(1f, 132.dp, 198.dp, 12.dp, false) }

/** The card size of Home's layout [layout] with Home's card width, corner radius and landscape posters choice. */
internal fun tidyCardSize(layout: HomeLayout, cardWidthDp: Int, radiusDp: Int, landscape: Boolean): TidyCardSize {
    // Home's Modern layout draws its cards a little off the picked width (see ModernHomeContent).
    val modern = layout == HomeLayout.MODERN
    val upright = if (modern) cardWidthDp * 0.84f * 1.08f else cardWidthDp.toFloat()
    val scale = (upright / 132f).coerceIn(0.4f, 2.4f)
    if (!landscape) return TidyCardSize(scale, 132.dp, 198.dp, (radiusDp / scale).dp, false)
    val wide = (if (modern) cardWidthDp * 1.24f * 1.34f else cardWidthDp * 1.5f) / scale
    return TidyCardSize(scale, wide.dp, (wide * 9f / 16f).dp, (radiusDp / scale).dp, true)
}

/** Lays [content] out at [card]'s scale, from the TV's [real] density (not the Interface size the top bar follows). */
@Composable
internal fun TidyAtHomeSize(real: Density, card: TidyCardSize, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalDensity provides Density(real.density * card.scale, real.fontScale),
        LocalMuiK provides card.scale,
        LocalTidyCard provides card,
        content = content,
    )
}

@Composable
private fun MuiPosterCard(
    card: MetaPreview,
    showLabel: Boolean,
    watched: Boolean,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: () -> Unit,
) {
    val at = LocalTidyCard.current
    val shape = RoundedCornerShape(at.radius)
    Column(Modifier.width(at.width), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MuiFocusBox(
            shape = shape, requester = requester, glow = true,
            onFocusChange = { if (it) onFocus() }, onLong = onLong, onClick = onClick,
        ) { _ ->
            Box(Modifier.width(at.width).height(at.height).clip(shape).background(Mui.Card)) {
                // Landscape posters on: the wide picture, with the title's logo (or name) on it unless it's printed there.
                val ready = card.landscapePoster?.takeIf { it.isNotBlank() && !LocalAlwaysBackdropWithLogo.current }
                val poster = if (at.landscape) ready ?: card.background?.takeIf { it.isNotBlank() } ?: card.poster else card.poster
                if (!poster.isNullOrBlank()) AsyncImage(model = poster, contentDescription = card.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Mui.Raised, Mui.Card))))
                    MuiText(card.name, size = 14, strong = true, maxLines = 3, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
                }
                if (at.landscape && ready == null && !poster.isNullOrBlank()) {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.58f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
                    var logoFailed by remember(card.logo) { mutableStateOf(false) }
                    if (!card.logo.isNullOrBlank() && !logoFailed) AsyncImage(
                        model = card.logo, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                        onError = { logoFailed = true },
                        modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 8.dp).width(at.width * 0.62f).height(at.height * 0.3f),
                    ) else MuiText(card.name, size = 15, strong = true, maxLines = 2, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp).width(at.width * 0.62f))
                }
                if (watched) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(Mui.accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Check, null, tint = Mui.onAccent, modifier = Modifier.size(14.dp)) }
            }
        }
        if (showLabel) MuiText(card.name, size = 13, color = Mui.Text.copy(alpha = 0.85f))
    }
}

/** A genre (or Other / Adult / the first-time "Sorting into genres") tile: its name and how many titles. */
@Composable
private fun MuiFolderTile(
    f: CollectionFolder,
    count: Int?,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(14.dp)
    MuiFocusBox(shape = shape, requester = requester, onFocusChange = { if (it) onFocus() }, onLong = onLong, onClick = onClick) { _ ->
        val base = Modifier.width(180.dp).height(88.dp).clip(shape)
        if (f.textCardLocked) Row(
            base.border(1.dp, Mui.Line, shape).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Default.Lock, null, tint = Mui.Text.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
            MuiText(f.title, size = 16, strong = true, color = Mui.Text.copy(alpha = 0.8f))
        } else Column(
            base.background(Mui.Card).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            MuiText(f.title, size = 16, strong = true, maxLines = if (count == null) 2 else 1)
            if (count != null && count > 0) MuiText(
                androidx.compose.ui.platform.LocalContext.current.resources.getQuantityString(R.plurals.mui_od_titles, count, java.text.NumberFormat.getIntegerInstance().format(count)),
                size = 12, color = Mui.Dim,
            )
        }
    }
}

/** A director: their photo in a circle with the name under it (their initials in the circle when TMDB has no photo). */
@Composable
private fun MuiDirector(
    f: CollectionFolder,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLong: (() -> Unit)?,
) {
    Column(Modifier.width(110.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MuiFocusBox(shape = CircleShape, requester = requester, onFocusChange = { if (it) onFocus() }, onLong = onLong, onClick = onClick) { _ ->
            if (f.coverImageUrl != null) Box(Modifier.size(72.dp).clip(CircleShape).background(Mui.LogoBg)) {
                AsyncImage(model = f.coverImageUrl, contentDescription = f.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else Box(Modifier.size(72.dp).clip(CircleShape).background(Mui.accent.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                val words = f.title.split(' ', '.').filter { it.isNotBlank() }
                val initials = (if (words.size > 1) "${words.first().first()}${words.last().first()}" else words.firstOrNull()?.take(2).orEmpty()).uppercase()
                MuiText(initials, size = 22, strong = true, align = TextAlign.Center)
            }
        }
        MuiText(f.title, size = 13, color = Mui.Text.copy(alpha = 0.85f), maxLines = 2, align = TextAlign.Center)
    }
}

/** While Tidy View's rows are read: the page's shape in quiet grey (two rows of posters), not the old page. */
@Composable
internal fun MuiTidyPlaceholder() {
    val at = LocalTidyCard.current
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(220.dp).height(22.dp).clip(RoundedCornerShape(8.dp)).background(Mui.Card))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(12) { Box(Modifier.width(at.width).height(at.height).clip(RoundedCornerShape(at.radius)).background(Mui.Card)) }
                }
            }
        }
    }
}

/** How far from the left and right edges a highlighted card stops, and a row from the bottom (glow room included): well clear of the fades. */
private val SIDE_ROOM = 56.dp + MuiGlowRoom
private val BOTTOM_ROOM = 64.dp + MuiGlowRoom
/** Where a highlighted card stops near the top: under its row's name, as the first row is placed on opening. */
private val TOP_ROOM = 58.dp

/**
 * A row of cards fades out at the left and right edges of the screen instead of showing cards cut off there: the
 * left only once the row has moved on (the first card never fades), the right only while there are more cards.
 */
@Composable
private fun Modifier.rowEdgeFade(state: androidx.compose.foundation.lazy.LazyListState): Modifier =
    muiEdgeFade(
        start = if (state.canScrollBackward) muiFade() else 0.dp,
        end = if (state.canScrollForward) muiFade() else 0.dp,
    )

/**
 * Keeps the highlighted card (or row) clear of the faded edges: the list moves just far enough that it never sits in
 * the [start] or [end] stretch that fades out, so the card you are on is never dimmed.
 */
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
internal fun FadeRoom(
    start: androidx.compose.ui.unit.Dp,
    end: androidx.compose.ui.unit.Dp,
    /**
     * This list always moves the highlighted row to its top, instead of just far enough. It goes by the row, not the card
     * in it: the card grows while it is highlighted, and following that made the rows jiggle on Left and Right.
     */
    pinned: LazyListState? = null,
    content: @Composable () -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val lead = with(density) { start.toPx() }
    val trail = with(density) { end.toPx() }
    val spec = remember(lead, trail, pinned) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float>
                get() = com.nuvio.tv.livetv.mui.muiScrollSpec()

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val stop = offset + size
                if (pinned != null) {
                    val info = pinned.layoutInfo
                    // The card's middle stays put while it grows. (Rows are counted from below the list's top padding.)
                    val middle = offset + size / 2f + info.viewportStartOffset
                    val row = info.visibleItemsInfo.firstOrNull { middle >= it.offset && middle < it.offset + it.size }
                        ?: return offset - lead
                    if (row.offset < 0 && !pinned.canScrollBackward) return 0f
                    if (row.offset > 0 && !pinned.canScrollForward) return 0f
                    return row.offset.toFloat()
                }
                return when {
                    size > containerSize - lead - trail -> offset - lead
                    offset < lead -> offset - lead
                    stop > containerSize - trail -> stop - (containerSize - trail)
                    else -> 0f
                }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content,
    )
}
