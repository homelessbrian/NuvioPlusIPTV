/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun Throwable.mediaHttpStatus(): Int? =
    generateSequence(this) { it.cause }.take(16)
        .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()?.responseCode

/**
 * How long a refused stream may take to be replaced. The first switch to another YouTube client after the app opens also
 * makes that client's security token, which alone can take over 10 seconds on a TV; giving up then throws that work away.
 * A later switch takes a few seconds.
 */
internal const val STREAM_RECOVERY_TIMEOUT_MS = 40_000L

/** New links for one item: each lookup skips the clients YouTube refused before, so another try asks another one. */
internal const val STREAM_REFRESH_TRIES = 3

/** The stream came, but the player couldn't make sense of it. */
internal fun Throwable.isUnreadableStream(): Boolean =
    (this as? PlaybackException)?.errorCode in PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED..PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED

private const val LIVE_BUDGET_NS = 10 * 60 * 1_000_000_000L

/** Main-thread state for one item. Never reset the budget on buffering, seeking or STATE_READY. */
internal class HttpStreamRecovery(
    private val section: String,
    private val timeoutMs: Long = STREAM_RECOVERY_TIMEOUT_MS,
    /** How often HTTP 403 gets this item new links. Other codes only get the first. */
    private val tries: Int = 1,
    /** A live stream: every failure of its links or pieces gets [tries], and after ten good minutes they start over. */
    private val live: Boolean = false,
    private val report: (String) -> Unit = { LiveTvLoadReport.add(it) }
) {
    private var used = 0
    private var lastAt = 0L
    private var job: Job? = null

    fun cancel() {
        job?.cancel()
    }

    fun <T : Any> attempt(
        scope: CoroutineScope,
        error: Throwable,
        positionMs: Long,
        eligible: Boolean,
        refresh: () -> T?,
        current: () -> Boolean,
        resume: (T, Long) -> Unit,
        failed: () -> Unit
    ): Boolean {
        val status = error.mediaHttpStatus()
        val unreadable = live && status == null && error.isUnreadableStream()
        if (status == null && !unreadable) return false
        val position = positionMs.coerceAtLeast(0L)
        // HTTP 403/410 can mean stale playback URLs. A new manifest may also fix a stale byte range.
        // A signed URL can already be expired at the first request. Retry transient
        // gateway errors once too. Authentication, missing content and throttling stay terminal.
        if (live && used > 0 && System.nanoTime() - lastAt > LIVE_BUDGET_NS) used = 0
        val again = used == 0 || ((status == 403 || live) && used < tries)
        val retry = eligible && again &&
            (status in setOf(403, 410, 502, 503, 504) || (status == 416 && position > 0) || (live && (status == 404 || unreadable)))
        val prefix = "$section: ${if (status != null) "HTTP $status" else "unreadable stream"} at ${position}ms"
        report(if (retry) "$prefix, refreshing stream" else "$prefix, no automatic refresh")
        if (!retry) return false
        used++
        lastAt = System.nanoTime()
        val startedAt = System.nanoTime()
        fun took() = "after ${(System.nanoTime() - startedAt) / 1_000_000}ms"
        job = scope.launch {
            // Leave the Media3 error callback before touching the player, even on a cache hit.
            yield()
            // Bound the UI wait even when the underlying network call ignores interruption.
            val lookup = async(Dispatchers.IO) {
                try {
                    runInterruptible { refresh() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.mediaHttpStatus()?.let { report("$section: refresh HTTP $it") }
                    null
                }
            }
            try {
                val stream = withTimeoutOrNull(timeoutMs) { lookup.await() }
                if (!isActive || !current()) return@launch
                if (stream != null) {
                    resume(stream, position)
                    report("$prefix, replacement prepared ${took()}")
                    return@launch
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Exceptions can contain signed URLs, cookies or credentials.
                e.mediaHttpStatus()?.let { report("$section: refresh HTTP $it") }
            } finally {
                lookup.cancel()
            }
            if (isActive && current()) {
                report("$prefix, refresh failed ${took()}")
                failed()
            }
        }
        return true
    }
}
