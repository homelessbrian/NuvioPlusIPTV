@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.ondemand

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
import com.nuvio.tv.livetv.mui.muiRememberFocus
import com.nuvio.tv.livetv.mui.MuiTopBarHeight
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTopBarGap
import com.nuvio.tv.livetv.mui.muiTopBarRow

/*
 * On Demand with Tidy View on, in the Modern Interface (the approved "On Demand — Tidy View" board):
 * the top bar (playlist, Movies / Series / Downloads, the Tidy View switch, search and a labelled
 * settings button), then the Trending, Popular and Top Rated rows of the kind picked, the Genres
 * tiles (Adult last, with its lock) and the Directors. Only drawn while Tidy View is on: with it off,
 * and inside a genre or director's own page, On Demand keeps Home's layout (hero, trailers, Classic /
 * Grid / Modern). What everything does is the page's own (OnDemandHomeScreen passes it in).
 */

/** Where the highlight was, so coming back from a title's page lands on the same card. */
internal object MuiTidyFocus {
    @Volatile var key: String? = null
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
        MuiTidySwitch(tidyOn, onTidy)
        MuiTopRound(Icons.Default.Search, stringResource(R.string.nav_search), requester = searchFocus, onClick = onSearch)
        // A plain round ⚙ like the other round buttons; its name shows beside it while highlighted.
        MuiTopRound(Icons.Default.Settings, stringResource(R.string.mui_od_settings), onClick = onSettings)
    }
}

/** "Tidy View" with a small switch in the accent colour. */
@Composable
private fun MuiTidySwitch(on: Boolean, onClick: () -> Unit) {
    MuiFocusBox(shape = RoundedCornerShape(50), scale = 1f, onClick = onClick) { _ ->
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
) {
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
    val firstKey = rows.firstOrNull()?.items?.firstOrNull()?.let { "c:" + rows.first().catalogId + ":" + it.id }
        ?: collections.firstOrNull()?.folders?.firstOrNull()?.let { "f:" + collections.first().id + ":" + it.id }
    LaunchedEffect(firstKey) {
        // Back from a title: the card you were on (once it's on screen).
        val k = MuiTidyFocus.key ?: return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        reqs[k]?.let { runCatching { it.requestFocus() } }
    }
    LazyColumn(
        Modifier.fillMaxSize().muiGlowRoom()
            .focusRequester(contentFocus)
            .focusProperties { enter = { (MuiTidyFocus.key?.let { reqs[it] } ?: firstKey?.let { reqs[it] }) ?: FocusRequester.Default } }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = muiGlowPadding(top = 4.dp, bottom = 40.dp),
    ) {
        items(rows, key = { "row:" + it.catalogId }) { row ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MuiText(row.catalogName, size = 20, strong = true)
                val state = rememberLazyListState()
                LaunchedEffect(row.catalogId, row.hasMore, row.items.size) {
                    snapshotFlow { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
                        if (row.hasMore && last >= row.items.size - 8) onLoadMore(row.catalogId)
                    }
                }
                LazyRow(Modifier.muiGlowRoom().muiRememberFocus(), state = state, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = muiGlowPadding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                    items(row.items, key = { it.id }) { card ->
                        val key = "c:" + row.catalogId + ":" + card.id
                        MuiPosterCard(
                            card = card, showLabel = showLabels, watched = isWatched(card), requester = reqFor(key),
                            onFocus = { MuiTidyFocus.key = key; onCardFocus(card) },
                            onClick = { onOpen(card.id) }, onLong = { onLong(card) },
                        )
                    }
                    if (row.hasMore || row.items.size > 6) item(key = "seeall") {
                        val key = "s:" + row.catalogId
                        MuiFocusBox(requester = reqFor(key), shape = RoundedCornerShape(12.dp), onFocusChange = { if (it) MuiTidyFocus.key = key }, onClick = { onSeeAll(row.catalogId) }) { _ ->
                            Box(Modifier.width(132.dp).height(198.dp).clip(RoundedCornerShape(12.dp)).background(Mui.Card), contentAlignment = Alignment.Center) {
                                MuiText(stringResource(R.string.iptv_od_see_all), size = 15, strong = true)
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
                LazyRow(Modifier.muiGlowRoom().muiRememberFocus(), horizontalArrangement = Arrangement.spacedBy(if (directors) 22.dp else 14.dp), contentPadding = muiGlowPadding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
                    items(col.folders, key = { it.id }) { f ->
                        val key = "f:" + col.id + ":" + f.id
                        val req = reqFor(key)
                        val focus = { MuiTidyFocus.key = key }
                        val long = onFolderLong?.let { l -> { l(col.id, f.id) } }
                        if (directors && f.id.startsWith("dir")) MuiDirector(f, req, focus, { onFolder(col.id, f.id) }, long)
                        else MuiFolderTile(f, folderCount(f.id), req, focus, { onFolder(col.id, f.id) }, long)
                    }
                }
            }
        }
    }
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
    Column(Modifier.width(132.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MuiFocusBox(
            shape = RoundedCornerShape(12.dp), requester = requester, glow = true,
            onFocusChange = { if (it) onFocus() }, onLong = onLong, onClick = onClick,
        ) { _ ->
            Box(Modifier.width(132.dp).height(198.dp).clip(RoundedCornerShape(12.dp)).background(Mui.Card)) {
                val poster = card.poster
                if (!poster.isNullOrBlank()) AsyncImage(model = poster, contentDescription = card.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Mui.Raised, Mui.Card))))
                    MuiText(card.name, size = 14, strong = true, maxLines = 3, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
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
    Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.width(220.dp).height(22.dp).clip(RoundedCornerShape(8.dp)).background(Mui.Card))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(8) { Box(Modifier.width(132.dp).height(198.dp).clip(RoundedCornerShape(12.dp)).background(Mui.Card)) }
                }
            }
        }
    }
}
