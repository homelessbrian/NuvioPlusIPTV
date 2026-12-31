/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.livetv.home.HomeLiveRows
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow

/** Emit an initial value for every input of Home's combined row stream. */
internal fun emptyHomeLiveRows(): HomeLiveRows = mockk(relaxUnitFun = true) {
    every { shownRows } returns MutableStateFlow(emptyList())
    every { names } returns MutableStateFlow(emptyMap())
    every { emptyRowIds } returns MutableStateFlow(emptySet())
    every { vodRows } returns MutableStateFlow(emptyMap())
    every { tileRows } returns MutableStateFlow(emptyMap())
}
