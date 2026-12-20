/*
 * Copyright (C) 2026 homelessbrian
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.youtube.NuTubeSheet
import com.nuvio.tv.youtube.NuTubeSheetRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Hold OK on an album or playlist card: Open, Play and Download (every song in it). The songs are looked up when
 * Play or Download is picked. Uses NuTube's side sheet, which ignores the held OK until it's pressed again, so the
 * menu stays open after the hold.
 */
@Composable
internal fun MusicCollectionMenu(
    title: String,
    subtitle: String?,
    onOpen: (() -> Unit)?,
    onPlay: ((List<Song>) -> Unit)?,
    loadSongs: suspend () -> List<Song>,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun withSongs(then: (List<Song>) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val songs = runCatching { withContext(Dispatchers.IO) { loadSongs() } }.getOrDefault(emptyList())
                .filter { it.videoId.isNotBlank() }
            busy = false
            if (songs.isEmpty()) Toast.makeText(app, app.getString(R.string.music_lib_none_found), Toast.LENGTH_LONG).show()
            else then(songs)
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NuTubeSheet(title = title, subtitle = subtitle, onClose = onClose) { first ->
            var firstUsed = false
            fun req() = if (!firstUsed) { firstUsed = true; first } else null
            if (onOpen != null) NuTubeSheetRow(stringResource(R.string.music_lib_open), requester = req(), onClick = { onClose(); onOpen() })
            if (onPlay != null) NuTubeSheetRow(stringResource(R.string.music_action_play), requester = req(), onClick = {
                withSongs { onClose(); onPlay(it) }
            })
            NuTubeSheetRow(
                stringResource(R.string.music_lib_download_all),
                value = if (busy) stringResource(R.string.music_lib_finding) else null,
                requester = req(),
                onClick = {
                    withSongs { songs ->
                        runCatching { MusicDownloads.downloadAll(songs) }
                        Toast.makeText(app, app.getString(R.string.music_lib_downloading_n, songs.size), Toast.LENGTH_LONG).show()
                        onClose()
                    }
                },
            )
        }
    }
}

/** The songs of an album, playlist or mix page (a YouTube Music browse id). */
internal suspend fun musicBrowseSongs(browseId: String): List<Song> =
    if (browseId.startsWith("account:playlist:")) {
        MusicAccountRepository.playlistSongs(browseId.removePrefix("account:playlist:")).getOrNull().orEmpty()
    } else {
        YtMusicRepository.browseSongs(browseId).getOrNull()?.songs.orEmpty()
    }

/**
 * Hold OK on any song, album or playlist card (Home, Explore, Search, Discover): the song's menu (Play, Download…)
 * or the album/playlist's (Open, Download all). Artists and mood pages have no menu. Returns the key handler to put on
 * the card; [onOpen] is what OK does.
 */
@Composable
internal fun rememberShelfItemHold(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    videoId: String?,
    browseId: String?,
    isVideo: Boolean,
    onOpen: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val hold = remember { MusicHold() }
    var menu by remember { mutableStateOf(false) }
    val collection = videoId == null && browseId != null && isCollectionId(browseId)
    if (menu) {
        if (videoId != null) MusicSongMenu(
            Song(videoId = videoId, title = title, artist = subtitle, thumbnailUrl = thumbnailUrl, isVideo = isVideo),
            onPlay = onOpen,
            onClose = { menu = false },
        ) else if (collection) MusicCollectionMenu(
            title = title,
            subtitle = subtitle.takeIf { it.isNotBlank() },
            onOpen = onOpen,
            onPlay = null,
            loadSongs = { musicBrowseSongs(browseId!!) },
            onClose = { menu = false },
        )
    }
    if (videoId == null && !collection) return Modifier
    return Modifier.onPreviewKeyEvent { e -> hold.onKey(e, scope) { menu = true } }
}

/** An album, playlist or mix page (not an artist's channel or a mood). */
internal fun isCollectionId(browseId: String): Boolean =
    browseId.startsWith("MPRE") || browseId.startsWith("VL") || browseId.startsWith("PL") ||
        browseId.startsWith("OLAK5uy_") || browseId.startsWith("RD") || browseId.startsWith("account:playlist:")
