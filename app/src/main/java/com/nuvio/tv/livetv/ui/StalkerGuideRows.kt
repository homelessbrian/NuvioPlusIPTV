/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Both grids request only settled, on-screen rows. Leaving the guide cancels even the current read. */
@Composable
internal fun StalkerGuideRows(vm: LiveTvViewModel, list: LazyListState, channels: List<LiveChannel>, at: Long) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm, lifecycle, list, channels, at) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val visible = snapshotFlow {
                list.layoutInfo.visibleItemsInfo.mapNotNull { item ->
                    channels.getOrNull(item.index)?.takeIf { it.key == item.key && it.stalkerRef != null }
                }
            }
            combine(visible, vm.status, vm.guideGeneration) { rows, status, generation ->
                (if (status.loading) emptyList() else rows) to generation
            }.distinctUntilChanged().collectLatest { (rows, _) ->
                if (rows.isNotEmpty()) {
                    delay(600)
                    vm.fillStalkerGuide(rows, at)
                }
            }
        }
    }
}
