/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.PlayerStatusMessage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Why the channel in the Sports video window isn't playing, in the Guide preview's words (nothing when it is). */
@Composable
internal fun SportsWindowMessage(viewModel: SportsViewModel) {
    val error by remember(viewModel) {
        viewModel.windowPlayback.state.map { state -> state.error.takeIf { state.channelKey != null } }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = null)
    error?.let { PlayerStatusMessage(stringResource(R.string.iptv_guide_reconnecting), it, compact = true) }
}
