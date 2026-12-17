package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.ui.screens.settings.MemoryBudget

/** Channel cards need only now/next. Keep their reads separate from the grid's time window. */
@Composable
internal fun ChannelGuideWindow(
    viewModel: LiveTvViewModel,
    channels: List<LiveChannel>,
    index: Int,
    now: Long,
    offsetMinutes: Int
) {
    if (!MemoryBudget.isLowRamTier || channels.isEmpty()) return
    val generation by viewModel.guideGeneration.collectAsStateWithLifecycle()
    val block = index.coerceIn(channels.indices) / 8
    LaunchedEffect(channels, block, now, offsetMinutes, generation) {
        val first = (block * 8 - 8).coerceAtLeast(0)
        val last = minOf(channels.size, first + 40)
        viewModel.loadChannelWindow(channels.subList(first, last).map { it.key })
    }
}
