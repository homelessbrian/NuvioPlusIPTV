/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import java.util.concurrent.FutureTask

// MediaServiceCore adds VL to a playlist ID when it builds a browse request.
internal const val LIKED_MUSIC_ID = "LM"

internal fun normalizePlaylistId(id: String): String =
    if (id.startsWith("VL") && id.length > 2) id.removePrefix("VL") else id

internal fun musicPlaylistId(playlistId: String?, reloadKey: String?, channelId: String?): String? {
    if (!playlistId.isNullOrBlank()) return normalizePlaylistId(playlistId)
    return listOfNotNull(reloadKey, channelId)
        .firstOrNull { it.startsWith("VL") && it.length > 2 }
        ?.removePrefix("VL")
}

internal fun isLikedMusicShelf(
    channelId: String?,
    reloadKey: String?,
    title: String?,
    trackPlaylistId: String? = null
): Boolean {
    // The engine's TV continuation can be untitled. Prefer the shelf's own ID,
    // then the playlist carried by its tracks, before checking legacy labels.
    val ids = listOfNotNull(channelId, reloadKey)
    if (ids.any { it == "VLLM" || it == LIKED_MUSIC_ID || it == "FEmusic_liked_videos" }) return true
    if (ids.any { it.startsWith("VL") }) return false
    if (!trackPlaylistId.isNullOrBlank()) return normalizePlaylistId(trackPlaylistId) == LIKED_MUSIC_ID
    return when (title?.trim()?.lowercase()) {
        "liked music", "liked songs", "your likes" -> true
        else -> false
    }
}

/**
 * The two library sections are independent. A private playlist can also
 * require the continuation key from the account's own playlist card.
 */
internal fun readAccountLibrary(
    playlists: () -> List<MusicAccountPlaylist>,
    playlist: (String) -> List<Song>?,
    card: () -> List<Song>?,
    shelf: () -> List<Song>?,
    recover: () -> Boolean
): MusicAccountRepositoryStore.Library {
    var triedRecovery = false
    fun renew(): Boolean {
        if (triedRecovery) return false
        triedRecovery = true
        return recover()
    }

    // The playlist list is read on its own thread while the likes load, instead of after them.
    val listTask = FutureTask { runCatching(playlists) }
    Thread(listTask, "MusicLibraryPlaylists").apply { isDaemon = true }.start()
    fun directLikes() = runCatching { playlist(LIKED_MUSIC_ID) }.getOrNull()
    val direct = directLikes()
    val listed = runCatching { listTask.get() }.getOrElse { Result.failure(it) }.recoverCatching {
        if (!renew()) throw it
        playlists()
    }
    val liked = direct?.takeIf { it.isNotEmpty() }
        ?: runCatching(card).getOrNull()?.takeIf { it.isNotEmpty() }
        ?: runCatching(shelf).getOrNull()?.takeIf { it.isNotEmpty() }
        ?: direct
        ?: if (renew()) directLikes() else null

    if (liked == null) listed.exceptionOrNull()?.let { throw it }
    return MusicAccountRepositoryStore.Library(
        liked = liked.orEmpty(),
        playlists = listed.getOrDefault(emptyList()).filterNot { it.id == LIKED_MUSIC_ID },
        complete = liked != null && listed.isSuccess
    )
}
