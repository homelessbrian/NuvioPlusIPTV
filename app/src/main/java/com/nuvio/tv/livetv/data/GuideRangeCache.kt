package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import java.util.IdentityHashMap

/**
 * Extra guide hours belong to recently browsed channels, never to an all-channel time span.
 * Accessed under the repository's range mutex. The database remains the complete guide.
 */
internal class GuideRangeCache(
    private val maxChannels: Int = 400,
    private val maxPrograms: Int = 80_000
) {
    data class Window(val from: Long, val to: Long) {
        fun contains(from: Long, to: Long) = from >= this.from && to <= this.to
        fun includes(p: EpgProgram) = p.stopMs > from && p.startMs < to
    }

    private val windows = LinkedHashMap<String, Window>(16, 0.75f, true)

    fun covers(channel: String, from: Long, to: Long): Boolean = windows[channel]?.contains(from, to) == true

    /** Reuse the common overlap. Gaps, new channels and two missing sides need a complete read. */
    fun missingEdge(channels: List<String>, page: Window): Window {
        var from = page.from
        var to = page.to
        for (key in channels) {
            val cached = windows[key] ?: return page
            from = maxOf(from, cached.from)
            to = minOf(to, cached.to)
            if (from >= to) return page
        }
        return when {
            from > page.from && to == page.to -> Window(page.from, from)
            to < page.to && from == page.from -> Window(to, page.to)
            else -> page
        }
    }

    fun record(channels: Collection<String>, from: Long, to: Long) {
        channels.forEach { windows[it] = Window(from, to) }
    }

    /** An archive can add rows without proving that it supplied every show in that interval. */
    fun track(channel: String) {
        val known = windows.remove(channel)
        windows[channel] = known ?: Window(Long.MAX_VALUE, Long.MIN_VALUE)
    }

    /** A schedule or catch-up window may still have an owner behind the player. */
    fun releaseForPlayback(
        current: Map<String, List<EpgProgram>>,
        pinned: Map<String, List<Window>>
    ): Map<String, List<EpgProgram>> {
        windows.clear()
        return buildMap {
            pinned.forEach { (key, ranges) ->
                val kept = current[key].orEmpty().filter { p -> ranges.any { it.includes(p) } }
                if (kept.isNotEmpty()) put(key, kept)
                // Track cost, without claiming coverage outside the actual pinned intervals.
                track(key)
            }
        }
    }

    fun clear() = windows.clear()
    fun removeAll(channels: Collection<String>) = channels.forEach { windows.remove(it) }
    fun channels(): Set<String> = windows.keys.toSet()

    data class Retained(val programs: Map<String, List<EpgProgram>>, val incomplete: Set<String>)

    /** A new all-channel baseline must union, rather than replace, browsed hours. */
    fun mergeBase(
        read: Map<String, List<EpgProgram>>,
        keep: Map<String, List<EpgProgram>>,
        base: Window,
        visible: Set<String> = emptySet(),
        viewport: Window? = null,
        basePrograms: Map<String, List<EpgProgram>>? = null,
        pinnedWindows: Map<String, List<Window>> = emptyMap()
    ): Retained {
        var merged: HashMap<String, List<EpgProgram>>? = null
        val shared = IdentityHashMap<List<EpgProgram>, IdentityHashMap<List<EpgProgram>, List<EpgProgram>>>()
        // A complete now/next read already contains everything an off-screen, uncached
        // channel will retain. Only merge old lists that can contribute browsed hours.
        val candidates = if (basePrograms === read) windows.keys + visible + pinnedWindows.keys else keep.keys
        for (channel in candidates) {
            val list = keep[channel] ?: continue
            val current = read[channel]
            val combined = if (current.isNullOrEmpty() || current === list) list else shared.getOrPut(current) { IdentityHashMap() }
                .getOrPut(list) { mergeGuideShows(current, list) }
            if (combined !== current) {
                val next = merged ?: HashMap(read).also { merged = it }
                next[channel] = combined
            }
        }
        // With an explicit baseline, every unchanged list is already retained as-is.
        return retain(merged ?: read, base, visible, viewport, trimBase = true, baseProgramsFor = basePrograms?.let { it::get },
            pinnedWindows = pinnedWindows, trimKeys = candidates.takeIf { basePrograms === read })
    }

    /**
     * Evicted channels keep now/next, including the playing channel. Currently visible channels
     * are evicted last and first shrink to their viewport instead of going blank. A pathological
     * viewport may itself exceed the programme target; it is still limited to these channels and
     * hours, rather than retaining entire groups' days to satisfy that target.
     */
    fun retain(
        programs: Map<String, List<EpgProgram>>,
        base: Window,
        visible: Set<String> = emptySet(),
        viewport: Window? = null,
        trimBase: Boolean = false,
        baseProgramsFor: ((String) -> List<EpgProgram>?)? = null,
        pinnedWindows: Map<String, List<Window>> = emptyMap(),
        // Lower limits for one call: 0 and 0 let go of every browsed channel that isn't on screen.
        maxChannels: Int = this.maxChannels,
        maxPrograms: Int = this.maxPrograms,
        trimKeys: Collection<String>? = null
    ): Retained {
        var next: HashMap<String, List<EpgProgram>>? = null
        val incomplete = HashSet<String>()
        val filtered = IdentityHashMap<List<EpgProgram>, MutableMap<Triple<Window?, List<Window>, List<EpgProgram>?>, List<EpgProgram>>>()
        fun shownWindows(channel: String): List<Window> {
            val pins = pinnedWindows[channel].orEmpty()
            return viewport?.takeIf { channel in visible }?.let { pins + it } ?: pins
        }
        fun isBase(p: EpgProgram, baseline: List<EpgProgram>?) = if (baseProgramsFor == null) base.includes(p)
            else baseline.orEmpty().any { it.startMs == p.startMs }
        fun keep(channel: String, extra: Window?) {
            val list = (next ?: programs)[channel] ?: return
            val baseline = baseProgramsFor?.invoke(channel)
            if (list === baseline) return
            val shown = shownWindows(channel)
            val byWindow = filtered.getOrPut(list) { HashMap() }
            val kept = byWindow.getOrPut(Triple(extra, shown, baseline)) {
                fun keepProgram(p: EpgProgram) = isBase(p, baseline) || extra?.includes(p) == true || shown.any { it.includes(p) }
                if (list.all(::keepProgram)) list else list.filter(::keepProgram)
            }
            if (kept !== list) {
                val out = next ?: HashMap(programs).also { next = it }
                if (kept.isEmpty()) out.remove(channel) else out[channel] = kept
            }
        }

        if (trimBase) {
            val known = windows.toMap()
            (trimKeys ?: programs.keys).forEach { keep(it, known[it]) }
        }
        val costs = HashMap<String, Int>()
        windows.keys.forEach { channel ->
            val baseline = baseProgramsFor?.invoke(channel)
            costs[channel] = (next ?: programs)[channel].orEmpty().count { !isBase(it, baseline) }
        }
        var count = costs.values.sum()
        // Snapshot iteration: access-order lookups above may change recency, removals below do.
        while (windows.size > maxChannels || count > maxPrograms) {
            val candidate = windows.keys.firstOrNull { it !in visible && it !in pinnedWindows }
            if (candidate == null) {
                // Retain just the displayed hours if a long full-group prefetch filled the budget.
                windows.keys.toList().forEach { channel ->
                    val shown = shownWindows(channel)
                    keep(channel, null)
                    incomplete += channel
                    val known = windows[channel]!!
                    val baseline = baseProgramsFor?.invoke(channel)
                    val covered = shown.mapNotNull { window ->
                        val from = maxOf(known.from, window.from)
                        val to = minOf(known.to, window.to)
                        if (from < to) Window(from, to) else null
                    }
                    // A prefetch can finish before the new viewport's query. Keeping any rows
                    // already there must not claim that the missing hours were read as well.
                    if (covered.isNotEmpty()) windows[channel] = covered.last()
                    else if ((next ?: programs)[channel].orEmpty().any { !isBase(it, baseline) }) {
                        // Visible rows can predate the latest complete read. Keep charging them
                        // to the budget, without claiming any interval is fully covered.
                        windows[channel] = Window(Long.MAX_VALUE, Long.MIN_VALUE)
                    } else windows.remove(channel)
                }
                break
            }
            windows.remove(candidate)
            count -= costs.remove(candidate) ?: 0
            keep(candidate, null)
            incomplete += candidate
        }
        return Retained(next ?: programs, incomplete)
    }
}

/**
 * [current] plus the shows of [added] that have their own time: one starting when a current show
 * does, or running over one, is left out. So while an update is bringing in a new guide, a row
 * doesn't show the old listings and the new ones on top of each other.
 */
internal fun mergeGuideShows(current: List<EpgProgram>?, added: List<EpgProgram>): List<EpgProgram> {
    if (current === added) return added
    if (current.isNullOrEmpty()) return added
    val sorted = current.sortedBy { it.startMs }
    val starts = LongArray(sorted.size) { sorted[it].startMs }
    // The latest end among each show and those before it.
    val ends = LongArray(sorted.size)
    var latest = Long.MIN_VALUE
    sorted.forEachIndexed { i, show -> latest = maxOf(latest, show.stopMs); ends[i] = latest }
    fun taken(show: EpgProgram): Boolean {
        if (starts.binarySearch(show.startMs) >= 0) return true
        // The shows that start before this one ends: does any of them run past its start?
        val at = starts.binarySearch(show.stopMs)
        var last = if (at >= 0) at - 1 else -at - 2
        while (last >= 0 && starts[last] >= show.stopMs) last--
        return last >= 0 && ends[last] > show.startMs
    }
    val extra = added.filterNot(::taken)
    return if (extra.isEmpty()) current else (current + extra).sortedBy { it.startMs }
}

/**
 * A row on screen ([shown]) after [read] has just been read for it: what was read replaces
 * whatever it overlaps, and the rest of the row (past shows, hours not read this time) stays.
 * A show read again unchanged keeps its record, with any details already loaded.
 */
internal fun updateGuideShows(shown: List<EpgProgram>?, read: List<EpgProgram>): List<EpgProgram> {
    if (shown === read || shown.isNullOrEmpty()) return read
    val known = shown.associateBy { it.startMs }
    val fresh = read.map { new ->
        known[new.startMs]?.takeIf {
            it.stopMs == new.stopMs && it.title == new.title &&
                // A catch-up read can bring the id a replay needs: that record is the better one.
                (new.providerProgramId == null || new.providerProgramId == it.providerProgramId)
        } ?: new
    }
    val merged = mergeGuideShows(fresh, shown)
    val same = merged.size == shown.size && merged.indices.all { merged[it] === shown[it] }
    return if (same) shown else merged
}
