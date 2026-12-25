/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRound
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.MuiTextPrompt
import com.nuvio.tv.livetv.mui.MuiTopRound
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom

/*
 * Music › Library on the TV (boards T3 and T4), like the phone's: one list of everything you keep. Chips filter it
 * (Playlists · Songs · Albums · Artists; OK again shows everything), with sort and grid/list on the right and + for a
 * new playlist. Liked songs, Downloaded and History are pinned at the top. YouTube Music and this TV's items sit in
 * one list with a badge saying where they live. Albums are the ones with two or more of your songs (liked, downloaded,
 * in your playlists), artists likewise. Hold OK on a playlist or album: Open, Play, Download. Liked songs and History
 * open one song list (T4) with Play, Shuffle, Download all, Search and Sort.
 */

private enum class LibChip(val label: Int) {
    PLAYLISTS(R.string.music_section_playlists), SONGS(R.string.music_lib_songs),
    ALBUMS(R.string.music_lib_albums), ARTISTS(R.string.music_lib_artists),
}

private enum class LibSort(val label: Int) { RECENT(R.string.music_lib_recent), AZ(R.string.music_lib_az), MOST(R.string.music_lib_most) }

private enum class LibKind { PLAYLIST, ALBUM, ARTIST, SONG }

private class LibItem(
    val key: String,
    val kind: LibKind,
    val title: String,
    val sub: String,
    val art: String?,
    val youtube: Boolean,
    /** Lower = played more recently. */
    val recency: Int,
    val plays: Int,
    val open: () -> Unit,
    /** Album or playlist songs for hold OK's Play / Download; null = no menu. */
    val browse: (suspend () -> List<Song>)? = null,
    val song: Song? = null,
)

private enum class SongListKind { LIKED, HISTORY }

@Composable
internal fun MusicLibraryScreen(
    liked: List<Song>,
    recents: List<Song>,
    playlists: List<StoredPlaylist>,
    accountName: String?,
    accountLiked: List<Song>,
    accountPlaylists: List<MusicAccountPlaylist>,
    accountLoading: Boolean,
    onRefreshAccount: () -> Unit,
    onOpenAccountPlaylist: (MusicAccountPlaylist) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenPlaylist: (StoredPlaylist) -> Unit,
    onOpenAlbum: (Song) -> Unit,
    onOpenArtist: (Song) -> Unit,
    onOpenLocal: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val downloads by MusicDownloads.state.collectAsState()
    var chip by rememberSaveable { mutableStateOf<LibChip?>(null) }
    var sort by rememberSaveable { mutableStateOf(LibSort.RECENT) }
    var grid by rememberSaveable { mutableStateOf(true) }
    var songList by rememberSaveable { mutableStateOf<SongListKind?>(null) }
    var menuFor by remember { mutableStateOf<LibItem?>(null) }
    var songMenu by remember { mutableStateOf<Song?>(null) }

    // Opening the page shows the saved library and reads the account again when it's a few minutes old
    // (no Refresh button). A read that is already running carries on.
    LaunchedEffect(accountName) { if (accountName != null && !accountLoading) onRefreshAccount() }

    val downloaded = remember(downloads.items) { downloads.completed.map { it.song } }
    val accountIds = remember(accountLiked) { accountLiked.map { it.videoId }.toSet() }
    val likedAll = remember(liked, accountLiked) { (liked + accountLiked).distinctBy { it.videoId } }

    when (songList) {
        SongListKind.LIKED -> {
            BackHandler { songList = null }
            SongListPage(
                title = stringResource(R.string.music_p2_liked_songs),
                icon = Icons.Filled.Favorite,
                tint = Mui.accent,
                songs = likedAll,
                isYoutube = { it.videoId in accountIds },
                onBack = { songList = null },
                onPlay = onPlay,
                modifier = modifier,
            )
            return
        }
        SongListKind.HISTORY -> {
            BackHandler { songList = null }
            SongListPage(
                title = stringResource(R.string.music_lib_history),
                icon = Icons.Filled.History,
                tint = Mui.Live,
                songs = recents,
                isYoutube = { it.localUri.isNullOrBlank() },
                onBack = { songList = null },
                onPlay = onPlay,
                modifier = modifier,
            )
            return
        }
        null -> Unit
    }

    val playlistLabel = stringResource(R.string.music_lib_playlist)
    val albumLabel = stringResource(R.string.music_p2_album)
    val artistLabel = stringResource(R.string.music_p2_artist)
    val items = remember(liked, accountLiked, playlists, accountPlaylists, downloaded, recents) {
        val recency = HashMap<String, Int>()
        recents.forEachIndexed { i, s -> recency.putIfAbsent(s.videoId, i) }
        val plays = runCatching { MusicListeningStore.topTracks(1000).associate { it.videoId to it.plays } }.getOrDefault(emptyMap())
        fun rec(songs: List<Song>) = songs.mapNotNull { recency[it.videoId] }.minOrNull() ?: Int.MAX_VALUE
        fun played(songs: List<Song>) = songs.sumOf { plays[it.videoId] ?: 0 }
        val yours = (accountLiked + liked + downloaded + playlists.flatMap { p -> p.songs.map { it.toSong() } }).distinctBy { it.videoId }
        val list = ArrayList<LibItem>()
        playlists.forEach { p ->
            val songs = p.songs.map { it.toSong() }
            list += LibItem("pl:" + p.id, LibKind.PLAYLIST, p.name, "$playlistLabel · ${songs.size}", songs.firstOrNull()?.thumbnailUrl,
                youtube = false, recency = rec(songs), plays = played(songs), open = { onOpenPlaylist(p) }, browse = { songs })
        }
        accountPlaylists.forEach { p ->
            list += LibItem("yt:" + p.id, LibKind.PLAYLIST, p.title, listOfNotNull(playlistLabel, p.count?.toString()).joinToString(" · "), p.thumbnailUrl,
                youtube = true, recency = Int.MAX_VALUE - 1, plays = 0, open = { onOpenAccountPlaylist(p) },
                browse = { musicBrowseSongs("account:playlist:" + p.id) })
        }
        yours.filter { !it.albumId.isNullOrBlank() }.groupBy { it.albumId!! }.filter { it.value.size >= 2 }.forEach { (id, songs) ->
            val first = songs.first()
            list += LibItem("al:$id", LibKind.ALBUM, first.albumName?.takeIf { it.isNotBlank() } ?: first.title,
                listOfNotNull(albumLabel, first.artist.takeIf { it.isNotBlank() }).joinToString(" · "), first.thumbnailUrl,
                youtube = true, recency = rec(songs), plays = played(songs), open = { onOpenAlbum(first) }, browse = { musicBrowseSongs(id) })
        }
        yours.filter { !it.artistId.isNullOrBlank() }.groupBy { it.artistId!! }.filter { it.value.size >= 2 }.forEach { (id, songs) ->
            val first = songs.first()
            list += LibItem("ar:$id", LibKind.ARTIST, first.artist, artistLabel, first.thumbnailUrl,
                youtube = true, recency = rec(songs), plays = played(songs), open = { onOpenArtist(first) })
        }
        yours.forEach { s ->
            list += LibItem("so:" + s.videoId, LibKind.SONG, s.title, s.artist, s.thumbnailUrl,
                youtube = s.localUri.isNullOrBlank() && s.videoId in accountIds, recency = recency[s.videoId] ?: Int.MAX_VALUE,
                plays = plays[s.videoId] ?: 0, open = {}, song = s)
        }
        list
    }
    val shown = remember(items, chip, sort) {
        val filtered = items.filter { i ->
            when (chip) {
                null -> i.kind != LibKind.SONG
                LibChip.PLAYLISTS -> i.kind == LibKind.PLAYLIST
                LibChip.SONGS -> i.kind == LibKind.SONG
                LibChip.ALBUMS -> i.kind == LibKind.ALBUM
                LibChip.ARTISTS -> i.kind == LibKind.ARTIST
            }
        }
        when (sort) {
            LibSort.RECENT -> filtered.sortedBy { it.recency }
            LibSort.AZ -> filtered.sortedBy { it.title.lowercase() }
            LibSort.MOST -> filtered.sortedByDescending { it.plays }
        }
    }
    val shownSongs = shown.mapNotNull { it.song }

    Column(modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LibChip.entries.forEach { c ->
                MuiPill(stringResource(c.label), selected = chip == c, height = 38.dp, onClick = { chip = if (chip == c) null else c })
            }
            Spacer(Modifier.weight(1f))
            MuiPill(
                stringResource(sort.label), selected = false, height = 38.dp, vector = Icons.Filled.SwapVert,
                onClick = { sort = LibSort.entries[(sort.ordinal + 1) % LibSort.entries.size] },
            )
            MuiTopRound(
                if (grid) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                stringResource(if (grid) R.string.music_lib_show_list else R.string.music_lib_show_grid),
                onClick = { grid = !grid },
            )
            MuiTopRound(Icons.Filled.Add, stringResource(R.string.music_action_new_playlist), onClick = onCreatePlaylist)
        }

        LazyVerticalGrid(
            columns = if (grid && chip != LibChip.SONGS) GridCells.Adaptive(168.dp) else GridCells.Fixed(1),
            modifier = Modifier.fillMaxWidth().weight(1f).muiGlowRoom(),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalArrangement = Arrangement.spacedBy(if (grid) 20.dp else 6.dp),
            contentPadding = muiGlowPadding(bottom = 32.dp),
        ) {
            if (chip == null || chip == LibChip.PLAYLISTS) item(key = "pins", span = { GridItemSpan(maxLineSpan) }) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    PinCard(Icons.Filled.Favorite, Mui.accent, stringResource(R.string.music_p2_liked_songs),
                        pluralStringResource(R.plurals.music_dl_songs, likedAll.size, likedAll.size) + " · " + stringResource(R.string.music_lib_liked_where)) {
                        songList = SongListKind.LIKED
                    }
                    PinCard(Icons.Filled.Download, Mui.accent.copy(alpha = 0.7f), stringResource(R.string.music_dl_downloaded),
                        pluralStringResource(R.plurals.music_dl_songs, downloads.items.size, downloads.items.size) + " · " + stringResource(R.string.music_lib_offline),
                        onClick = onOpenLocal)
                    PinCard(Icons.Filled.History, Mui.Live, stringResource(R.string.music_lib_history), stringResource(R.string.music_lib_history_sub)) {
                        songList = SongListKind.HISTORY
                    }
                }
            }
            if (shown.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                MuiText(stringResource(R.string.music_lib_empty), size = 14, color = Mui.Dim, maxLines = 3)
            }
            items(shown, key = { it.key }) { item ->
                val song = item.song
                val long: (() -> Unit)? = when {
                    song != null -> ({ songMenu = song })
                    item.browse != null -> ({ menuFor = item })
                    else -> null
                }
                val click: () -> Unit = if (song != null) ({
                    onPlay(shownSongs, shownSongs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0))
                }) else item.open
                if (grid && chip != LibChip.SONGS) LibCard(item, onLong = long, onClick = click) else LibRow(item, onLong = long, onClick = click)
            }
        }
    }

    menuFor?.let { item ->
        val load = item.browse ?: return@let
        MusicCollectionMenu(
            title = item.title,
            subtitle = item.sub,
            onOpen = item.open,
            onPlay = { songs -> onPlay(songs, 0) },
            loadSongs = load,
            onClose = { menuFor = null },
        )
    }
    songMenu?.let { song ->
        MusicSongMenu(
            song,
            onPlay = { onPlay(shownSongs, shownSongs.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)) },
            onClose = { songMenu = null },
        )
    }
}

@Composable
private fun RowScope.PinCard(icon: ImageVector, color: Color, title: String, sub: String, onClick: () -> Unit) {
    MuiFocusBox(Modifier.weight(1f), shape = RoundedCornerShape(16.dp), scale = 1f, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(16.dp))
                .background(if (focused) Mui.Raised else Mui.Card).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(color), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MuiText(title, size = 17, strong = true)
                MuiText(sub, size = 13, color = Mui.Dim)
            }
        }
    }
}

@Composable
private fun Badge(youtube: Boolean) {
    Box(Modifier.clip(RoundedCornerShape(4.dp)).background(Mui.Text.copy(alpha = 0.8f)).padding(horizontal = 5.dp, vertical = 1.dp)) {
        MuiText(stringResource(if (youtube) R.string.music_lib_badge_yt else R.string.music_lib_badge_tv), size = 10, strong = true, color = Mui.Bg)
    }
}

@Composable
private fun LibCard(item: LibItem, onLong: (() -> Unit)?, onClick: () -> Unit) {
    val round = item.kind == LibKind.ARTIST
    MuiFocusBox(
        Modifier.width(168.dp), shape = RoundedCornerShape(if (round) 84.dp else 12.dp), scale = 1f,
        onLong = onLong, onClick = onClick, ring = false,
    ) { focused ->
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(168.dp).clip(RoundedCornerShape(if (round) 84.dp else 12.dp))
                    .background(if (focused) Mui.accent else Color.Transparent).padding(if (focused) 3.dp else 0.dp),
            ) {
                MusicArtwork(url = item.art, modifier = Modifier.fillMaxSize(), cornerRadius = if (round) 84.dp else 10.dp, artworkPx = 480)
            }
            MuiText(item.title, size = 15, strong = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Badge(item.youtube)
                MuiText(item.sub, size = 13, color = Mui.Dim)
            }
        }
    }
}

@Composable
private fun LibRow(item: LibItem, onLong: (() -> Unit)?, onClick: () -> Unit) {
    val round = item.kind == LibKind.ARTIST
    MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), scale = 1f, onLong = onLong, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp))
                .background(if (focused) Mui.Raised else Color.Transparent).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MusicArtwork(url = item.art, modifier = Modifier.size(48.dp), cornerRadius = if (round) 24.dp else 8.dp, iconSize = 20.dp)
            Column(Modifier.weight(1f)) {
                MuiText(item.title, size = 15, strong = true)
                MuiText(item.sub, size = 13, color = Mui.Dim)
            }
            Badge(item.youtube)
        }
    }
}

private enum class SongSort(val label: Int) { ADDED(R.string.music_lib_sort_added), TITLE(R.string.music_lib_sort_title), ARTIST(R.string.music_lib_sort_artist) }
private enum class SongFilter(val label: Int) { ALL(R.string.music_lib_all), YOUTUBE(R.string.music_lib_youtube), TV(R.string.music_lib_this_tv), DOWNLOADED(R.string.music_dl_downloaded) }

/** Board T4: one song list (Liked songs, History) with Play, Shuffle, Download all, Search and Sort. */
@Composable
private fun SongListPage(
    title: String,
    icon: ImageVector,
    tint: Color,
    songs: List<Song>,
    isYoutube: (Song) -> Boolean,
    onBack: () -> Unit,
    onPlay: (List<Song>, Int) -> Unit,
    modifier: Modifier,
) {
    val downloads by MusicDownloads.state.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val saved = remember(downloads.items) { downloads.completed.map { it.videoId }.toSet() }
    var filter by rememberSaveable { mutableStateOf(SongFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(SongSort.ADDED) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val list = remember(songs, filter, sort, query, saved) {
        val q = query.trim().lowercase()
        songs.filter { s ->
            when (filter) {
                SongFilter.ALL -> true
                SongFilter.YOUTUBE -> isYoutube(s)
                SongFilter.TV -> !isYoutube(s)
                SongFilter.DOWNLOADED -> s.videoId in saved
            } && (q.isEmpty() || s.title.lowercase().contains(q) || s.artist.lowercase().contains(q))
        }.let { l ->
            when (sort) {
                SongSort.ADDED -> l
                SongSort.TITLE -> l.sortedBy { it.title.lowercase() }
                SongSort.ARTIST -> l.sortedBy { it.artist.lowercase() }
            }
        }
    }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
    val minutes = remember(songs) {
        songs.sumOf { s ->
            s.durationText?.split(':')?.mapNotNull { it.trim().toIntOrNull() }?.fold(0) { acc, n -> acc * 60 + n } ?: 0
        } / 60
    }
    Row(modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(Modifier.width(340.dp).fillMaxHeight().focusGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            MuiTopRound(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.music_p2_back), requester = firstFocus, onClick = onBack)
            Box(Modifier.size(200.dp).clip(RoundedCornerShape(18.dp)).background(tint), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(80.dp))
            }
            MuiText(title, size = 32, strong = true, maxLines = 2)
            MuiText(
                listOfNotNull(
                    pluralStringResource(R.plurals.music_dl_songs, songs.size, songs.size),
                    minutes.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" },
                ).joinToString(" · "),
                size = 15, color = Mui.Text.copy(alpha = 0.8f),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (list.isNotEmpty()) {
                    MuiActionRound(Icons.Filled.PlayArrow, stringResource(R.string.music_action_play), onClick = { onPlay(list, 0) })
                    MuiActionRound(Icons.Filled.Shuffle, stringResource(R.string.music_p2_shuffle), onClick = { onPlay(list.shuffled(), 0) })
                    MuiActionRound(Icons.Filled.Download, stringResource(R.string.music_lib_download_all), onClick = {
                        runCatching { MusicDownloads.downloadAll(list.filter { it.localUri.isNullOrBlank() && it.videoId !in saved }) }
                    })
                }
                MuiActionRound(Icons.Filled.Search, stringResource(R.string.music_lib_search), selected = query.isNotBlank(), onClick = { searching = true })
                MuiActionRound(Icons.Filled.SwapVert, stringResource(R.string.music_lib_sort), onClick = {
                    sort = SongSort.entries[(sort.ordinal + 1) % SongSort.entries.size]
                })
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SongFilter.entries.forEach { f ->
                    MuiPill(stringResource(f.label), selected = filter == f, height = 36.dp, onClick = { filter = f })
                }
                Spacer(Modifier.weight(1f))
                MuiText(stringResource(R.string.music_lib_sorted_by, stringResource(sort.label)), size = 14, color = Mui.Dim)
            }
            if (list.isEmpty()) MuiText(stringResource(R.string.music_lib_no_match), size = 14, color = Mui.Dim)
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).muiGlowRoom(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = muiGlowPadding(bottom = 24.dp),
            ) {
                itemsIndexed(list, key = { i, s -> s.videoId + "#" + i }) { i, s ->
                    MusicTrackRow(
                        song = s,
                        index = i,
                        isCurrent = playback.song?.videoId == s.videoId,
                        isPlaying = playback.isPlaying && playback.song?.videoId == s.videoId,
                        onClick = { onPlay(list, i) },
                        trailing = {
                            if (s.videoId in saved) MuiText("✓", size = 14, color = Mui.accent, strong = true)
                            Badge(isYoutube(s))
                        },
                    )
                }
            }
        }
    }
    // Its own window: this page sits inside Music's layout, which has no room for a full-screen prompt.
    if (searching) androidx.compose.ui.window.Dialog(
        onDismissRequest = { searching = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        MuiTextPrompt(
            title = stringResource(R.string.music_lib_search),
            initial = query,
            onDone = { query = it; searching = false },
            onClose = { searching = false },
        )
    }
}
