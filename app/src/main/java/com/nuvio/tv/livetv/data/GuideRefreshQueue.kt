package com.nuvio.tv.livetv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One update intent. Manual/visible work wins when several requests share a pass. */
internal data class GuideRefreshRequest(
    val download: Boolean = true,
    val rebuildChannels: Boolean = false,
    val forcePlaylists: Boolean = false,
    val forceEpg: Boolean = false,
    val forceIds: Set<String> = emptySet(),
    val automatic: Boolean = false,
    val quiet: Boolean = false,
    // Update now downloads all sources. An explicit Full EPG Scan also reparses every file.
    val forceGuideRead: Boolean = forceEpg,
) {
    fun merge(other: GuideRefreshRequest) = GuideRefreshRequest(
        download || other.download, rebuildChannels || other.rebuildChannels,
        forcePlaylists || other.forcePlaylists, forceEpg || other.forceEpg,
        forceIds + other.forceIds, automatic && other.automatic,
        (quiet || automatic) && (other.quiet || other.automatic),
        forceGuideRead || other.forceGuideRead,
    )
}

/**
 * Serial updates with one final match for requests received during their downloads.
 * [drain] must be called again after waiting for the repository lock, and after each download
 * round. Once matching starts, new requests wait for the next batch; an in-flight database
 * stage is never cancelled. Callers await their own batch, not just admission to the queue.
 */
internal class GuideRefreshQueue(
    scope: CoroutineScope,
    run: suspend (GuideRefreshRequest, drain: () -> GuideRefreshRequest?) -> Unit,
) {
    private data class Pending(val request: GuideRefreshRequest, val done: CompletableDeferred<Unit>)
    private val requests = Channel<Pending>(Channel.UNLIMITED)

    init {
        scope.launch {
            val active = ArrayList<CompletableDeferred<Unit>>()
            var followUps = 0
            fun drain(): GuideRefreshRequest? {
                // Bound one batch even if callers keep asking for more during slow downloads.
                if (followUps >= 2) return null
                var merged: GuideRefreshRequest? = null
                while (true) {
                    val item = requests.tryReceive().getOrNull() ?: break
                    active += item.done
                    merged = merged?.merge(item.request) ?: item.request
                }
                if (merged != null) followUps++
                return merged
            }
            try {
                for (first in requests) {
                    followUps = 0
                    active += first.done
                    try {
                        // Fixed window, not a resetting debounce: busy callers cannot starve it.
                        delay(100)
                        val initial = drain()?.let(first.request::merge) ?: first.request
                        followUps = 0
                        run(initial, ::drain)
                        active.forEach { it.complete(Unit) }
                    } catch (e: Exception) {
                        active.forEach { it.completeExceptionally(e) }
                        if (!currentCoroutineContext().isActive) throw e
                    } finally {
                        active.clear()
                    }
                }
            } finally {
                requests.close()
                while (true) {
                    val item = requests.tryReceive().getOrNull() ?: break
                    item.done.cancel()
                }
            }
        }.invokeOnCompletion { cause ->
            requests.close(cause)
            while (true) {
                val item = requests.tryReceive().getOrNull() ?: break
                item.done.cancel()
            }
        }
    }

    suspend fun submit(request: GuideRefreshRequest) {
        val done = CompletableDeferred<Unit>()
        requests.send(Pending(request, done))
        done.await()
    }
}
