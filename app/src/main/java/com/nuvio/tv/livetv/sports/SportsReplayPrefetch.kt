package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One optional lookup for the highlighted game. Opening that game can take over a running lookup. */
internal class SportsReplayPrefetch(private val scope: CoroutineScope, private val dwellMs: Long) {
    private class Request(val eventId: String) {
        lateinit var job: Job
        var started = false
    }

    private var current: Request? = null

    @Synchronized
    fun schedule(eventId: String, lookup: suspend () -> Unit) {
        val previous = current
        if (previous?.eventId == eventId && previous.job.isActive) return

        previous?.job?.cancel()
        val request = Request(eventId)
        current = request
        request.job = scope.launch {
            delay(dwellMs)
            if (!start(request)) return@launch
            lookup()
        }
    }

    @Synchronized
    fun cancelPending(eventId: String? = null) {
        val request = current ?: return
        if (request.started || (eventId != null && request.eventId != eventId)) return
        current = null
        request.job.cancel()
    }

    @Synchronized
    fun takeForOpen(eventId: String): Job? {
        val request = current ?: return null
        if (request.eventId != eventId || !request.job.isActive) return null
        current = null
        if (request.started) return request.job

        request.job.cancel()
        return null
    }

    @Synchronized
    private fun start(request: Request): Boolean {
        if (current !== request || !request.job.isActive) return false
        request.started = true
        return true
    }
}
