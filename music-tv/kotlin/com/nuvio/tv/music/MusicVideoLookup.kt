/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Only the last queue selection can replace the video, even if an older lookup ignores cancellation. */
internal class MusicVideoLookup(private val scope: CoroutineScope) {
    private var pending: Job? = null

    fun select(song: Song, resolve: suspend (Song) -> Song?, show: (Song) -> Unit) {
        cancel()
        pending = scope.launch {
            val found = try {
                if (song.isVideo) song else resolve(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null // A failed lookup plays the track itself, like a track without a video.
            }
            val video = found ?: song
            ensureActive()
            show(video)
        }
    }

    fun cancel() {
        pending?.cancel()
        pending = null
    }
}
