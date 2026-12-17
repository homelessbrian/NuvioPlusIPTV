/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.Text
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.ui.screens.settings.SettingsActionRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.*

private data class LibraryPage(val title: String, val kind: String, val id: String = "")
private data class MusicListing(val pages: List<LibraryPage> = emptyList(), val tracks: List<Song> = emptyList())

private fun MusicSession.browse(page: LibraryPage): MusicListing = when (page.kind) {
    "server" -> {
        val offset = page.id.toIntOrNull() ?: 0
        val server = navidrome()
        val albums = server.albums(offset).getOrThrow()
        MusicListing(buildList {
            if (offset == 0) add(LibraryPage("Server playlists", "playlists"))
            albums.forEach { add(LibraryPage(it.name + "  ·  " + it.artist, "album", it.id)) }
            if (albums.size == 60) add(LibraryPage("More albums", "server", (offset + 60).toString()))
        })
    }
    "playlists" -> MusicListing(navidrome().playlists().getOrThrow().map { LibraryPage(it.name, "playlist", it.id) })
    "playlist" -> MusicListing(tracks = navidrome().playlist(page.id).getOrThrow().songs)
    "album" -> MusicListing(tracks = navidrome().album(page.id).getOrThrow().songs)
    "dav" -> {
        val entries = directory(page.id)
        MusicListing(
            entries.filter { it.isDirectory }.map { LibraryPage(it.name, "dav", relativePath(it.url).trimEnd('/') + "/") },
            entries.filterNot { it.isDirectory }.map {
                val id = "webdav:" + relativePath(it.url)
                Song(id, it.name, "WebDAV", localUri = id)
            }
        )
    }
    else -> MusicListing()
}

@Composable
internal fun MusicScreen(session: MusicSession) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf(emptyList<LibraryPage>()) }
    val current = history.lastOrNull()
    var listing by remember { mutableStateOf(MusicListing()) }
    var message by remember { mutableStateOf("") }
    var server by remember { mutableStateOf<Boolean?>(null) }
    var song by remember { mutableStateOf<Song?>(null) }
    var saveAs by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var search by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    fun open(page: LibraryPage) { history = history + page }
    fun back() { history = history.dropLast(1) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) open(LibraryPage("On this TV and USB", "device"))
        else message = "Audio access was declined. You can select individual files instead."
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val tracks = uris.map { uri ->
                runCatching { app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                Song("local:$uri", uri.lastPathSegment?.substringAfterLast('/') ?: "Audio", "Selected file", localUri = uri.toString())
            }
            session.play(tracks)
        }
    }
    LaunchedEffect(session) { session.load() }
    LaunchedEffect(current, refresh) {
        filter = ""
        listing = MusicListing()
        message = ""
        if (current == null || current.kind in setOf("queue", "saved")) return@LaunchedEffect
        message = "Loading…"
        try {
            listing = withContext(Dispatchers.IO) {
                if (current.kind == "device") MusicListing(tracks = LocalMusicRepository.scan(app))
                else session.browse(current)
            }
            message = if (listing == MusicListing()) "No music found here." else ""
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { message = "Could not load this music. Check the source and try again." }
    }
    val tracks = when (current?.kind) {
        "saved" -> session.collections[current.title].orEmpty()
        "queue" -> session.queue
        else -> listing.tracks
    }
    val shown = remember(tracks, filter) {
        if (filter.isBlank()) tracks else tracks.filter { it.title.contains(filter, true) || it.artist.contains(filter, true) }
    }
    BackHandler(enabled = current != null) { back() }
    val playing = session.song
    MediaPage(
        current?.title ?: "Music",
        when {
            session.failed -> "Playback failed. Check your file or server and try again."
            playing != null -> (if (session.playing) "Playing  ·  " else "Paused  ·  ") + playing.title + "  •  " + playing.artist
            else -> "Your library, playlists and queue"
        },
        current,
        { first ->
            if (current != null) MediaButton("Back", first) { back() }
            else MediaButton("On this TV", first) {
                if (LocalMusicRepository.hasPermission(context)) open(LibraryPage("On this TV and USB", "device"))
                else permission.launch(LocalMusicRepository.requiredPermission())
            }
            if (playing != null) {
                MediaButton("Previous") { session.previous() }
                MediaButton(if (session.playing) "Pause" else "Play") { session.toggle() }
                MediaButton("Next") { session.next() }
                if (current?.kind != "queue") MediaButton("Queue") { open(LibraryPage("Up next", "queue")) }
            } else if (current == null) MediaButton("Choose files") {
                runCatching { pick.launch(arrayOf("audio/*")) }.onFailure { message = "This TV has no system file picker. Try On this TV." }
            }
            if (tracks.isNotEmpty()) MediaButton("Find") { search = true }
        }
    ) {
        if (message.isNotEmpty()) note(message)
        if (!session.ready) note("Opening library…")
        else if (current == null) {
            if (session.hasNavi) choice("Navidrome", "Albums and playlists") { open(LibraryPage("Navidrome", "server")) }
            if (session.hasWeb) choice("WebDAV", "Browse your music folders") { open(LibraryPage("WebDAV", "dav")) }
            session.collections.forEach { (name, songs) ->
                choice(name, songs.size.toString() + " tracks") { open(LibraryPage(name, "saved")) }
            }
            choice(if (session.hasNavi) "Manage Navidrome" else "Connect Navidrome", "Listen to your music server") { server = false }
            choice(if (session.hasWeb) "Manage WebDAV" else "Connect WebDAV", "Stream music from a network folder") { server = true }
            if (playing != null) choice("Stop and clear queue") { session.resetPlayer() }
        } else {
            if (current.kind == "queue" && shown.isNotEmpty()) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MediaButton(if (session.shuffle) "Shuffle on" else "Shuffle off") { session.toggleShuffle() }
                        MediaButton(when (session.repeat) {
                            Player.REPEAT_MODE_ALL -> "Repeat all"
                            Player.REPEAT_MODE_ONE -> "Repeat one"
                            else -> "Repeat off"
                        }) { session.cycleRepeat() }
                        MediaButton("−10 s") { session.seek(-10_000) }
                        MediaButton("+10 s") { session.seek(10_000) }
                        MediaButton("Save playlist") { saveAs = true }
                    }
                }
            }
            if (filter.isNotBlank()) choice("Clear search", filter) { filter = "" }
            listing.pages.forEach { page -> choice(page.title) { open(page) } }
            itemsIndexed(shown) { i, item ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsActionRow(
                        title = item.title, subtitle = listOfNotNull(item.artist, item.albumName, item.durationText).joinToString("  •  "),
                        value = if (playing == item) "Current" else null,
                        onClick = { session.play(shown, i) }, modifier = Modifier.weight(1f)
                    )
                    MediaButton("Options") { song = item }
                }
            }
            if (current.kind == "saved") choice("Remove playlist", "Your files will be kept.") {
                session.save(current.title, emptyList())
                back()
            }
            if (current.kind !in setOf("saved", "queue")) choice("Refresh") { refresh++ }
        }
    }
    if (saveAs) TextInputDialog("Save playlist", "", "Playlist name", "Save", { saveAs = false }, {
        if (it.isNotBlank() && it.trim() !in session.collections) {
            session.save(it.trim(), session.queue)
            saveAs = false
        } else message = "Choose a new playlist name."
    })
    if (search) TextInputDialog("Find a track", filter, "Artist or title", "Find", { search = false }, {
        filter = it.trim()
        search = false
    })
    song?.let { track ->
        val favorites = session.collections["Favorites"].orEmpty()
        val liked = track in favorites
        LiveDialog(onDismiss = { song = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(track.title, color = NuvioTheme.colors.TextPrimary)
                MediaButton("Add to queue") { session.enqueue(track); song = null }
                MediaButton(if (liked) "Remove from favorites" else "Add to favorites") {
                    session.save("Favorites", if (liked) favorites - track else favorites + track)
                    song = null
                }
                MediaButton("Cancel") { song = null }
            }
        }
    }
    server?.let { dav ->
        ServerDialog(dav, if (dav) session.hasWeb else session.hasNavi, { server = null }) { url, user, password ->
            server = null
            scope.launch {
                message = "Checking server…"
                try {
                    session.configure(dav, url, user, password)
                    message = if (url.isBlank()) "Disconnected." else "Connected."
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "Connection failed. Check the HTTPS address and sign-in details." }
            }
        }
    }
}

@Composable
private fun ServerDialog(dav: Boolean, connected: Boolean, dismiss: () -> Unit, save: (String, String, String) -> Unit) {
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    LiveDialog(onDismiss = dismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (dav) "WebDAV folder" else "Navidrome server", color = NuvioTheme.colors.TextPrimary)
            LiveTextField(url, { url = it }, "https://…", first)
            LiveTextField(username, { username = it }, "Username")
            LiveTextField(password, { password = it }, "Password", password = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MediaButton("Connect") { if (url.isNotBlank()) save(url, username, password) }
                if (connected) MediaButton("Disconnect") { save("", "", "") }
                MediaButton("Cancel", action = dismiss)
            }
        }
    }
    LaunchedEffect(Unit) { withFrameNanos {}; first.requestFocus() }
}
