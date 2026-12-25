package com.nuvio.tv.livetv.sports

import java.util.Calendar

/**
 * Which side of each time limit the Sports lists are on. The lists only need building again when
 * one of these changes (a game crossing kick-off or full time, a game leaving "coming up", the
 * day turning over), not every time the clock moves on a minute.
 *
 * Every comparison with the time of day in [SportsPageLists.build], [SportsRows.build] and
 * [SportsEventListings.withContext] needs its twin here: a new one there is added here.
 */
internal object SportsClock {
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR

    /** Rebuilt at least this often anyway, which also keeps the saved rows ([SportsRowSnapshot]) fresh. */
    private const val REFRESH_MS = HOUR / 2

    fun pageStamp(
        events: List<SportsEvent>,
        known: List<SportsEvent>,
        matches: Map<String, List<ChannelMatch>>,
        now: Long
    ): Long {
        var stamp = mix(today(now), now / REFRESH_MS)
        fun add(list: List<SportsEvent>) {
            for (ev in list) stamp = mix(stamp, eventBits(ev, matches, now))
        }
        add(events)
        add(known)
        return stamp
    }

    /** The source context's cards go live and end by the clock. */
    fun contextStamp(context: List<SportsEvent>, now: Long): Long {
        var stamp = 0L
        for (ev in context) {
            var bits = if (now >= ev.startMs) 1L else 0L
            val end = ev.endMs
            if (end != null && now >= end) bits = bits or 2L
            stamp = mix(stamp, bits)
        }
        return stamp
    }

    private fun eventBits(ev: SportsEvent, matches: Map<String, List<ChannelMatch>>, now: Long): Long {
        val start = ev.startMs
        var bits = 0
        fun flag(bit: Int, on: Boolean) {
            if (on) bits = bits or (1 shl bit)
        }
        flag(0, start < now)
        flag(1, start >= now - HOUR)
        flag(2, start >= now - 3 * HOUR)
        flag(3, start <= now + 8 * DAY)
        flag(4, start >= now - 7 * DAY)
        flag(5, start >= now - SportsRepository.LEAGUE_BACK_DAYS * DAY)
        flag(6, start >= now - SportsRepository.SEASON_MONTHS * 31L * DAY)
        flag(7, ev.endMs?.let { now >= it } == true)
        var result = bits.toLong()
        // A week-long event is under Live Now only while one of your channels is showing it.
        if (!ev.hasTime && ev.state == GameState.LIVE) matches[ev.id]?.forEach { match ->
            val program = match.program ?: return@forEach
            result = mix(result, if (now >= program.startMs && now < program.stopMs) 1L else 0L)
        }
        return result
    }

    private fun today(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun mix(stamp: Long, value: Long): Long = stamp * 1_000_003L + value
}
