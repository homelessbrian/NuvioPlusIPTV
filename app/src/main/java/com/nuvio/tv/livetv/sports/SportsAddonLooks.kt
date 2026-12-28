package com.nuvio.tv.livetv.sports

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Looks through your sports add-ons, one per game at a time: the game page and the player share
 * a look that's already running. One nobody waits for any more (the page was closed) still
 * finishes, so its streams are there next time, but only the newest [LEFT_RUNNING] of them.
 */
internal class SportsAddonLooks(private val scope: CoroutineScope) {
    private val lock = Any()
    private val running = LinkedHashMap<String, Deferred<Boolean>>()
    /** How many are waiting for each look. */
    private val waiting = HashMap<String, Int>()

    suspend fun look(key: String, find: suspend () -> Boolean): Boolean {
        val look = join(key, find)
        try {
            return look.await()
        } finally {
            leave(key)
        }
    }

    private fun join(key: String, find: suspend () -> Boolean): Deferred<Boolean> = synchronized(lock) {
        waiting[key] = (waiting[key] ?: 0) + 1
        running[key]?.takeIf { it.isActive }?.let { return@synchronized it }
        val look = scope.async(start = CoroutineStart.LAZY) { find() }
        running.remove(key)
        running[key] = look
        look.invokeOnCompletion { synchronized(lock) { if (running[key] === look) running.remove(key) } }
        look.start()
        look
    }

    private fun leave(key: String) {
        val stop = synchronized(lock) {
            val left = (waiting[key] ?: 1) - 1
            if (left > 0) waiting[key] = left else waiting.remove(key)
            running.filterKeys { it !in waiting }.values.toList().dropLast(LEFT_RUNNING)
        }
        stop.forEach { it.cancel() }
    }

    private companion object {
        const val LEFT_RUNNING = 2
    }
}
