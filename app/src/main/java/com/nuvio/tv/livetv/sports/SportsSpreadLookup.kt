package com.nuvio.tv.livetv.sports

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Asks for the line of games as they come on screen without one: one small request a game, three at a time, and never
 * again once it is known. Answers go out together, when the remote is [still]: each time they do, the cards on screen
 * are drawn again.
 *
 * [ask]: a game's line, or null when ESPN has none for it; throws when it couldn't be reached.
 */
internal class SportsSpreadLookup(
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val still: suspend () -> Unit = {},
    private val learned: () -> Unit = {},
    private val scoreboardsMs: Long = 10_000L,
    private val ask: suspend (SportsEvent) -> SportsSpreads.Line?,
) {
    /** When a game may be asked for again. */
    private val again = ConcurrentHashMap<String, Long>()
    private val found = ConcurrentHashMap<String, SportsSpreads.Line>()
    private val gate = Semaphore(3)
    private val publishing = AtomicBoolean()

    /** From one coroutine at a time. */
    fun want(game: SportsEvent) {
        if (!SportsSpreads.missing(game, now()) || (again[game.id] ?: 0L) > now()) return
        // Also what stops a second request while this one is under way, and how soon a failed one is tried again.
        again[game.id] = now() + RETRY_MS
        scope.launch {
            if (game.state == GameState.PRE) {
                // The scoreboards are asked for as the page opens, and have most of them.
                delay(scoreboardsMs)
                if (!SportsSpreads.missing(game, now())) return@launch
            }
            val line = gate.withPermit {
                try {
                    ask(game)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@launch
                }
            }
            if (line?.closed != true) again[game.id] = now() + when (game.state) {
                GameState.LIVE -> LIVE_MS
                GameState.PRE -> AHEAD_MS
                else -> OVER_MS
            }
            // Without a closing line, the last one the app saw before the start is as good.
            if (line == null || (!line.closed && SportsSpreads.lines.value[game.id] != null)) return@launch
            found[game.id] = line
            publish()
        }
    }

    private suspend fun publish() {
        if (!publishing.compareAndSet(false, true)) return
        try {
            delay(TOGETHER_MS)
            still()
        } finally {
            publishing.set(false)
        }
        val batch = HashMap(found)
        SportsSpreads.learn(batch)
        batch.forEach { (id, line) -> found.remove(id, line) }
        learned()
    }

    internal companion object {
        const val RETRY_MS = 2 * 60_000L
        const val LIVE_MS = 15 * 60_000L
        const val AHEAD_MS = 3_600_000L
        const val OVER_MS = 12 * 3_600_000L
        const val TOGETHER_MS = 300L
    }
}
