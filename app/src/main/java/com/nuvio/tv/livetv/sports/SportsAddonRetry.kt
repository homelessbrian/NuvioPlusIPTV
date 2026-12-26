package com.nuvio.tv.livetv.sports

/** How often an open game page asks your sports add-ons again, and for how long. */
internal object SportsAddonRetry {
    private const val SOON = 90_000L
    private const val LATER = 5 * 60_000L
    private const val MUCH_LATER = 15 * 60_000L
    /** Looks for a game that's long under way (or has no time) before giving up on it. */
    private const val MIN_ROUNDS = 20
    /** Looking goes on this long past the start: feeds appear, or are added to, around then. */
    private const val AFTER_START = 30 * 60_000L

    /**
     * The wait before asking again, or null to stop. [rounds] is how often they've been asked;
     * [found]: at least one add-on has given something (the others may still be to come).
     */
    fun nextDelayMs(ev: SportsEvent, rounds: Int, found: Boolean, now: Long): Long? {
        if (ev.state == GameState.POST) return null
        if (!ev.hasTime || now >= ev.startMs + AFTER_START) {
            return if (found || rounds >= MIN_ROUNDS) null else SOON
        }
        val toStart = ev.startMs - now
        val wait = when {
            toStart > 2 * 3_600_000L -> MUCH_LATER
            toStart > 30 * 60_000L -> LATER
            else -> SOON
        }
        return if (found) maxOf(wait, LATER) else wait
    }

    /**
     * A later look's answer over the earlier ones: an add-on that answered replaces its own
     * streams, one that gave nothing this time keeps what it gave before. One that's no longer
     * [asked] (removed or switched off) loses its streams.
     */
    fun merge(earlier: List<ChannelMatch>, latest: List<ChannelMatch>, asked: Set<String>? = null): List<ChannelMatch> {
        // A stream's key is "addon:<which add-on>:<game>:<number>".
        fun addon(m: ChannelMatch) = m.channel.key.split(':').getOrNull(1)
        val answered = latest.mapTo(HashSet()) { addon(it) }
        return latest + earlier.filter { addon(it) !in answered && (asked == null || addon(it) in asked) }
    }
}
