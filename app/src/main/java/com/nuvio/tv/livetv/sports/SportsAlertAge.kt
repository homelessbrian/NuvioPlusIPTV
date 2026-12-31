package com.nuvio.tv.livetv.sports

/**
 * Scoring alerts compare a league's games with the copy held from the check before. That copy can
 * be old: saved before the app was closed, or held while the app sat in the background, where
 * scores aren't read. A game that finished or scored in between isn't news any more, so an alert
 * is only raised when the copy before is recent.
 */
internal object SportsAlertAge {
    /** Longer than any gap between two checks of a league with a game on. */
    const val RECENT_MS = 10 * 60_000L

    /** Whether the games last checked at [lastCheckedAt] are recent enough at [now] to alert on a change from them. */
    fun recent(lastCheckedAt: Long, now: Long): Boolean = lastCheckedAt > 0L && now - lastCheckedAt <= RECENT_MS

    /** Until when alerts from the delayed scores stay quiet for a league whose copy was old at [now]. */
    fun quietUntil(now: Long, scoreDelayMs: Long): Long = now + scoreDelayMs.coerceAtLeast(0L) + 60_000L
}
