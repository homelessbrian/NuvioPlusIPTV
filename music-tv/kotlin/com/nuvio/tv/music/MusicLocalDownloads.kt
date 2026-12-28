/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRound
import com.nuvio.tv.livetv.mui.MuiConfirmDialog
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.MuiProgress
import com.nuvio.tv.livetv.ondemand.PlaylistDownloadFolderPicker
import com.nuvio.tv.livetv.ondemand.activeDownloadProfile
import com.nuvio.tv.livetv.ondemand.vodDownloads
import com.nuvio.tv.livetv.record.RecordingStorage
import kotlinx.coroutines.launch

/** One line of the Downloaded group: an album (its downloaded songs together) or a song on its own. */
private sealed interface Downloaded {
    val key: String
    val songs: List<MusicDownloadItem>
    val newest: Long get() = songs.maxOf { it.file?.addedMs ?: 0L }
}

private data class DownloadedAlbum(
    override val key: String,
    val name: String,
    val artist: String,
    override val songs: List<MusicDownloadItem>,
    /** A podcast: its episodes, listed under Podcasts. */
    val podcast: Boolean = false,
) : Downloaded

private data class DownloadedSong(val item: MusicDownloadItem) : Downloaded {
    override val key: String get() = "song:" + item.videoId
    override val songs: List<MusicDownloadItem> get() = listOf(item)
}

/** Songs that share an album (by its id, else its name) go together; songs with no album stay on their own. */
private fun groupDownloaded(items: List<MusicDownloadItem>): List<Downloaded> {
    val (withAlbum, single) = items.partition { !it.song.albumId.isNullOrBlank() || !it.song.albumName.isNullOrBlank() }
    val albums = withAlbum.groupBy { it.song.albumId?.takeIf { id -> id.isNotBlank() } ?: it.song.albumName.orEmpty().trim().lowercase() }
        .map { (key, songs) ->
            val first = songs.first().song
            DownloadedAlbum("album:$key", first.albumName.orEmpty().ifBlank { first.title }, first.artist, songs)
        }
    return (albums + single.map { DownloadedSong(it) }).sortedByDescending { it.newest }
}

/** Podcast episodes by show, the show with the newest download first. */
private fun groupShows(items: List<MusicDownloadItem>): List<DownloadedAlbum> = items.groupBy { MusicPodcasts.showKey(it.song) }
    .map { (key, songs) -> DownloadedAlbum("pod:$key", MusicPodcasts.showOf(songs.first().song), "", songs, podcast = true) }
    .sortedByDescending { it.newest }

/**
 * Music › Local's Downloaded group: downloaded songs, an album's songs under one album line (OK opens it), with the
 * highlighted album or song's card on the right (Play, Move To, Remove). Hold OK on a song: its menu.
 */
@Composable
internal fun LocalDownloadedSection(onPlay: (List<Song>, Int) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by MusicDownloads.state.collectAsState()
    val items = state.items
    if (items.isEmpty()) return
    val pods by MusicPodcasts.state.collectAsState()
    val (episodes, music) = remember(items, pods.songs, pods.shows, pods.labelled) { items.partition { pods.isPodcast(it.song) } }
    val albums = remember(music) { groupDownloaded(music) }
    val shows = remember(episodes) { groupShows(episodes) }
    val groups = remember(albums, shows) { albums + shows }
    var openAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var shownKey by rememberSaveable { mutableStateOf<String?>(null) }
    val shown = groups.firstOrNull { it.key == shownKey }
        ?: groups.flatMap { g -> if (g is DownloadedAlbum) g.songs.map { DownloadedSong(it) } else emptyList() }.firstOrNull { it.key == shownKey }
        ?: groups.first()
    val totalBytes = music.filter { it.status == MusicDownloadStatus.COMPLETE }.sumOf { it.totalBytes }

    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Download, contentDescription = null, tint = Mui.accent, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.music_dl_downloaded), color = MusicPalette.text,
                    fontFamily = MusicDisplay, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                )
                Text(
                    listOfNotNull(
                        pluralStringResource(R.plurals.music_dl_songs, music.size, music.size),
                        totalBytes.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                    ).joinToString(" · "),
                    color = MusicPalette.textMuted, fontSize = 12.sp, modifier = Modifier.weight(1f),
                )
                val ready = music.filter { it.status == MusicDownloadStatus.COMPLETE }
                if (ready.size > 1) MuiPill(
                    stringResource(R.string.pod_shuffle_all), selected = false, vector = Icons.Default.Shuffle, height = 40.dp, size = 14,
                    onClick = { onPlay(ready.shuffled().map { it.song }, 0) },
                )
            }
            groups.forEach { g ->
                if (g === shows.firstOrNull()) Row(
                    Modifier.padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(R.string.pod_title), color = MusicPalette.text,
                        fontFamily = MusicDisplay, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        listOfNotNull(
                            pluralStringResource(R.plurals.pod_shows, shows.size, shows.size),
                            pluralStringResource(R.plurals.pod_episodes, episodes.size, episodes.size),
                            episodes.sumOf { it.totalBytes }.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                        ).joinToString(" · "),
                        color = MusicPalette.textMuted, fontSize = 12.sp,
                    )
                }
                when (g) {
                    is DownloadedAlbum -> {
                        val expanded = openAlbum == g.key
                        DownloadedLine(
                            cover = g.songs.firstOrNull()?.song?.thumbnailUrl,
                            title = g.name.ifBlank { stringResource(R.string.pod_label) },
                            sub = if (g.podcast) podcastSub(pods, g.songs) else listOfNotNull(g.artist.takeIf { it.isNotBlank() }, pluralStringResource(R.plurals.music_dl_songs, g.songs.size, g.songs.size)).joinToString(" · "),
                            end = sizeOf(context, g.songs),
                            icon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            onFocus = { shownKey = g.key },
                            onClick = { openAlbum = if (expanded) null else g.key },
                        )
                        if (expanded) g.songs.forEach { item ->
                            DownloadedSongLine(item, indent = true, onFocus = { shownKey = "song:" + item.videoId }) {
                                playSongs(g.songs, item, onPlay)
                            }
                        }
                    }
                    is DownloadedSong -> DownloadedSongLine(g.item, indent = false, onFocus = { shownKey = g.key }) {
                        playSongs(listOf(g.item), g.item, onPlay)
                    }
                }
            }
        }
        DownloadedCard(shown, onPlay, Modifier.width(330.dp))
    }
}

/** "2 episodes · 1 to play". */
@Composable
private fun podcastSub(pods: MusicPodcasts.State, songs: List<MusicDownloadItem>): String {
    val left = songs.count { it.status == MusicDownloadStatus.COMPLETE && !pods.played(it.videoId) }
    return listOfNotNull(
        pluralStringResource(R.plurals.pod_episodes, songs.size, songs.size),
        left.takeIf { it > 0 }?.let { stringResource(R.string.pod_to_play, it) },
    ).joinToString(" · ")
}

/** Plays the saved songs of [list] in order, starting at [from] (songs still downloading are left out). */
private fun playSongs(list: List<MusicDownloadItem>, from: MusicDownloadItem, onPlay: (List<Song>, Int) -> Unit) {
    val ready = list.filter { it.status == MusicDownloadStatus.COMPLETE }
    if (ready.isEmpty()) return
    onPlay(ready.map { it.song }, ready.indexOfFirst { it.videoId == from.videoId }.coerceAtLeast(0))
}

private fun sizeOf(context: android.content.Context, songs: List<MusicDownloadItem>): String {
    val active = songs.firstOrNull { it.status == MusicDownloadStatus.DOWNLOADING || it.status == MusicDownloadStatus.QUEUED }
    if (active != null) return context.getString(R.string.music_dl_downloading_pct, (active.progress * 100).toInt())
    if (songs.any { it.status == MusicDownloadStatus.FAILED }) return context.getString(R.string.iptv_od_download_failed)
    val bytes = songs.sumOf { it.totalBytes }
    return if (bytes > 0) RecordingStorage.sizeLabel(context, bytes) else ""
}

@Composable
private fun DownloadedSongLine(item: MusicDownloadItem, indent: Boolean, onFocus: () -> Unit, onClick: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hold = remember { MusicHold() }
    val pods by MusicPodcasts.state.collectAsState()
    val podcast = pods.isPodcast(item.song)
    DownloadedLine(
        cover = item.song.thumbnailUrl,
        title = item.song.title,
        progress = if (podcast) pods.started(item.videoId)?.fraction else null,
        icon = if (podcast && pods.played(item.videoId)) Icons.Default.CheckCircle else null,
        sub = if (podcast) podcastLine(pods, item.song) else listOfNotNull(item.song.artist.takeIf { it.isNotBlank() }, item.song.durationText?.takeIf { it.isNotBlank() }).joinToString(" · "),
        end = sizeOf(context, listOf(item)),
        indent = indent,
        onFocus = onFocus,
        onClick = onClick,
        onKey = { e -> hold.onKey(e, scope) { menu = true } },
    )
    if (menu) MusicSongMenu(item.song, onPlay = onClick, onClose = { menu = false })
}

@Composable
private fun DownloadedLine(
    cover: String?,
    title: String,
    sub: String,
    end: String,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    indent: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onKey: ((androidx.compose.ui.input.key.KeyEvent) -> Boolean)? = null,
    /** A podcast episode you're part way through. */
    progress: Float? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().padding(start = if (indent) 36.dp else 0.dp).height(58.dp)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .then(if (onKey != null) Modifier.onPreviewKeyEvent { onKey(it) } else Modifier)
            .clickable(onClick = onClick)
            .clip(shape)
            .background(if (focused) MusicPalette.surfaceFocused else Color.Transparent)
            .border(2.dp, if (focused) Mui.accent else Color.Transparent, shape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MusicArtwork(url = cover, modifier = Modifier.size(40.dp), cornerRadius = 7.dp, iconSize = 18.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = MusicPalette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (progress != null) MuiProgress(progress, Modifier.fillMaxWidth().padding(vertical = 3.dp), height = 3.dp)
            if (sub.isNotBlank()) Text(sub, color = MusicPalette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (end.isNotBlank()) Text(end, color = MusicPalette.textMuted, fontSize = 12.sp)
        if (icon != null) Icon(icon, contentDescription = null, tint = MusicPalette.textSecondary, modifier = Modifier.size(20.dp))
    }
}

/** The highlighted album or song: its cover and facts, then Play, Move To and Remove. */
@Composable
private fun DownloadedCard(shown: Downloaded, onPlay: (List<Song>, Int) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val profile = activeDownloadProfile()
    var moving by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    val songs = shown.songs
    val first = songs.first()
    val complete = songs.filter { it.status == MusicDownloadStatus.COMPLETE }
    // Older downloads live in Music's own store on this TV and can't be moved; songs saved as files can.
    val movable = complete.mapNotNull { it.file?.id }
    val title = if (shown is DownloadedAlbum) shown.name.ifBlank { stringResource(R.string.pod_label) } else first.song.title
    val show = (shown as? DownloadedAlbum)?.podcast == true
    val pods by MusicPodcasts.state.collectAsState()
    val where = songs.firstNotNullOfOrNull { it.file?.folderLabel?.takeIf { l -> l.isNotBlank() } }
        ?: stringResource(R.string.music_dl_on_this_tv)
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(MusicPalette.surface).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MusicArtwork(url = first.song.thumbnailUrl, modifier = Modifier.fillMaxWidth().aspectRatio(1f), cornerRadius = 12.dp, artworkPx = 1200)
        Text(title, color = MusicPalette.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            if (show) stringResource(R.string.pod_label) else listOfNotNull(first.song.artist.takeIf { it.isNotBlank() }, first.song.albumName?.takeIf { shown !is DownloadedAlbum && it.isNotBlank() }).joinToString(" · "),
            color = MusicPalette.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            listOfNotNull(
                if (show) podcastSub(pods, songs)
                else if (shown is DownloadedAlbum) pluralStringResource(R.plurals.music_dl_songs, songs.size, songs.size) else first.song.durationText,
                sizeOf(context, songs).takeIf { it.isNotBlank() },
            ).joinToString(" · "),
            color = MusicPalette.textMuted, fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (complete.isNotEmpty()) MuiActionRound(Icons.Default.PlayArrow, stringResource(R.string.iptv_od_play), onClick = {
                val list = complete.map { it.song }
                onPlay(list, if (show) nextEpisode(pods, list) else 0)
            })
            if (movable.isNotEmpty() && profile != null) MuiActionRound(
                Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_to), onClick = { moving = true },
            )
            MuiActionRound(Icons.Default.Delete, stringResource(R.string.iptv_od_remove_download), onClick = { confirmRemove = true })
        }
        Text(where, color = MusicPalette.textMuted, fontSize = 12.sp)
    }
    if (moving && profile != null) PlaylistDownloadFolderPicker(
        profile = profile,
        onChosen = { moving = false },
        onDismiss = { moving = false },
        onPicked = { target ->
            moving = false
            scope.launch {
                val problem = vodDownloads(app).startMove(profile, movable, target)
                if (problem != null) Toast.makeText(app, problem, Toast.LENGTH_LONG).show()
            }
        },
    )
    // Its own window: the card sits inside the Local tab's list, which has no room for a full-screen pop-up.
    if (confirmRemove) androidx.compose.ui.window.Dialog(
        onDismissRequest = { confirmRemove = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        MuiConfirmDialog(
            title = stringResource(R.string.iptv_od_remove_download),
            message = if (show) title + " · " + pluralStringResource(R.plurals.pod_episodes, songs.size, songs.size)
            else if (shown is DownloadedAlbum) stringResource(R.string.music_dl_remove_album, songs.size, title) else title,
            confirmLabel = stringResource(R.string.iptv_od_remove_download),
            onConfirm = { confirmRemove = false; songs.forEach { MusicDownloads.remove(it.videoId) } },
            onClose = { confirmRemove = false },
        )
    }
}
