package com.nuvio.tv.livetv.ui

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChannelKeyLookupTest {
    private data class Channel(val key: String, val name: String = key)

    @Test
    fun `a queued index does not block access to updated channels`() = runBlocking {
        val tasks = ArrayDeque<Runnable>()
        val worker = object : kotlinx.coroutines.CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                tasks.addLast(block)
            }
        }
        val lookup = ChannelKeyLookup<Channel> { it.key }
        val old = listOf(Channel("same", "Old"), Channel("removed"))
        val latest = listOf(Channel("same", "Current"))
        lookup.update(old)
        val queued = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            lookup.update(latest, worker)
        }
        assertEquals(1, tasks.size)
        assertSame(latest.single(), lookup.find(latest, "same"))
        assertNull(lookup.find(latest, "removed"))
        tasks.removeFirst().run()
        queued.join()
        assertSame(latest.single(), lookup.find(latest, "same"))
    }

    @Test
    fun `lookups work immediately before any index is built`() {
        val channels = listOf(Channel("one"), Channel("two"), Channel("one", "duplicate"))
        val lookup = ChannelKeyLookup<Channel> { it.key }
        for (key in listOf("one", "two", "missing")) {
            assertSame(channels.firstOrNull { it.key == key }, lookup.find(channels, key))
            assertSame(channels.lastOrNull { it.key == key }, lookup.find(channels, key, last = true))
        }
    }

    @Test
    fun `indexed lookups preserve the first duplicate and original channel objects`() = runBlocking {
        val channels = listOf(Channel("one"), Channel("two"), Channel("one", "duplicate"))
        val lookup = ChannelKeyLookup<Channel> { it.key }
        lookup.update(channels)
        assertSame(channels[0], lookup.find(channels, "one"))
        assertSame(channels[2], lookup.find(channels, "one", last = true))
        assertSame(channels[1], lookup.find(channels, "two"))
        assertNull(lookup.find(channels, "missing"))
    }

    @Test
    fun `keys keep exact case and allow empty or colliding strings`() = runBlocking {
        val channels = listOf(Channel(""), Channel("ESPN"), Channel("espn"), Channel("Aa"), Channel("BB"))
        val lookup = ChannelKeyLookup<Channel> { it.key }
        lookup.update(channels)
        for (channel in channels) assertSame(channel, lookup.find(channels, channel.key))
        assertNull(lookup.find(channels, "Espn"))
    }

    @Test
    fun `equal replacement lists return their own objects before the new index is ready`() = runBlocking {
        val original = listOf(Channel("one"))
        val replacement = listOf(Channel("one"))
        assertEquals(original, replacement)
        assertNotSame(original[0], replacement[0])
        val lookup = ChannelKeyLookup<Channel> { it.key }
        lookup.update(original)
        assertSame(replacement[0], lookup.find(replacement, "one"))
        lookup.update(replacement)
        assertSame(replacement[0], lookup.find(replacement, "one"))
    }

    @Test
    fun `renamed removed and different profile channels take effect immediately`() = runBlocking {
        val old = listOf(Channel("shared", "Old name"), Channel("removed"))
        val replacement = listOf(Channel("shared", "New name"), Channel("other-profile"))
        val lookup = ChannelKeyLookup<Channel> { it.key }
        lookup.update(old)
        assertSame(replacement[0], lookup.find(replacement, "shared"))
        assertNull(lookup.find(replacement, "removed"))
        assertSame(replacement[1], lookup.find(replacement, "other-profile"))
        lookup.update(replacement)
        assertSame(replacement[0], lookup.find(replacement, "shared"))
        assertNull(lookup.find(replacement, "removed"))
    }

    @Test
    fun `empty snapshots release the old index and never return removed channels`() = runBlocking {
        val calls = AtomicInteger()
        val lookup = ChannelKeyLookup<Channel> { calls.incrementAndGet(); it.key }
        val old = listOf(Channel("one"))
        lookup.update(old)
        val empty = emptyList<Channel>()
        assertNull(lookup.find(empty, "one"))
        lookup.update(empty)
        calls.set(0)
        assertNull(lookup.find(empty, "one"))
        assertEquals(0, calls.get())
        assertSame(old[0], lookup.find(old, "one"))
        assertEquals(1, calls.get()) // The released snapshot is scanned, not retained.
    }

    @Test
    fun `changing snapshots match the original scan before and after indexing`() = runBlocking {
        val random = Random(712)
        val lookup = ChannelKeyLookup<Channel> { it.key }
        repeat(100) { revision ->
            val channels = List(random.nextInt(0, 200)) { Channel("key-${random.nextInt(40)}", "Revision $revision item $it") }
            for (key in (0..40).map { "key-$it" }) {
                assertSame(channels.firstOrNull { it.key == key }, lookup.find(channels, key))
            }
            lookup.update(channels)
            for (key in (0..40).map { "key-$it" }) {
                assertSame(channels.firstOrNull { it.key == key }, lookup.find(channels, key))
            }
        }
    }

    @Test
    fun `index construction runs off the caller thread`() = runBlocking {
        val caller = Thread.currentThread()
        val builder = AtomicReference<Thread>()
        val lookup = ChannelKeyLookup<Channel> { builder.set(Thread.currentThread()); it.key }
        lookup.update(listOf(Channel("one")))
        assertNotSame(caller, builder.get())
    }

    @Test
    fun `a large indexed playlist is not scanned again for hits or misses`() = runBlocking {
        val calls = AtomicInteger()
        val channels = List(58_637) { Channel("key-$it") }
        val lookup = ChannelKeyLookup<Channel> { calls.incrementAndGet(); it.key }
        lookup.update(channels)
        assertEquals(channels.size, calls.get())
        calls.set(0)
        repeat(100) {
            for (channel in channels.takeLast(60)) assertSame(channel, lookup.find(channels, channel.key))
            assertNull(lookup.find(channels, "missing"))
        }
        assertEquals("Warm lookups must not read every channel key again", 0, calls.get())
    }

    @Test
    fun `a slow cancelled rebuild keeps old lookups fast and new lookups correct`() = runBlocking {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val caller = Thread.currentThread()
        val buildCalls = AtomicInteger()
        val allCalls = AtomicInteger()
        val lookup = ChannelKeyLookup<Channel> {
            allCalls.incrementAndGet()
            if (Thread.currentThread() !== caller && it.name.startsWith("new")) {
                if (buildCalls.incrementAndGet() == 1) {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
            }
            it.key
        }
        val old = listOf(Channel("shared", "old"))
        val replacement = List(58_637) { Channel(if (it == 0) "shared" else "key-$it", "new $it") }
        lookup.update(old)
        val rebuilding = launch { lookup.update(replacement) }
        try {
            assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
            assertSame(replacement[0], lookup.find(replacement, "shared"))
            assertNull(lookup.find(replacement, "removed"))
            rebuilding.cancel()
        } finally {
            release.countDown()
            withTimeout(5_000) { rebuilding.join() }
        }
        assertTrue("A cancelled rebuild should stop promptly", buildCalls.get() <= 64)
        allCalls.set(0)
        assertSame(old[0], lookup.find(old, "shared"))
        assertEquals("A partial index must not replace the completed old index", 0, allCalls.get())
        assertSame(replacement[0], lookup.find(replacement, "shared"))
    }

    @Test
    fun `large playlists index without large contiguous allocations`() = runBlocking {
        val pageSizes = ArrayList<Int>()
        val channels = List(150_000) { Channel("key-$it") }
        val calls = AtomicInteger()
        val lookup = ChannelKeyLookup<Channel>(allocatePage = { size ->
            // Model a fragmented heap that refuses large blocks, as in the user report.
            if (size * 8 > 32 * 1024) throw OutOfMemoryError("No large contiguous block")
            pageSizes += size
            arrayOfNulls(size)
        }) { calls.incrementAndGet(); it.key }
        lookup.update(channels)
        assertTrue(pageSizes.size > 1)
        assertTrue(pageSizes.all { it * 8 <= 32 * 1024 })
        calls.set(0)
        for (channel in channels) assertSame(channel, lookup.find(channels, channel.key))
        assertNull(lookup.find(channels, "missing"))
        assertEquals("Every channel should have been indexed, not scanned", 0, calls.get())
    }

    @Test
    fun `page boundaries and duplicate keys match the original scan`() = runBlocking {
        for (size in listOf(0, 1, 511, 512, 513, 1023, 1024, 1025, 4097)) {
            val channels = List(size) { Channel("key-${it / 2}", "item-$it") }
            val lookup = ChannelKeyLookup<Channel> { it.key }
            lookup.update(channels)
            for (key in (0..size / 2).map { "key-$it" }) {
                assertSame(channels.firstOrNull { it.key == key }, lookup.find(channels, key))
            }
        }
    }

    @Test
    fun `long hash collision clusters preserve all channels and first duplicates`() = runBlocking {
        // All combinations have the same Java String hash code.
        var keys = listOf("")
        repeat(10) { keys = keys.flatMap { listOf(it + "Aa", it + "BB") } }
        val channels = keys.map { Channel(it) } + Channel(keys.first(), "duplicate")
        val lookup = ChannelKeyLookup<Channel> { it.key }
        lookup.update(channels)
        for (i in keys.indices) assertSame(channels[i], lookup.find(channels, keys[i]))
        assertNull(lookup.find(channels, "not-in-cluster"))
    }

    @Test
    fun `repeated publication of the same snapshot does not rebuild it`() = runBlocking {
        val pages = AtomicInteger()
        val channels = listOf(Channel("one"))
        val lookup = ChannelKeyLookup<Channel>(allocatePage = { pages.incrementAndGet(); arrayOfNulls(it) }) { it.key }
        lookup.update(channels)
        val built = pages.get()
        repeat(20) { lookup.update(channels) }
        assertEquals(built, pages.get())
        assertSame(channels[0], lookup.find(channels, "one"))
    }

    @Test
    fun `allocation failure drops old index and uses current channels without retry loops`() = runBlocking {
        val pages = AtomicInteger()
        val calls = AtomicInteger()
        val lookup = ChannelKeyLookup<Channel>(allocatePage = {
            if (pages.incrementAndGet() == 3) throw OutOfMemoryError("Fragmented heap")
            arrayOfNulls(it)
        }) { calls.incrementAndGet(); it.key }
        val old = listOf(Channel("shared", "old"))
        lookup.update(old)
        val channels = List(4097) { Channel(if (it == 0) "shared" else "key-$it", "new") }
        lookup.update(channels)
        assertSame(channels.first(), lookup.find(channels, "shared"))
        assertSame(channels.last(), lookup.find(channels, channels.last().key))
        assertNull(lookup.find(channels, "missing"))
        calls.set(0)
        assertSame(old.first(), lookup.find(old, "shared"))
        assertEquals("The old index must be released too", 1, calls.get())
        val attempted = pages.get()
        repeat(10) { lookup.update(channels) }
        assertEquals("Memory failure must not trigger repeated allocations", attempted, pages.get())
    }

    @Test
    fun `oversized playlists retain every channel without allocating an index`() = runBlocking {
        val first = Channel("first")
        val middle = Channel("middle")
        val last = Channel("last")
        val channels = object : AbstractList<Channel>() {
            override val size = 524_289
            override fun get(index: Int) = when (index) {
                0 -> first
                size - 1 -> last
                else -> middle
            }
        }
        val lookup = ChannelKeyLookup<Channel>(allocatePage = { error("Index budget must be enforced") }) { it.key }
        lookup.update(channels)
        assertSame(first, lookup.find(channels, "first"))
        assertSame(last, lookup.find(channels, "last"))
        assertNull(lookup.find(channels, "missing"))
    }

    @Test
    fun `unrelated indexing errors still propagate`() = runBlocking {
        val lookup = ChannelKeyLookup<Channel> { throw IllegalStateException("Broken key extractor") }
        try {
            lookup.update(listOf(Channel("one")))
            fail("The exception should propagate")
        } catch (expected: IllegalStateException) {
            assertEquals("Broken key extractor", expected.message)
        }
    }
}
