/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

/** How many pages one "load more" may go through when your filters hide everything on them. */
internal const val MAX_PAGES_PER_LOAD = 5

internal data class ShownPage<G, T>(val group: G, val items: List<T>, val canLoadMore: Boolean, val failed: Boolean)

/**
 * Loads the page after [from]. A page can have videos and still show none of them, so whether the
 * list has ended is decided before filtering, and a fully hidden page leads straight to the next.
 */
internal fun <G : Any, T> loadShownPage(
    from: G,
    fetch: (G) -> G?,
    shown: (G) -> List<T>,
    hasItems: (G) -> Boolean,
    hasNext: (G) -> Boolean,
    wanted: () -> Boolean = { true }
): ShownPage<G, T> {
    var last = from
    repeat(MAX_PAGES_PER_LOAD) {
        val next = try {
            fetch(last)
        } catch (_: Throwable) {
            return ShownPage(last, emptyList(), canLoadMore = true, failed = true)
        } ?: return ShownPage(last, emptyList(), canLoadMore = false, failed = false)
        val items = shown(next)
        val more = hasNext(next) && hasItems(next)
        if (items.isNotEmpty() || !more || !wanted()) return ShownPage(next, items, more, failed = false)
        last = next
    }
    return ShownPage(last, emptyList(), canLoadMore = true, failed = false)
}
