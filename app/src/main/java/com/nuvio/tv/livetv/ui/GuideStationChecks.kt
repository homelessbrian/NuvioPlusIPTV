package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.sports.probe.SportsProbeResult
import kotlinx.coroutines.delay

/** Fast scrolling and single-feed stations open no network connections. */
@Composable
internal fun stationChecks(
    viewModel: LiveTvViewModel, key: String?, feeds: List<LiveChannel>, showResults: Boolean = false
): Map<String, SportsProbeResult> {
    if (key == null || feeds.size < 2) return emptyMap()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var results by remember(key, feeds) { mutableStateOf(emptyMap<String, SportsProbeResult>()) }
    LaunchedEffect(viewModel, lifecycle, key, feeds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(400)
            if (!showResults) com.nuvio.tv.RemoteMotion.awaitIdle()
            viewModel.watchStationFeeds(key, feeds) { if (showResults) results = it }
        }
    }
    return results
}
