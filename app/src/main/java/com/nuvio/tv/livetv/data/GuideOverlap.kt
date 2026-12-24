package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.EpgProgram
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Doing two parts of a guide update at once, when the device has room for it. */
internal object GuideOverlap {
    /** Free memory Android must have above the level it calls low. */
    const val MIN_FREE_BYTES = 384L * 1024 * 1024
    /**
     * Free room under the app's own memory limit: more than twice the highest heap use measured
     * over a whole update of three guides of 330,000 listings (86 MB).
     */
    const val MIN_FREE_HEAP_BYTES = 192L * 1024 * 1024
    /** A 1 GB box reports under this, a 2 GB one over it. */
    const val MIN_TOTAL_BYTES = 1536L * 1024 * 1024
    const val MAX_WAITING_SHOWS = 4_000
    private const val MIN_CORES = 4

    /**
     * Whether a second task may start now, going by the room there really is: a box with a small
     * app limit but plenty free (384 MB limit, 4 GB fitted) has it. [availableBytes] and
     * [thresholdBytes] are Android's free memory and the level at which it calls itself low.
     */
    fun hasRoom(
        lowRamDevice: Boolean,
        lowMemory: Boolean,
        totalBytes: Long,
        availableBytes: Long,
        thresholdBytes: Long,
        heapUsedBytes: Long,
        heapMaxBytes: Long,
        playing: Boolean,
        cores: Int,
    ): Boolean = !lowRamDevice && !lowMemory && !playing && cores >= MIN_CORES &&
        totalBytes >= MIN_TOTAL_BYTES &&
        availableBytes - thresholdBytes >= MIN_FREE_BYTES &&
        heapMaxBytes - heapUsedBytes >= MIN_FREE_HEAP_BYTES

    /**
     * The priority for a second reading thread, given the updating thread's own ([own], higher
     * numbers give way): a few steps below it, so the screen is served first when the processor
     * is busy, but short of Android's background group (10), which would starve it.
     */
    fun helperPriority(own: Int): Int = if (own >= 9) own else minOf(own + 4, 9)

    /** How long each side worked, for the report. */
    class Timing(val readMs: Long, val storeMs: Long, val totalMs: Long)

    class Outcome<T>(val value: T, val timing: Timing)

    private class Stopped : RuntimeException(null, null, false, false)

    /**
     * Runs [produce], handing each batch it emits to [consume] on the calling thread (which owns the
     * database transaction). With [overlap], [produce] runs on its own thread and reads ahead by at
     * most [maxWaiting] shows; without it, both take turns on this thread. While [mayReadAhead] is
     * false (a channel was started part-way), the two threads take turns too. Whatever either side
     * throws reaches the caller, after the other side has stopped.
     */
    fun <T> run(
        overlap: Boolean,
        produce: (emit: (String, List<EpgProgram>) -> Unit) -> T,
        consume: (String, List<EpgProgram>) -> Unit,
        maxWaiting: Int = MAX_WAITING_SHOWS,
        mayReadAhead: () -> Boolean = { true },
    ): Outcome<T> {
        val started = System.nanoTime()
        var storeNanos = 0L
        fun store(id: String, shows: List<EpgProgram>) {
            val at = System.nanoTime()
            try { consume(id, shows) } finally { storeNanos += System.nanoTime() - at }
        }
        fun millis(nanos: Long) = nanos / 1_000_000
        if (!overlap) {
            val value = produce(::store)
            val total = System.nanoTime() - started
            return Outcome(value, Timing(millis(total - storeNanos), millis(storeNanos), millis(total)))
        }

        val lock = ReentrantLock()
        val changed = lock.newCondition()
        val queue = ArrayDeque<Pair<String, List<EpgProgram>>>()
        var waiting = 0
        var storing = false
        var done = false
        var stop = false
        var value: T? = null
        var failure: Throwable? = null
        var readNanos = 0L
        val priority = runCatching { android.os.Process.getThreadPriority(android.os.Process.myTid()) }.getOrNull()

        val reader = Thread({
            priority?.let { runCatching { android.os.Process.setThreadPriority(helperPriority(it)) } }
            val at = System.nanoTime()
            var blocked = 0L
            try {
                value = produce { id, shows ->
                    lock.withLock {
                        // An empty queue always takes a batch, however long one channel's run is.
                        val from = System.nanoTime()
                        while (!stop && queue.isNotEmpty() && waiting + shows.size > maxWaiting) changed.await()
                        blocked += System.nanoTime() - from
                        if (stop) throw Stopped()
                        queue.addLast(id to shows)
                        waiting += shows.size
                        changed.signalAll()
                        val held = System.nanoTime()
                        while (!stop && !mayReadAhead() && (queue.isNotEmpty() || storing)) changed.await()
                        blocked += System.nanoTime() - held
                        if (stop) throw Stopped()
                    }
                }
            } catch (t: Throwable) {
                failure = t
            } finally {
                readNanos = System.nanoTime() - at - blocked
                lock.withLock { done = true; changed.signalAll() }
            }
        }, "nuvio-guide-read")
        reader.start()
        try {
            while (true) {
                val next = lock.withLock {
                    while (queue.isEmpty() && !done) changed.await()
                    queue.removeFirstOrNull()?.also {
                        waiting -= it.second.size
                        storing = true
                        changed.signalAll()
                    }
                } ?: break
                store(next.first, next.second)
                lock.withLock { storing = false; changed.signalAll() }
            }
        } finally {
            // Also when storing threw: the reader must be gone before the caller cleans up.
            lock.withLock { stop = true; queue.clear(); changed.signalAll() }
            reader.join()
        }
        failure?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return Outcome(value as T, Timing(millis(readNanos), millis(storeNanos), millis(System.nanoTime() - started)))
    }
}
