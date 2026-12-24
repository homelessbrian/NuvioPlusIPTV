package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The next guide file, read on its own thread while the current one is still being stored (the
 * database takes one writer, so only the reading can happen early). It reads no further ahead than
 * [maxWaiting] shows, which wait in memory; once the guide's turn comes, [replay] hands them on
 * exactly as parsing the file would, while the reading carries on in front of it. So storing a
 * guide starts with shows already waiting, and nothing is written to a file in between.
 *
 * Which channels the matching wants isn't known while reading, so more than that is kept and
 * [replay] drops what turns out not to be wanted.
 */
internal class GuideAhead private constructor(private val maxWaiting: Int) {
    private lateinit var thread: Thread
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    private val events = ArrayDeque<Any>()
    private var waiting = 0
    private var attached = false
    private var cancelled = false
    /** It ended before anyone used it: there is nothing to replay. */
    private var unusable = false
    private var resting = false

    /** Why the early read didn't finish, for the report. */
    @Volatile var failure: String? = null
        private set

    private class Stop : RuntimeException(null, null, false, false)

    private class Select(val channels: Map<String, XmltvChannel>)
    private class Later(val channel: XmltvChannel)
    private class Shows(val id: String, val shows: List<EpgProgram>)
    private class End(val result: XmltvResult)
    private class Failed(val cause: Throwable)

    /**
     * Takes the early read into use. False: it stopped before this, there is nothing to replay,
     * so read the file. After true it runs to the file's end, and [replay] must be called.
     */
    fun attach(): Boolean = lock.withLock {
        if (unusable || cancelled) false else { attached = true; changed.signalAll(); true }
    }

    /** Stops the read and lets go of what waits. Safe to call more than once. */
    fun discard() {
        lock.withLock { cancelled = true; events.clear(); waiting = 0; changed.signalAll() }
        thread.join()
    }

    /** Shows read and not yet taken. */
    fun waitingShows(): Int = lock.withLock { waiting }

    /** For tests: the reading thread has ended, or waits for room or for its turn. */
    fun idle(): Boolean = !thread.isAlive || lock.withLock { resting }

    /** The calls [XmltvParser.parse] would have made for this file, in the same order. */
    fun replay(
        keepUnlisted: (String) -> Boolean,
        onPrograms: (String, List<EpgProgram>) -> Unit,
        selectLater: (XmltvChannel) -> Boolean,
        selectChannels: (Map<String, XmltvChannel>) -> Set<String>?,
    ): XmltvResult {
        var wanted: Set<String>? = null
        val wantedLater = HashSet<String>()
        val unlisted = HashMap<String, Boolean>()
        // A channel's run is handed over whole, even where a channel dropped here split it in the file.
        var runId: String? = null
        var run = ArrayList<EpgProgram>()
        fun flush() {
            val id = runId ?: return
            for (i in 1 until run.size) if (run[i - 1].startMs > run[i].startMs) { run.sortBy { it.startMs }; break }
            onPrograms(id, run)
            run = ArrayList()
            runId = null
        }
        while (true) {
            val event = lock.withLock {
                while (events.isEmpty() && !cancelled) changed.await()
                if (cancelled) throw IllegalStateException("The early guide read was discarded")
                events.removeFirst().also {
                    if (it is Shows) waiting -= it.shows.size
                    changed.signalAll()
                }
            }
            when (event) {
                is Select -> wanted = selectChannels(event.channels)
                is Later -> if (selectLater(event.channel)) wantedLater += event.channel.id
                is Shows -> {
                    val id = event.id
                    val chosen = wanted
                    val keep = if (chosen != null) id in chosen || id in wantedLater
                        else unlisted.getOrPut(id) { keepUnlisted(id) }
                    if (keep) {
                        if (runId != id) { flush(); runId = id }
                        run.addAll(event.shows)
                    }
                }
                is End -> {
                    flush()
                    return XmltvResult(event.result.channels, emptyMap(), event.result.error, event.result.programChannelIds)
                }
                is Failed -> throw event.cause
            }
        }
    }

    companion object {
        /**
         * How many shows may wait in memory: about a tenth of a big guide, some 25 MB. Enough that
         * storing never starts with nothing to store; the reading then keeps in front of it.
         */
        const val MAX_WAITING_SHOWS = 40_000
        private const val LOOK_AGAIN_MS = 250L

        /**
         * Starts reading, once [after] (the read before this one) has read its own file to the
         * end. [keepChannel] and [keepUnlisted] must keep at least what the matching will want;
         * they run on the new thread. [mayContinue] is asked between channels: false stops a read
         * nobody uses yet, and makes one in use read only as fast as its shows are taken.
         */
        fun start(
            open: () -> InputStream,
            windowStartMs: Long,
            windowEndMs: Long,
            keepChannel: (XmltvChannel) -> Boolean,
            keepUnlisted: (String) -> Boolean,
            mayContinue: () -> Boolean,
            maxWaiting: Int = MAX_WAITING_SHOWS,
            after: GuideAhead? = null,
        ): GuideAhead {
            val ahead = GuideAhead(maxWaiting)
            val priority = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()
            ahead.thread = Thread({
                priority?.let { runCatching { android.os.Process.setThreadPriority(it) } }
                ahead.read(open, windowStartMs, windowEndMs, keepChannel, keepUnlisted, mayContinue, after)
            }, "nuvio-guide-ahead")
            ahead.thread.start()
            return ahead
        }
    }

    /** Waits for [after]'s thread, a little at a time so a discard is noticed. */
    private fun awaitTurn(after: GuideAhead?, mayContinue: () -> Boolean) {
        after ?: return
        lock.withLock { resting = true }
        try {
            while (after.thread.isAlive) {
                after.thread.join(LOOK_AGAIN_MS)
                lock.withLock {
                    if (cancelled) throw Stop()
                    if (!attached && !mayContinue()) { unusable = true; throw Stop() }
                }
            }
        } finally {
            lock.withLock { resting = false }
        }
    }

    /** Adds [event], waiting first while as many shows wait as may. */
    private fun put(event: Any, shows: Int, mayContinue: () -> Boolean) = lock.withLock {
        while (true) {
            if (cancelled) throw Stop()
            val allowed = mayContinue()
            // Not in use yet, and something started that needs the room: give up.
            if (!attached && !allowed) { unusable = true; throw Stop() }
            // In use: with the room gone it reads only as fast as its shows are taken.
            val limit = if (allowed) maxWaiting else 0
            if (shows == 0 || waiting == 0 || waiting + shows <= limit) break
            resting = true
            try { changed.await(LOOK_AGAIN_MS, TimeUnit.MILLISECONDS) } finally { resting = false }
        }
        events.addLast(event)
        waiting += shows
        changed.signalAll()
    }

    private fun read(
        open: () -> InputStream,
        windowStartMs: Long,
        windowEndMs: Long,
        keepChannel: (XmltvChannel) -> Boolean,
        keepUnlisted: (String) -> Boolean,
        mayContinue: () -> Boolean,
        after: GuideAhead?,
    ) {
        try {
            awaitTurn(after, mayContinue)
            val result = open().use { input ->
                XmltvParser.parse(
                    input, windowStartMs, windowEndMs,
                    keepUnlisted = keepUnlisted,
                    onPrograms = { id, shows ->
                        // One channel's run may be longer than what may wait: it goes on in parts.
                        var from = 0
                        while (from < shows.size) {
                            val to = minOf(shows.size, from + maxOf(1, maxWaiting))
                            put(Shows(id, if (from == 0 && to == shows.size) shows else shows.subList(from, to).toList()), to - from, mayContinue)
                            from = to
                        }
                    },
                    selectLater = { channel ->
                        put(Later(channel), 0, mayContinue)
                        keepChannel(channel)
                    },
                    selectChannels = { channels ->
                        put(Select(LinkedHashMap(channels)), 0, mayContinue)
                        if (channels.isEmpty()) null
                        else channels.values.filter(keepChannel).mapTo(HashSet()) { it.id }
                    },
                )
            }
            put(End(result), 0, mayContinue)
        } catch (t: Throwable) {
            // Out of memory, an unreadable file, playback started. Before it is in use, the file is
            // simply read the usual way later. In use, whoever replays it is told.
            failure = if (t is Stop) "stopped" else t.javaClass.simpleName
            lock.withLock {
                if (!attached || t is Stop) {
                    unusable = true
                    events.clear()
                    waiting = 0
                } else {
                    events.addLast(Failed(t))
                }
                changed.signalAll()
            }
        }
    }
}
