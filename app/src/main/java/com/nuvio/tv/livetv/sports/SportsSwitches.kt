package com.nuvio.tv.livetv.sports

/** The games waiting to be switched to (see [SportsHost]). */
internal object SportsSwitches {
    /** This long after the start, a switch (or its reminder) is no longer offered. */
    const val LATE_MS = 10 * 60_000L

    /** [ev] can still be switched to: not postponed or cancelled, not finished, not long started. */
    fun stillOn(ev: SportsEvent, now: Long): Boolean =
        ev.state != GameState.OFF && ev.state != GameState.POST && now < ev.startMs + LATE_MS

    /**
     * [pending] with [next] added. Every game keeps its own switch; of two that start at the same
     * moment the newer one wins, as the TV can only go to one.
     */
    fun <T> add(pending: List<Pair<SportsEvent, T>>, next: Pair<SportsEvent, T>): List<Pair<SportsEvent, T>> =
        pending.filterNot { it.first.id == next.first.id || it.first.startMs == next.first.startMs } + next
}
