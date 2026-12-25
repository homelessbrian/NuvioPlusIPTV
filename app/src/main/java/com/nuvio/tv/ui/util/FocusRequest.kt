/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.ui.util

import androidx.compose.ui.focus.FocusRequester

/** False also covers an unattached requester or a target that declined the move. */
internal fun FocusRequester.tryRequestFocus(): Boolean =
    runCatching { requestFocus() }.getOrDefault(false)
