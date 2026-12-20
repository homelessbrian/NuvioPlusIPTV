/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Job

/** Cancel the player’s wait, leaving the shared stream lookup available for a retry. */
internal class VideoNavigation {
    private var pending by mutableStateOf<Job?>(null)
    val waiting get() = pending != null

    fun start(request: () -> Job) {
        if (waiting) return
        val job = request()
        pending = job
        job.invokeOnCompletion { if (pending === job) pending = null }
    }

    fun cancel() {
        val job = pending
        pending = null
        job?.cancel()
    }
}

@Composable
internal fun rememberVideoNavigation(item: Any): VideoNavigation {
    val navigation = remember(item) { VideoNavigation() }
    LifecycleResumeEffect(navigation) {
        onPauseOrDispose { navigation.cancel() }
    }
    return navigation
}
