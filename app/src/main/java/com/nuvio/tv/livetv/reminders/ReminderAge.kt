package com.nuvio.tv.livetv.reminders

/**
 * A reminder's message closes by itself after two minutes on screen. The checks that raise it
 * keep running while the app is in the background, where nothing is drawn, so a reminder that
 * came due there used to wait and show on the way back, however much later. Its age is counted
 * from when it came due instead.
 */
internal object ReminderAge {
    /** How long a reminder's message stays up. */
    const val SHOW_MS = 120_000L

    /** After the message's own two minutes, so the two never race while it is on screen. */
    private const val SLACK_MS = 30_000L

    /** Whether a reminder that came due at [dueAt] is too old to show (or keep showing) at [now]. */
    fun expired(dueAt: Long, now: Long): Boolean = dueAt > 0L && now - dueAt > SHOW_MS + SLACK_MS
}
