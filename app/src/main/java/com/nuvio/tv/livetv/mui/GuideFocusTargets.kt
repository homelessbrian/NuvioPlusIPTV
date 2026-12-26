/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.mui

import androidx.compose.ui.focus.FocusRequester
import java.lang.ref.WeakReference

/**
 * One focus target per guide cell. Cells on screen hold on to theirs, so only the targets of cells that are gone are
 * dropped. Emptying the whole list left the rows on screen with targets nothing could find again.
 */
internal class GuideFocusTargets(private val tidyFrom: Int = 1_500) {
    private val targets = HashMap<String, WeakReference<FocusRequester>>()
    private var tidyAt = tidyFrom

    val size: Int get() = targets.size

    /** The target of a cell already laid out, or null. */
    operator fun get(key: String): FocusRequester? = targets[key]?.get()

    /** The cell [from] was replaced by the cell [to]: whoever holds its target finds the new cell with it. */
    fun move(from: String, to: String) {
        val target = targets.remove(from) ?: return
        targets[to] = target
    }

    fun of(key: String): FocusRequester {
        get(key)?.let { return it }
        if (targets.size >= tidyAt) {
            targets.entries.removeAll { it.value.get() == null }
            tidyAt = maxOf(tidyFrom, targets.size * 2)
        }
        return FocusRequester().also { targets[key] = WeakReference(it) }
    }
}
