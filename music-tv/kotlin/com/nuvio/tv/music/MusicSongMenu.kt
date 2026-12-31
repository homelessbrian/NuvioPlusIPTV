/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.livetv.record.RecordingStorage
import com.nuvio.tv.youtube.NuTubeSheet
import com.nuvio.tv.youtube.NuTubeSheetRow
import com.nuvio.tv.youtube.VideoFolderSetting

/**
 * Hold OK on a song: Play, Download (or where its download is), and where songs are saved. A side menu like
 * NuTube's, in the app's theme. Downloaded songs show in Music › Local.
 */
@Composable
internal fun MusicSongMenu(song: Song, onPlay: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val downloads by MusicDownloads.state.collectAsState()
    val entry = downloads.entry(song.videoId)
    val starting = song.videoId in downloads.starting
    // Music on this TV, a server or a USB drive is already here: nothing to download.
    val canDownload = song.localUri.isNullOrBlank() && song.videoId.isNotBlank() &&
        !song.videoId.startsWith("local:") && !song.videoId.startsWith("webdav:") && !song.videoId.startsWith("navidrome:")
    var ask by remember { mutableStateOf<Boolean?>(null) }
    ask?.let { podcast ->
        val known = downloads.items.filter { MusicPodcasts.showKey(it.song) == MusicPodcasts.showKey(song) }.map { it.videoId }
        MarkPodcastDialog(song, podcast, known, onClose)
        return
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NuTubeSheet(
            title = song.title,
            subtitle = listOfNotNull(song.artist.takeIf { it.isNotBlank() }, song.albumName?.takeIf { it.isNotBlank() }).joinToString(" · "),
            onClose = onClose,
        ) { first ->
            NuTubeSheetRow(stringResource(R.string.iptv_od_play), requester = first, onClick = { onClose(); onPlay() })
            PodcastMenuRows(song, onPlay = onPlay, onAsk = { ask = it }, onClose = onClose)
            if (canDownload) {
                when {
                    entry?.status == MusicDownloadStatus.COMPLETE -> NuTubeSheetRow(
                        stringResource(R.string.iptv_od_remove_download),
                        value = stringResource(R.string.music_p2_downloaded) +
                            (entry.totalBytes.takeIf { it > 0 }?.let { " · " + RecordingStorage.sizeLabel(context, it) } ?: ""),
                        onClick = { MusicDownloads.remove(song.videoId); onClose() },
                    )
                    entry?.status == MusicDownloadStatus.FAILED -> NuTubeSheetRow(
                        stringResource(R.string.music_p2_retry_download),
                        onClick = { MusicDownloads.retry(entry); onClose() },
                    )
                    entry != null || starting -> NuTubeSheetRow(
                        stringResource(R.string.music_p2_cancel_download),
                        value = entry?.takeIf { it.progress > 0f }?.let { "${(it.progress * 100).toInt()}%" },
                        onClick = { MusicDownloads.cancel(song.videoId); onClose() },
                    )
                    else -> NuTubeSheetRow(
                        stringResource(R.string.nutube_download),
                        onClick = { MusicDownloads.download(song); onClose() },
                    )
                }
                Spacer(Modifier.height(10.dp))
                VideoFolderSetting(songs = true) { value, open ->
                    NuTubeSheetRow(stringResource(R.string.music_dl_save_songs_to), value = value, onClick = open)
                }
            }
        }
    }
}
