/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.music

import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRound
import com.nuvio.tv.livetv.mui.MuiConfirmDialog
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.MuiProgress
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.ondemand.VodDownload
import com.nuvio.tv.livetv.ondemand.VodDownloadStatus
import com.nuvio.tv.livetv.ondemand.fraction
import com.nuvio.tv.livetv.ondemand.vodDownloads
import com.nuvio.tv.livetv.record.RecordingStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/*
 * The Downloads page's Music tab (board T1): downloaded songs as album lines on the left (songs with no album
 * together under "Single songs"), and on the right the highlighted album: its cover, Play, Shuffle, Download the
 * rest, Move To and Remove, then its songs in two columns. Songs not saved yet show grey (the album's full list
 * comes from YouTube Music while Music is running). OK on a saved song plays the album from it; OK on a grey one
 * downloads it; hold OK opens the song's menu.
 */

/** The song a Music download was saved from (title, artist, album, ids), so it plays and opens like the original. */
internal fun songOfDownload(d: VodDownload): Song {
    val parsed = runCatching {
        val json = JSONObject(d.songData ?: return@runCatching null)
        val id = json.optString("videoId").takeIf { it.isNotBlank() } ?: return@runCatching null
        fun opt(name: String) = if (json.isNull(name)) null else json.optString(name).takeIf { it.isNotBlank() }
        Song(
            videoId = id,
            title = json.optString("title", id),
            artist = json.optString("artist"),
            thumbnailUrl = opt("thumbnailUrl"),
            durationText = opt("durationText"),
            artistId = opt("artistId"),
            albumId = opt("albumId"),
            albumName = opt("albumName"),
            isVideo = json.optBoolean("isVideo", false),
            isPodcast = json.optBoolean("isPodcast", false),
        )
    }.getOrNull()
    return parsed ?: Song(
        videoId = d.videoId.orEmpty(), title = d.show.ifBlank { d.title }, artist = d.artist,
        thumbnailUrl = d.poster, albumId = d.albumId, albumName = d.album.ifBlank { null },
    )
}

/** Music is open (its engine is running): album lists can be read and songs downloaded. */
internal val musicLive: Boolean get() = MusicRuntime.current != null

private class SongGroup(
    val key: String,
    val title: String,
    val artist: String,
    val albumId: String?,
    val singles: Boolean,
    val songs: List<VodDownload>,
    /** A podcast: its episodes, listed under Podcasts. */
    val podcast: Boolean = false,
) {
    val cover: String? get() = songs.firstNotNullOfOrNull { it.poster }
    val newest: Long get() = songs.maxOf { it.addedMs }
}

private fun groupSongs(list: List<VodDownload>): List<SongGroup> {
    val (withAlbum, single) = list.partition { !it.albumId.isNullOrBlank() || it.album.isNotBlank() }
    val albums = withAlbum.groupBy { it.albumId?.takeIf { id -> id.isNotBlank() } ?: it.album.trim().lowercase() }
        .map { (key, songs) ->
            val first = songs.first()
            SongGroup("album:$key", first.album.ifBlank { first.show }, first.artist, first.albumId?.takeIf { it.isNotBlank() }, false, songs.sortedBy { it.addedMs })
        }
        .sortedByDescending { it.newest }
    val singles = if (single.isEmpty()) emptyList() else listOf(SongGroup("singles", "", "", null, true, single.sortedByDescending { it.addedMs }))
    return albums + singles
}

/** A download of a podcast episode; reads only what it needs of [VodDownload.songData], as the list can be long. */
private fun MusicPodcasts.State.isPodcast(d: VodDownload): Boolean = isPodcast(
    Song(videoId = d.videoId.orEmpty(), title = "", artist = d.artist, thumbnailUrl = null, isPodcast = d.songData?.contains("\"isPodcast\":true") == true),
)

private fun groupPodcasts(list: List<VodDownload>): List<SongGroup> = list.groupBy { it.artist.trim().lowercase() }
    .map { (key, songs) -> SongGroup("pod:$key", songs.first().artist.trim(), "", null, false, songs, podcast = true) }
    .sortedByDescending { it.newest }

private class TrackRow(val song: Song, val saved: VodDownload?)

@Composable
internal fun MuiDownloadsMusic(
    songs: List<VodDownload>,
    profile: Int,
    offline: Set<String>,
    firstRequester: FocusRequester,
    onPlay: (List<Song>, Int) -> Unit,
    onMove: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    remember(profile) { MusicPodcasts.init(context, profile); profile }
    val pods by MusicPodcasts.state.collectAsState()
    val (episodes, music) = remember(songs, pods.songs, pods.shows, pods.labelled) { songs.partition { pods.isPodcast(it) } }
    val albums = remember(music) { groupSongs(music) }
    val shows = remember(episodes) { groupPodcasts(episodes) }
    val groups = remember(albums, shows) { albums + shows }
    if (groups.isEmpty()) return
    var shownKey by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = groups.firstOrNull { it.key == shownKey } ?: groups.first()
    val rowReqs = remember { HashMap<String, FocusRequester>() }
    val firstTrack = remember { FocusRequester() }
    val singlesName = stringResource(R.string.dl_music_singles)
    val active = songs.filter { it.status == VodDownloadStatus.DOWNLOADING || it.status == VodDownloadStatus.QUEUED }

    Row(Modifier.fillMaxSize().padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        LazyColumn(
            Modifier.width(380.dp).fillMaxHeight().muiGlowRoom()
                .focusProperties { enter = { rowReqs[shown.key] ?: FocusRequester.Default } }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = muiGlowPadding(bottom = 24.dp),
        ) {
            if (active.isNotEmpty()) item(key = "active") {
                val now = active.firstOrNull { it.status == VodDownloadStatus.DOWNLOADING } ?: active.first()
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Mui.Card).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MuiText(stringResource(R.string.dl_music_downloading, active.size), size = 14, strong = true, modifier = Modifier.weight(1f))
                        MuiText(now.show.ifBlank { now.title }, size = 13, color = Mui.Dim, modifier = Modifier.weight(1f, fill = false))
                    }
                    MuiProgress(now.fraction(), Modifier.fillMaxWidth(), height = 4.dp)
                }
            }
            @Composable
            fun GroupLine(g: SongGroup) {
                val req = remember { FocusRequester() }
                DisposableEffect(g.key) {
                    rowReqs[g.key] = req
                    onDispose { if (rowReqs[g.key] === req) rowReqs.remove(g.key) }
                }
                val size = g.songs.filter { it.status == VodDownloadStatus.COMPLETE }.sumOf { it.bytes }
                val sub = if (g.podcast) {
                    val left = g.songs.count { it.status == VodDownloadStatus.COMPLETE && !pods.played(it.videoId.orEmpty()) }
                    listOfNotNull(
                        pluralStringResource(R.plurals.pod_episodes, g.songs.size, g.songs.size),
                        left.takeIf { it > 0 }?.let { stringResource(R.string.pod_to_play, it) },
                    ).joinToString(" · ")
                } else listOfNotNull(
                    g.artist.takeIf { it.isNotBlank() },
                    pluralStringResource(R.plurals.dl_music_song_count, g.songs.size, g.songs.size),
                    size.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                ).joinToString(" · ")
                MuiFocusBox(
                    modifier = Modifier.fillMaxWidth().then(if (g.key == groups.first().key) Modifier.focusRequester(firstRequester) else Modifier),
                    shape = RoundedCornerShape(14.dp),
                    scale = 1f,
                    requester = req,
                    onFocusChange = { if (it) shownKey = g.key },
                    onClick = { runCatching { firstTrack.requestFocus() } },
                ) { focused ->
                    Row(
                        Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (focused || g.key == shown.key) Mui.Raised else Mui.Card).padding(horizontal = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MusicArtwork(url = g.cover, modifier = Modifier.size(58.dp), cornerRadius = 8.dp, iconSize = 22.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            MuiText(if (g.singles) singlesName else g.title, size = 15, strong = true)
                            MuiText(sub, size = 13, color = Mui.Dim)
                        }
                    }
                }
            }
            if (albums.isNotEmpty()) item(key = "songs-head") {
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    MuiText(stringResource(R.string.dl_music_songs_label), size = 21, strong = true)
                    MuiText(music.size.toString(), size = 14, color = Mui.Dim, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    val ready = music.filter { it.status == VodDownloadStatus.COMPLETE && it.id !in offline }
                    if (ready.size > 1) MuiPill(
                        stringResource(R.string.pod_shuffle_all), selected = false, vector = Icons.Filled.Shuffle, height = 42.dp, size = 15,
                        onClick = { onPlay(ready.shuffled().map(::songOfDownload), 0) },
                    )
                }
            }
            items(albums, key = { it.key }) { GroupLine(it) }
            if (shows.isNotEmpty()) item(key = "podcasts-head") {
                Row(Modifier.fillMaxWidth().padding(top = if (albums.isEmpty()) 0.dp else 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    MuiText(stringResource(R.string.pod_title), size = 21, strong = true)
                    MuiText(pluralStringResource(R.plurals.pod_shows, shows.size, shows.size), size = 14, color = Mui.Dim, modifier = Modifier.padding(start = 8.dp))
                }
            }
            items(shows, key = { it.key }) { GroupLine(it) }
        }
        if (shown.podcast) PodcastShowCard(
            show = shown.title.ifBlank { stringResource(R.string.pod_label) },
            songs = shown.songs,
            profile = profile,
            offline = offline,
            firstTrack = firstTrack,
            backToList = { rowReqs[shown.key] },
            onPlay = onPlay,
            onMove = onMove,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        ) else MusicGroupCard(
            group = shown,
            groupName = if (shown.singles) singlesName else shown.title,
            profile = profile,
            offline = offline,
            firstTrack = firstTrack,
            backToList = { rowReqs[shown.key] },
            onPlay = onPlay,
            onMove = onMove,
            modifier = Modifier.weight(1f).fillMaxHeight(),
        )
    }
}

@Composable
private fun MusicGroupCard(
    group: SongGroup,
    groupName: String,
    profile: Int,
    offline: Set<String>,
    firstTrack: FocusRequester,
    backToList: () -> FocusRequester?,
    onPlay: (List<Song>, Int) -> Unit,
    onMove: (List<String>) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val live = musicLive
    // The album's whole list from YouTube Music, so songs not saved yet show (only while Music is running).
    val tracks by produceState<List<Song>?>(null, group.key, live) {
        value = null
        val id = group.albumId ?: return@produceState
        if (!live) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching { YtMusicRepository.browseSongs(id).getOrNull()?.songs }.getOrNull()
        }?.filter { it.videoId.isNotBlank() }?.map { s ->
            s.copy(albumId = s.albumId ?: id, albumName = s.albumName ?: group.title, thumbnailUrl = s.thumbnailUrl ?: group.cover)
        }?.takeIf { it.isNotEmpty() }
    }
    val rows = remember(group.songs, tracks) {
        val byId = group.songs.associateBy { it.videoId }
        val byTitle = group.songs.associateBy { it.show.trim().lowercase() }
        val list = tracks
        if (list == null) group.songs.map { TrackRow(songOfDownload(it), it) }
        else {
            val used = HashSet<String>()
            val matched = list.map { t ->
                val saved = byId[t.videoId] ?: byTitle[t.title.trim().lowercase()]
                saved?.let { used += it.id }
                TrackRow(t, saved)
            }
            matched + group.songs.filter { it.id !in used }.map { TrackRow(songOfDownload(it), it) }
        }
    }
    val readySongs = rows.mapNotNull { r -> r.saved?.takeIf { it.status == VodDownloadStatus.COMPLETE && it.id !in offline }?.let { songOfDownload(it) } }
    val missing = rows.filter { it.saved == null }.map { it.song }
    val completeIds = group.songs.filter { it.status == VodDownloadStatus.COMPLETE }.map { it.id }
    val bytes = group.songs.filter { it.status == VodDownloadStatus.COMPLETE }.sumOf { it.bytes }
    var confirmRemove by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Song?>(null) }
    // The list's way in is its first row on screen: one scrolled away isn't there to take the highlight.
    val listState = remember(group.key) { LazyGridState() }
    val entry by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex } }
    val buttonReq = remember(group.key) { FocusRequester() }
    val where = group.songs.firstNotNullOfOrNull { it.folderLabel.takeIf { l -> l.isNotBlank() } }

    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Mui.Card).padding(22.dp)
            .focusProperties {
                enter = { if (rows.isNotEmpty()) firstTrack else buttonReq }
                exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Left) backToList() ?: FocusRequester.Default else FocusRequester.Default }
            }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
            MusicArtwork(url = group.cover, modifier = Modifier.size(180.dp), cornerRadius = 12.dp, artworkPx = 600)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MuiText(
                    stringResource(if (group.singles) R.string.dl_music_songs_label else R.string.dl_music_album).uppercase(),
                    size = 13, strong = true, color = Mui.Dim,
                )
                MuiText(groupName, size = 30, strong = true, maxLines = 2)
                MuiText(
                    listOfNotNull(
                        group.artist.takeIf { it.isNotBlank() },
                        tracks?.let { stringResource(R.string.dl_music_saved_of, completeIds.size, rows.size) }
                            ?: pluralStringResource(R.plurals.dl_music_song_count, group.songs.size, group.songs.size),
                        bytes.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                    ).joinToString(" · "),
                    size = 15, color = Mui.Text.copy(alpha = 0.8f),
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    var first = true
                    fun req(): FocusRequester? = if (first) { first = false; buttonReq } else null
                    if (readySongs.isNotEmpty()) {
                        MuiActionRound(Icons.Filled.PlayArrow, stringResource(R.string.iptv_od_play), requester = req(), onClick = { onPlay(readySongs, 0) })
                        if (readySongs.size > 1) MuiActionRound(Icons.Filled.Shuffle, stringResource(R.string.dl_music_shuffle), requester = req(), onClick = { onPlay(readySongs.shuffled(), 0) })
                    }
                    if (live && missing.isNotEmpty()) MuiActionRound(
                        Icons.Filled.Download, stringResource(R.string.dl_music_download_rest, missing.size), requester = req(),
                        onClick = { runCatching { MusicDownloads.downloadAll(missing) } },
                    )
                    if (completeIds.isNotEmpty()) MuiActionRound(
                        Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_to), requester = req(),
                        onClick = { onMove(completeIds) },
                    )
                    MuiActionRound(Icons.Filled.Delete, stringResource(R.string.iptv_od_remove_download), requester = req(), onClick = { confirmRemove = true })
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth().muiGlowRoom(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(4.dp),
        ) {
            itemsIndexed(rows, key = { i, r -> (r.saved?.id ?: r.song.videoId) + "#" + i }) { i, r ->
                val saved = r.saved
                val complete = saved?.status == VodDownloadStatus.COMPLETE && saved.id !in offline
                val downloading = saved != null && (saved.status == VodDownloadStatus.DOWNLOADING || saved.status == VodDownloadStatus.QUEUED)
                val failed = saved?.status == VodDownloadStatus.FAILED
                MuiFocusBox(
                    modifier = Modifier.fillMaxWidth().then(if (i == entry) Modifier.focusRequester(firstTrack) else Modifier),
                    shape = RoundedCornerShape(10.dp),
                    scale = 1f,
                    // Hold OK: the song's menu (a shorter one while Music isn't running).
                    onLong = { menuFor = r.song },
                    onClick = {
                        when {
                            complete -> onPlay(readySongs, readySongs.indexOfFirst { it.videoId == saved!!.videoId }.coerceAtLeast(0))
                            failed && live -> runCatching { MusicDownloads.download(r.song) }
                            saved == null && live -> runCatching { MusicDownloads.download(r.song) }
                            else -> Unit
                        }
                    },
                ) { focused ->
                    Row(
                        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (focused) Mui.Raised else Color.Transparent).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val tint = if (complete || downloading) Mui.Text else Mui.Dim
                        MuiText((i + 1).toString(), size = 14, color = Mui.Dim, modifier = Modifier.width(22.dp))
                        MuiText(r.song.title, size = 15, color = tint, modifier = Modifier.weight(1f))
                        r.song.durationText?.takeIf { it.isNotBlank() }?.let { MuiText(it, size = 13, color = Mui.Dim) }
                        Box(Modifier.width(36.dp), contentAlignment = Alignment.CenterEnd) {
                            when {
                                complete -> MuiText("✓", size = 13, color = Mui.accent, strong = true)
                                downloading -> MuiText("${(saved!!.fraction() * 100).toInt()}%", size = 12, color = Mui.Dim)
                                failed -> MuiText("!", size = 13, color = Mui.Live, strong = true)
                            }
                        }
                    }
                }
            }
        }
        MuiText(
            listOfNotNull(where, stringResource(R.string.dl_music_hint)).joinToString(" · "),
            size = 13, color = Mui.Dim, maxLines = 2,
        )
    }

    menuFor?.let { song ->
        val at = readySongs.indexOfFirst { it.videoId == song.videoId }
        if (!live) DownloadedSongMenu(
            song,
            known = group.songs.filter { it.artist.trim().equals(song.artist.trim(), ignoreCase = true) }.mapNotNull { it.videoId },
            onPlay = if (at >= 0) ({ onPlay(readySongs, at) }) else null,
            onRemove = null,
            onClose = { menuFor = null },
        ) else MusicSongMenu(
            song,
            onPlay = {
                // Not saved yet: play it from YouTube Music.
                if (at >= 0) onPlay(readySongs, at) else onPlay(listOf(song), 0)
            },
            onClose = { menuFor = null },
        )
    }
    if (confirmRemove) androidx.compose.ui.window.Dialog(
        onDismissRequest = { confirmRemove = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        MuiConfirmDialog(
            title = stringResource(R.string.iptv_od_remove_download),
            message = if (group.songs.size > 1) stringResource(R.string.music_dl_remove_album, group.songs.size, groupName) else groupName,
            confirmLabel = stringResource(R.string.iptv_od_remove_download),
            onConfirm = {
                confirmRemove = false
                val ids = group.songs.map { it.id }
                scope.launch { ids.forEach { vodDownloads(app).remove(profile, it) } }
            },
            onClose = { confirmRemove = false },
        )
    }
}
