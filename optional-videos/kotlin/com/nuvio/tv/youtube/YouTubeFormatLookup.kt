/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import java.util.concurrent.TimeoutException

private const val MAX_CLIENT_SWITCHES = 5
private const val MAX_REPLACEMENT_SWITCHES = 12

/**
 * How many times a lookup may move on to another client. Replacing a refused stream ([avoidClient]) carries on from
 * wherever the engine's list of clients is, so it may have to go most of the way round: stopping early hands the player
 * a client whose links are known to be refused as well.
 */
internal fun maxClientSwitches(avoidClient: String?): Int =
    if (avoidClient != null) MAX_REPLACEMENT_SWITCHES else MAX_CLIENT_SWITCHES

/** The media engine may return no format at all, even after an earlier client returned one. */
internal fun <T : Any> lookupVideoFormats(
    maxSwitches: Int,
    remainingMs: () -> Long,
    read: (Long) -> T?,
    playable: (T) -> Boolean,
    switchClient: () -> Unit,
    clientName: (T) -> String? = { null },
    avoidClient: String? = null,
): T? {
    var switched = 0
    var retried = false
    var sameClientFallback: T? = null
    while (true) {
        val remaining = remainingMs()
        if (remaining <= 0) throw TimeoutException()
        val info = try {
            read(remaining)
        } catch (e: Exception) {
            // RxJava wraps checked exceptions. Do not retry unrelated failures or cancellation.
            if (e is java.util.concurrent.CancellationException) throw e
            val timeout = generateSequence<Throwable>(e) { it.cause }.take(8)
                .filterIsInstance<TimeoutException>().firstOrNull() ?: throw e
            if (retried) throw timeout
            null
        }
        if (info == null) {
            // One recovery attempt for the entire lookup, including later client switches.
            if (retried) return sameClientFallback
            retried = true
        } else {
            val ok = playable(info)
            val avoided = ok && avoidClient != null && clientName(info) == avoidClient
            if (avoided && sameClientFallback == null) sameClientFallback = info
            if ((ok && !avoided) || switched >= maxSwitches) {
                return if (ok && !avoided) info else sameClientFallback ?: info
            }
            switched++
        }
        if (remainingMs() <= 0) throw TimeoutException()
        switchClient()
    }
}
