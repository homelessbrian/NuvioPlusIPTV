/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.music.MusicRuntime
import com.nuvio.tv.music.MusicViewModel
import com.nuvio.tv.youtube.YouTubeAccountScopes
import com.nuvio.tv.youtube.YouTubeAccountViewModel
import kotlinx.coroutines.*

/** Navigation owns the UI. The enabled profile owns music playback and downloads. */
@Composable
internal fun FullMusicScreen(session: MusicSession) {
    val app = LocalContext.current.applicationContext
    var personal by remember(session) { mutableStateOf(false) }
    var failed by remember(session) { mutableStateOf(false) }
    var ready by remember(session) { mutableStateOf(false) }
    LaunchedEffect(session) {
        var attached = false
        try {
            val account = withContext(Dispatchers.IO) {
                YouTubeAccountScopes.openMusic(app, session.profile, session.signInOwner)
            }
            if (!session.closed) {
                if (session.online == null) {
                    val runtime = MusicRuntime.attach(session.profile, account)
                    try {
                        withContext(Dispatchers.IO) { runtime.prepare(app) }
                        if (session.closed) return@LaunchedEffect
                        session.online = runtime
                    } finally {
                        if (session.online !== runtime) runtime.close(app)
                    }
                }
                attached = true
                ready = true
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
            android.widget.Toast.makeText(app, "Music could not open. Showing personal files.", android.widget.Toast.LENGTH_LONG).show()
        } finally {
            if (!attached && session.online == null) withContext(NonCancellable + Dispatchers.IO) {
                YouTubeAccountScopes.closeMusic(session.signInOwner)
            }
        }
    }
    val owner = remember(session) {
        object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    if (personal || failed) {
        if (!failed) BackHandler { session.pause(); personal = false }
        MusicScreen(session)
        return
    }
    if (!ready) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.media_music_loading))
        }
        return
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        val vm = viewModel<MusicViewModel> { MusicViewModel(app) }
        val account = viewModel<YouTubeAccountViewModel> { YouTubeAccountViewModel(app) }
        com.nuvio.tv.music.MusicScreen(vm, account) {
            session.pause()
            personal = true
        }
    }
}
