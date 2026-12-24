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

/** Every song of an album, playlist or mix page (a YouTube Music browse id), not only its first page. */
internal suspend fun musicBrowseSongs(browseId: String): List<Song> =
    if (browseId.startsWith("account:playlist:")) {
        MusicAccountRepository.playlistSongs(browseId.removePrefix("account:playlist:")).getOrNull().orEmpty()
    } else {
        YtMusicRepository.allSongs(collectionPageId(browseId)).getOrNull().orEmpty()
    }

/**
 * Hold OK on any song, album or playlist card (Home, Explore, Search, Discover): the song's menu (Play, Download…)
 * or the album/playlist's (Open, Download all). Artists and mood pages have no menu. Returns the key handler to put on
 * the card; [onOpen] is what OK does. [songs] is for a mix made on this TV, which OK plays: its menu is Play and
 * Download all.
 */
@Composable
internal fun rememberShelfItemHold(
    title: String,
    subtitle: String,
    thumbnailUrl: String?,
    videoId: String?,
    browseId: String?,
    isVideo: Boolean,
    songs: List<Song>? = null,
    onOpen: () -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val hold = remember { MusicHold() }
    var menu by remember { mutableStateOf(false) }
    val kind = shelfHoldKind(videoId, browseId, isMix = songs != null)
    if (menu) when (kind) {
        ShelfHoldKind.MIX -> MusicCollectionMenu(
            title = title,
            subtitle = subtitle.takeIf { it.isNotBlank() },
            onOpen = null,
            onPlay = { onOpen() },
            loadSongs = { songs.orEmpty() },
            onClose = { menu = false },
        )
        ShelfHoldKind.COLLECTION -> MusicCollectionMenu(
            title = title,
            subtitle = subtitle.takeIf { it.isNotBlank() },
            onOpen = onOpen,
            onPlay = null,
            loadSongs = { musicBrowseSongs(browseId!!) },
            onClose = { menu = false },
        )
        ShelfHoldKind.SONG -> MusicSongMenu(
            Song(videoId = videoId!!, title = title, artist = subtitle, thumbnailUrl = thumbnailUrl, isVideo = isVideo),
            onPlay = onOpen,
            onClose = { menu = false },
        )
        ShelfHoldKind.NONE -> Unit
    }
    if (kind == ShelfHoldKind.NONE) return Modifier
    return Modifier.onPreviewKeyEvent { e -> hold.onKey(e, scope) { menu = true } }
}

internal enum class ShelfHoldKind { MIX, COLLECTION, SONG, NONE }

/**
 * Which menu a card has. Mix and playlist cards can carry a song too (for the cover or a preview), but OK opens or
 * plays the whole list, so their menu is the list's and not that one song's.
 */
internal fun shelfHoldKind(videoId: String?, browseId: String?, isMix: Boolean): ShelfHoldKind = when {
    isMix -> ShelfHoldKind.MIX
    browseId != null && isCollectionId(browseId) -> ShelfHoldKind.COLLECTION
    videoId != null -> ShelfHoldKind.SONG
    else -> ShelfHoldKind.NONE
}

/** The page behind a card's id: playlists and mixes open under "VL", albums and account playlists as they are. */
internal fun collectionPageId(browseId: String): String =
    if (browseId.startsWith("account:") || browseId.startsWith("VL") || browseId.startsWith("MPRE")) browseId
    else "VL$browseId"

/** An album, playlist or mix page (not an artist's channel or a mood). */
internal fun isCollectionId(browseId: String): Boolean =
    browseId.startsWith("MPRE") || browseId.startsWith("VL") || browseId.startsWith("PL") ||
        browseId.startsWith("OLAK5uy_") || browseId.startsWith("RD") || browseId.startsWith("account:playlist:")
