/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope

/** Arbitrates automatic and explicit channel searches for the same event. */
internal class SportsGameChannelSearches {
    private class ManualSearchTookOver : CancellationException()

    private val lock = Any()
    private val automatic = mutableMapOf<String, Deferred<Boolean>>()
    private val manual = mutableMapOf<String, CompletableDeferred<Int>>()

    suspend fun searchAutomatically(eventId: String, scan: suspend () -> Boolean): Boolean = supervisorScope {
        val attempt = synchronized(lock) {
            if (eventId in automatic || eventId in manual) return@supervisorScope false
            async(start = CoroutineStart.LAZY) { scan() }.also { automatic[eventId] = it }
        }
        try {
            attempt.await()
        } catch (_: ManualSearchTookOver) {
            currentCoroutineContext().ensureActive()
            false
        } finally {
            synchronized(lock) { automatic.remove(eventId, attempt) }
        }
    }

    suspend fun searchManually(eventId: String, scan: suspend () -> Int): Int {
        val result = CompletableDeferred<Int>()
        val (existing, interrupted) = synchronized(lock) {
            val active = manual[eventId]
            if (active != null) return@synchronized active to null
            manual[eventId] = result
            null to automatic[eventId]
        }
        if (existing != null) return existing.await()

        try {
            // Wait for the automatic reader to close. It may have been about to publish.
            interrupted?.cancel(ManualSearchTookOver())
            interrupted?.join()
            return scan().also { result.complete(it) }
        } catch (error: Throwable) {
            result.completeExceptionally(error)
            throw error
        } finally {
            synchronized(lock) { manual.remove(eventId) }
        }
    }
}
