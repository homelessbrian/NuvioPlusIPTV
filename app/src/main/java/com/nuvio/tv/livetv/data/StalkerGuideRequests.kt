/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Separate from catch-up history. Only one visible channel at a time, with a bounded
 * negative cache for empty days and a portal-wide pause on errors (including HTTP 429). */
internal class StalkerGuideRequests(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val lock = Mutex()
    private val retryAfter = linkedMapOf<String, Long>()
    private var nextRequest: Long? = null

    private fun remember(key: String, until: Long) {
        retryAfter.remove(key)
        retryAfter[key] = until
        if (retryAfter.size > 512) retryAfter.remove(retryAfter.keys.first())
    }

    suspend fun request(portal: String, channel: String, day: String, fetch: suspend () -> Unit) {
        lock.withLock {
            val key = "$portal\n$channel\n$day"
            val now = clock()
            if ((retryAfter[portal] ?: Long.MIN_VALUE) > now || (retryAfter[key] ?: Long.MIN_VALUE) > now) return
            nextRequest?.let { delay((it - now).coerceAtLeast(0)) }
            nextRequest = clock() + 500
            try {
                fetch()
                remember(key, clock() + 15 * 60_000)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                remember(portal, clock() + 5 * 60_000)
                throw failure
            }
        }
    }
}
