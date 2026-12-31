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

    /** An add-on that has given nothing for this long loses the streams it gave before. */
    internal const val KEEP_MS = 30 * 60_000L

    /** Which add-on a stream is from: its key is "addon:<which add-on>:<game>:<number>". */
    private fun addonOf(m: ChannelMatch): String? = m.channel.key.split(':').getOrNull(1)

    /**
     * A later look's answer over the earlier ones: an add-on that answered replaces its own
     * streams, one that gave nothing (or hasn't answered yet) keeps what it gave before. One
     * that's no longer [asked] (removed, switched off or set up differently) loses its streams.
     * The add-ons stay in the order they were [asked], so rows don't jump about as they answer.
     */
    fun merge(earlier: List<ChannelMatch>, latest: List<ChannelMatch>, asked: Set<String>? = null): List<ChannelMatch> {
        val answered = latest.mapTo(HashSet()) { addonOf(it) }
        val all = latest + earlier.filter { addonOf(it) !in answered && (asked == null || addonOf(it) in asked) }
        if (asked == null) return all
        val place = asked.withIndex().associate { it.value to it.index }
        return all.sortedBy { place[addonOf(it)] ?: Int.MAX_VALUE }
    }

    /** A game's streams, and when each add-on last gave some. */
    class Saved(val streams: List<ChannelMatch>, val givenAt: Map<String?, Long>)

    /**
     * What to keep for a game after (part of) a look. Once the look is [finished], streams from
     * an add-on that has given nothing for [KEEP_MS] go too, except the one [playing].
     */
    fun update(
        saved: Saved?, latest: List<ChannelMatch>, asked: Set<String>?, now: Long, finished: Boolean, playing: String? = null,
    ): Saved {
        val given = saved?.givenAt.orEmpty() + latest.map { addonOf(it) }.distinct().associateWith { now }
        val merged = merge(saved?.streams.orEmpty(), latest, asked)
        val kept = if (!finished) merged else merged.filter {
            now - (given[addonOf(it)] ?: now) <= KEEP_MS || it.channel.key == playing
        }
        val left = kept.mapTo(HashSet()) { addonOf(it) }
        return Saved(kept, given.filterKeys { it in left })
    }

    /**
     * Where the stream called [name], number [index] in its add-on's list before, is in the
     * add-on's new list: the same name in the same place, or else the only one of that name.
     * Null when it can't be told: another feed must not start in its place.
     */
    fun sameStream(names: List<String>, name: String, index: Int): Int? =
        if (names.getOrNull(index) == name) index
        else names.indices.filter { names[it] == name }.singleOrNull()
}
