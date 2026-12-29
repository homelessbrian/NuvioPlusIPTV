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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.Mui
import com.nuvio.tv.livetv.mui.MuiActionRound
import com.nuvio.tv.livetv.mui.MuiConfirmDialog
import com.nuvio.tv.livetv.mui.MuiDialogButtons
import com.nuvio.tv.livetv.mui.MuiDialogFrame
import com.nuvio.tv.livetv.mui.MuiFocusBox
import com.nuvio.tv.livetv.mui.MuiPill
import com.nuvio.tv.livetv.mui.MuiProgress
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.muiGlowPadding
import com.nuvio.tv.livetv.mui.muiGlowRoom
import com.nuvio.tv.livetv.mui.muiTakeFocus
import com.nuvio.tv.livetv.ondemand.VodDownload
import com.nuvio.tv.livetv.ondemand.VodDownloadStatus
import com.nuvio.tv.livetv.ondemand.fraction
import com.nuvio.tv.livetv.ondemand.vodDownloads
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.youtube.NuTubeSheet
import com.nuvio.tv.youtube.NuTubeSheetRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Mark everything from <show>?": this one alone, or the whole show (its new episodes too). */
@Composable
internal fun MarkPodcastDialog(song: Song, podcast: Boolean, known: Collection<String>, onClose: () -> Unit) {
    val one = remember { FocusRequester() }
    fun mark(all: Boolean) {
        MusicPodcasts.mark(song, podcast, wholeShow = all, known = known)
        onClose()
    }
    LaunchedEffect(Unit) { muiTakeFocus(one) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MuiDialogFrame(
            title = stringResource(R.string.pod_mark_all_title, MusicPodcasts.showOf(song)),
            subtitle = if (known.size > 1) stringResource(R.string.pod_mark_all_count, known.size) else stringResource(R.string.pod_mark_all_new),
            onClose = onClose,
        ) {
            MuiDialogButtons {
                MuiPill(stringResource(R.string.pod_only_this), selected = false, requester = one, onClick = { mark(false) })
                MuiPill(stringResource(R.string.pod_whole_show), selected = true, onClick = { mark(true) })
            }
        }
    }
}

/**
 * The podcast rows of a song's menu: Play from start, Mark as played, and Mark as podcast (or as music).
 * [onAsk] opens [MarkPodcastDialog]; a song with no show is marked right away.
 */
@Composable
internal fun PodcastMenuRows(
    song: Song,
    onPlay: () -> Unit,
    onAsk: (podcast: Boolean) -> Unit,
    onClose: () -> Unit,
    /** Takes the highlight when nothing stands above these rows. */
    requester: FocusRequester? = null,
    canPlay: Boolean = true,
) {
    val pods by MusicPodcasts.state.collectAsState()
    val podcast = pods.isPodcast(song)
    if (podcast) {
        val played = pods.played(song.videoId)
        if (pods.started(song.videoId) != null && canPlay) NuTubeSheetRow(stringResource(R.string.pod_play_from_start), onClick = {
            onClose()
            MusicPodcasts.forget(song.videoId)
            onPlay()
        })
        NuTubeSheetRow(stringResource(if (played) R.string.pod_mark_unplayed else R.string.pod_mark_played), onClick = {
            MusicPodcasts.setPlayed(song.videoId, !played)
            onClose()
        })
    }
    NuTubeSheetRow(
        stringResource(if (podcast) R.string.pod_mark_music else R.string.pod_mark_podcast),
        value = if (podcast) null else stringResource(R.string.pod_mark_podcast_sub),
        requester = requester,
        onClick = {
            if (MusicPodcasts.showOf(song).isNotEmpty()) onAsk(!podcast)
            else {
                MusicPodcasts.mark(song, !podcast, wholeShow = false)
                onClose()
            }
        },
    )
}

/** Hold OK on a downloaded song or episode in the Downloads page: works without Music running. */
@Composable
internal fun DownloadedSongMenu(
    song: Song,
    known: Collection<String>,
    onPlay: (() -> Unit)?,
    onRemove: (() -> Unit)?,
    onClose: () -> Unit,
) {
    var ask by remember { mutableStateOf<Boolean?>(null) }
    ask?.let { podcast ->
        MarkPodcastDialog(song, podcast, known, onClose)
        return
    }
    val pods by MusicPodcasts.state.collectAsState()
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NuTubeSheet(title = song.title, subtitle = song.artist, onClose = onClose) { first ->
            if (onPlay != null) NuTubeSheetRow(
                stringResource(if (pods.isPodcast(song) && pods.started(song.videoId) != null) R.string.pod_resume else R.string.iptv_od_play),
                requester = first, onClick = { onClose(); onPlay() },
            )
            PodcastMenuRows(
                song, onPlay = { onPlay?.invoke() }, onAsk = { ask = it }, onClose = onClose,
                requester = if (onPlay == null) first else null, canPlay = onPlay != null,
            )
            if (onRemove != null) NuTubeSheetRow(
                stringResource(R.string.iptv_od_remove_download),
                onClick = { onClose(); onRemove() },
            )
        }
    }
}

/** "37 min left", "Played", or the episode's length. */
@Composable
internal fun podcastLine(pods: MusicPodcasts.State, song: Song): String {
    val spot = pods.started(song.videoId)
    return when {
        pods.played(song.videoId) -> stringResource(R.string.pod_played)
        spot != null && spot.durationMs > 0L -> stringResource(R.string.pod_min_left, spot.minutesLeft)
        else -> song.durationText.orEmpty()
    }
}

/** The one to play next: an episode already begun, else the first not played, else the first. */
internal fun nextEpisode(pods: MusicPodcasts.State, ready: List<Song>): Int {
    val begun = ready.withIndex().filter { pods.started(it.value.videoId) != null }.maxByOrNull { pods.spots[it.value.videoId]?.atMs ?: 0L }
    return begun?.index ?: ready.indexOfFirst { !pods.played(it.videoId) }.coerceAtLeast(0)
}

private class EpisodeRow(val song: Song, val saved: VodDownload?)

/**
 * The highlighted show on the Downloads page's Music tab: its cover and buttons, then its episodes with how far
 * you got in each. While Music runs, the show's other episodes are listed too, grey: OK downloads one.
 */
@Composable
internal fun PodcastShowCard(
    show: String,
    songs: List<VodDownload>,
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
    val pods by MusicPodcasts.state.collectAsState()
    val live = musicLive
    val cover = songs.firstNotNullOfOrNull { it.poster }
    val listed by produceState<List<Song>>(emptyList(), show, live) {
        value = emptyList()
        if (live) value = withContext(Dispatchers.IO) { showEpisodes(show) }.map { it.copy(thumbnailUrl = it.thumbnailUrl ?: cover) }
    }
    val rows = remember(songs, listed) {
        val saved = songs.sortedByDescending { it.addedMs }.map { EpisodeRow(songOfDownload(it), it) }
        val have = saved.mapTo(HashSet()) { it.song.videoId }
        saved + listed.filter { it.videoId !in have }.map { EpisodeRow(it, null) }
    }
    val ready = rows.filter { r -> r.saved?.let { it.status == VodDownloadStatus.COMPLETE && it.id !in offline } == true }.map { it.song }
    val missing = rows.filter { it.saved == null }.map { it.song }
    val complete = songs.filter { it.status == VodDownloadStatus.COMPLETE }
    val known = songs.mapNotNull { it.videoId }
    var confirmRemove by remember { mutableStateOf<List<VodDownload>?>(null) }
    var confirmRest by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<EpisodeRow?>(null) }
    // The list's way in is its first row on screen: one scrolled away isn't there to take the highlight.
    val listState = remember(show) { LazyListState() }
    val entry by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex } }
    val buttonReq = remember(show) { FocusRequester() }

    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Mui.Card).padding(22.dp)
            .focusProperties {
                enter = { if (rows.isNotEmpty()) firstTrack else buttonReq }
                exit = { d -> if (d == FocusDirection.Left) backToList() ?: FocusRequester.Default else FocusRequester.Default }
            }
            .focusGroup(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
            MusicArtwork(url = cover, modifier = Modifier.size(180.dp), cornerRadius = 12.dp, artworkPx = 600)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MuiText(stringResource(R.string.pod_label).uppercase(), size = 13, strong = true, color = Mui.Dim)
                MuiText(show, size = 30, strong = true, maxLines = 2)
                MuiText(
                    listOfNotNull(
                        pluralStringResource(R.plurals.pod_episodes, songs.size, songs.size),
                        complete.sumOf { it.bytes }.takeIf { it > 0 }?.let { RecordingStorage.sizeLabel(context, it) },
                    ).joinToString(" · "),
                    size = 15, color = Mui.Text.copy(alpha = 0.8f),
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    var first = true
                    fun req(): FocusRequester? = if (first) { first = false; buttonReq } else null
                    if (ready.isNotEmpty()) MuiActionRound(
                        Icons.Filled.PlayArrow, stringResource(R.string.iptv_od_play), requester = req(),
                        onClick = { onPlay(ready, nextEpisode(pods, ready)) },
                    )
                    if (live && missing.isNotEmpty()) MuiActionRound(
                        Icons.Filled.Download, stringResource(R.string.dl_music_download_rest, missing.size), requester = req(),
                        onClick = { confirmRest = true },
                    )
                    if (complete.isNotEmpty()) MuiActionRound(
                        Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.iptv_od_move_to), requester = req(),
                        onClick = { onMove(complete.map { it.id }) },
                    )
                    MuiActionRound(Icons.Filled.Delete, stringResource(R.string.iptv_od_remove_download), requester = req(), onClick = { confirmRemove = songs })
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().muiGlowRoom(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = muiGlowPadding(bottom = 4.dp),
        ) {
            itemsIndexed(rows, key = { i, r -> (r.saved?.id ?: r.song.videoId) + "#" + i }) { i, r ->
                val saved = r.saved
                val done = saved?.status == VodDownloadStatus.COMPLETE && saved.id !in offline
                val busy = saved != null && (saved.status == VodDownloadStatus.DOWNLOADING || saved.status == VodDownloadStatus.QUEUED)
                val spot = pods.started(r.song.videoId)
                val played = pods.played(r.song.videoId)
                MuiFocusBox(
                    modifier = Modifier.fillMaxWidth().then(if (i == entry) Modifier.focusRequester(firstTrack) else Modifier),
                    shape = RoundedCornerShape(12.dp),
                    scale = 1f,
                    onLong = { menuFor = r },
                    onClick = {
                        when {
                            done -> onPlay(ready, ready.indexOfFirst { it.videoId == r.song.videoId }.coerceAtLeast(0))
                            live && (saved == null || saved.status == VodDownloadStatus.FAILED) -> runCatching { MusicDownloads.download(r.song) }
                            else -> Unit
                        }
                    },
                ) { focused ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (focused) Mui.Raised else Color.Transparent).padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            MuiText(r.song.title, size = 16, strong = !played && saved != null, color = if (played || saved == null) Mui.Dim else Mui.Text)
                            if (spot != null && !busy) MuiProgress(spot.fraction, Modifier.fillMaxWidth())
                            val line = when {
                                busy -> stringResource(R.string.music_dl_downloading_pct, (saved!!.fraction() * 100).toInt())
                                saved?.status == VodDownloadStatus.FAILED -> stringResource(R.string.iptv_od_download_failed)
                                spot != null && done -> podcastLine(pods, r.song) + " · " + stringResource(R.string.pod_ok_resumes)
                                else -> podcastLine(pods, r.song)
                            }
                            if (line.isNotBlank()) MuiText(line, size = 13, color = Mui.Dim)
                        }
                        if (played) Icon(Icons.Filled.CheckCircle, stringResource(R.string.pod_played), tint = Mui.accent, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
        MuiText(stringResource(R.string.pod_hint), size = 13, color = Mui.Dim, maxLines = 2)
    }

    menuFor?.let { r ->
        val at = ready.indexOfFirst { it.videoId == r.song.videoId }
        DownloadedSongMenu(
            r.song, known,
            onPlay = when {
                at >= 0 -> ({ onPlay(ready, at) })
                // Not saved yet: play it from YouTube Music.
                r.saved == null -> ({ onPlay(listOf(r.song), 0) })
                else -> null
            },
            onRemove = r.saved?.let { d -> { confirmRemove = listOf(d) } },
            onClose = { menuFor = null },
        )
    }
    if (confirmRest) Dialog(onDismissRequest = { confirmRest = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        MuiConfirmDialog(
            title = stringResource(R.string.dl_music_download_rest, missing.size), message = show,
            confirmLabel = stringResource(R.string.nutube_download),
            onConfirm = { confirmRest = false; runCatching { MusicDownloads.downloadAll(missing) } },
            onClose = { confirmRest = false },
            danger = false,
        )
    }
    confirmRemove?.let { list ->
        Dialog(onDismissRequest = { confirmRemove = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            MuiConfirmDialog(
                title = stringResource(R.string.iptv_od_remove_download),
                message = list.singleOrNull()?.let { songOfDownload(it).title }
                    ?: (show + " · " + pluralStringResource(R.plurals.pod_episodes, list.size, list.size)),
                confirmLabel = stringResource(R.string.iptv_od_remove_download),
                onConfirm = {
                    confirmRemove = null
                    scope.launch { list.forEach { vodDownloads(app).remove(profile, it.id) } }
                },
                onClose = { confirmRemove = null },
            )
        }
    }
}

/** A show's episodes on YouTube Music, found by its exact name; empty when it isn't a podcast there. */
private suspend fun showEpisodes(show: String): List<Song> = runCatching {
    val page = YtMusicRepository.search(show, SearchFilter.ALL).getOrNull().orEmpty()
        .filterIsInstance<SearchResult.Browse>().map { it.item }
        .firstOrNull { it.browseId.startsWith("MPSP") && it.title.trim().equals(show.trim(), ignoreCase = true) }
        ?: return@runCatching emptyList()
    YtMusicRepository.browseSongs(page.browseId).getOrNull()?.songs.orEmpty().filter { it.isPodcast && it.videoId.isNotBlank() }
}.getOrDefault(emptyList())
