package com.nuvio.tv.livetv.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** An index for one immutable, published channel-list snapshot. */
internal class ChannelKeyLookup<T>(
    private val allocatePage: (Int) -> Array<Any?> = { arrayOfNulls(it) },
    private val keyOf: (T) -> String,
) {
    /**
     * Open addressing avoids a HashMap entry object per channel. Paging also avoids its
     * large contiguous bucket array, which can fail on fragmented Android 7 heaps.
     * Keys and channels are references to the published list's existing objects.
     */
    private class Snapshot<T>(
        val channels: List<T>,
        private val mask: Int,
        private val pages: Array<Array<Any?>>,
    ) {
        private var lastDuplicates: MutableMap<String, T>? = null

        private fun bucket(key: String): Int {
            val hash = key.hashCode()
            return (hash xor (hash ushr 16)) and mask
        }

        fun add(key: String, channel: T) {
            var bucket = bucket(key)
            while (true) {
                val page = pages[bucket ushr PAGE_BITS]
                val offset = (bucket and PAGE_MASK) * 2
                val existing = page[offset]
                if (existing == null) {
                    page[offset] = key
                    page[offset + 1] = channel
                    return
                }
                if (existing == key) {
                    val duplicates = lastDuplicates ?: HashMap<String, T>().also { lastDuplicates = it }
                    duplicates[key] = channel
                    return
                }
                bucket = (bucket + 1) and mask
            }
        }

        @Suppress("UNCHECKED_CAST")
        fun find(key: String, last: Boolean): T? {
            if (last) lastDuplicates?.get(key)?.let { return it }
            var bucket = bucket(key)
            while (true) {
                val page = pages[bucket ushr PAGE_BITS]
                val offset = (bucket and PAGE_MASK) * 2
                val existing = page[offset] ?: return null
                if (existing == key) return page[offset + 1] as T?
                bucket = (bucket + 1) and mask
            }
        }
    }

    @Volatile private var snapshot: Snapshot<T>? = null
    @Volatile private var indexingDisabled = false

    /** Never build an index on the remote-input thread. A replaced list cancels this work. */
    suspend fun update(
        channels: List<T>,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Default,
    ) = withContext(dispatcher) {
        if (snapshot?.channels === channels) return@withContext
        // Bound this optional optimization, not the playlist. The scan below still sees
        // every channel, including those in a playlist too large to index safely.
        if (indexingDisabled || channels.size > MAX_BUCKETS / 2) {
            snapshot = null
            return@withContext
        }
        val context = currentCoroutineContext()
        try {
            var buckets = 1
            while (buckets < channels.size * 2) buckets *= 2
            val pageCount = (buckets + PAGE_MASK) ushr PAGE_BITS
            val pages = Array(pageCount) {
                context.ensureActive()
                allocatePage(minOf(buckets, PAGE_SIZE) * 2)
            }
            val next = Snapshot<T>(channels, buckets - 1, pages)
            for ((position, channel) in channels.withIndex()) {
                if (position % 64 == 0) context.ensureActive()
                next.add(keyOf(channel), channel)
            }
            context.ensureActive()
            snapshot = next
        } catch (_: OutOfMemoryError) {
            // This cache is optional. Release the old snapshot and avoid repeated build
            // attempts for this screen's lifetime; current-list lookups remain correct.
            snapshot = null
            indexingDisabled = true
        }
    }

    fun find(channels: List<T>, key: String, last: Boolean = false): T? {
        val indexed = snapshot
        return if (indexed?.channels === channels) indexed.find(key, last)
        // The current list wins immediately, even before its background index is ready.
        else if (last) channels.lastOrNull { keyOf(it) == key }
        else channels.firstOrNull { keyOf(it) == key }
    }

    private companion object {
        const val PAGE_BITS = 10
        const val PAGE_SIZE = 1 shl PAGE_BITS
        const val PAGE_MASK = PAGE_SIZE - 1
        // At most 2,048 references per page (8-16 KiB), 1,024 pages in total.
        const val MAX_BUCKETS = 1 shl 20
    }
}
