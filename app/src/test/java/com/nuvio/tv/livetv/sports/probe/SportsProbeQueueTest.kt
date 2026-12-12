package com.nuvio.tv.livetv.sports.probe

import com.nuvio.tv.livetv.model.LiveChannel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SportsProbeQueueTest {
    private fun channel(key: String) = LiveChannel(
        key, "provider", "Provider", key, null, null, null, "sports", "Sports", 1,
        "https://fixture.invalid/$key.ts",
    )
    private fun working(width: Int = 1920) = SportsProbeResult(SportsProbeStatus.WORKING, width, 1080)

    @Test fun `vpn settings and recovery each require a new stream observation`() = runTest {
        val feed = channel("feed")
        var mode = 0L
        var recovery = 0L
        var opens = 0
        val cache = SportsProbeCache({ mode }, { recovery })
        val queue = SportsProbeQueue(
            backgroundScope, SportsChannelProbe {
                opens++
                if (opens == 1) SportsProbeResult(SportsProbeStatus.UNAVAILABLE) else working()
            }, { true }, { false }, epoch = { mode to recovery }, cache = cache,
        )
        queue.open("game", listOf(feed), true)
        runCurrent()
        assertEquals(SportsProbeStatus.UNAVAILABLE, queue.results.value.getValue(feed.key).status)

        mode++
        queue.refresh()
        runCurrent()
        assertEquals(2, opens)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(feed.key).status)

        recovery++
        queue.refresh()
        runCurrent()
        assertEquals(3, opens)
        queue.close()
    }

    @Test fun autoplayTimeoutReleasesTheProbeAndLeavesTheNextStreamAvailable() = runTest {
        val slow = channel("slow")
        val next = channel("next")
        val cache = SportsProbeCache()
        var released = false
        val queue = SportsProbeQueue(
            backgroundScope,
            SportsChannelProbe { candidate ->
                if (candidate == slow) {
                    try { awaitCancellation() } finally { released = true }
                }
                assertTrue(released)
                working()
            },
            { true }, { false }, now = { 100L }, cache = cache,
        )
        queue.open("game", listOf(slow, next), automatic = true, probeTimeoutMs = 4_000L)
        runCurrent()
        assertEquals(SportsProbeStatus.CHECKING, queue.results.value.getValue(slow.key).status)
        advanceTimeBy(4_001)
        runCurrent()
        assertTrue(released)
        assertEquals(SportsProbeStatus.UNVERIFIED, queue.results.value.getValue(slow.key).status)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(next.key).status)
        assertNull(cache.find(SportsProbeCache.key(0, slow), 100L))
        queue.close()
    }

    @Test fun `a full login defers only its unchecked channels and resumes when capacity opens`() = runTest {
        val played = channel("playing")
        val sameLogin = channel("same-login")
        val saved = channel("saved")
        val otherLogin = channel("other-login").copy(sourceId = "other-account")
        var full = true
        val calls = mutableListOf<String>()
        val cache = SportsProbeCache()
        val now = 100L
        val sameLoginKey = SportsProbeCache.key(0, sameLogin)
        cache.remember(SportsProbeCache.key(0, saved), working().copy(checkedAtMs = now), now)
        val queue = SportsProbeQueue(
            backgroundScope, SportsChannelProbe { calls += it.key; working() }, { true }, { false },
            observation = { if (it == played) working().copy(playbackVerified = true) else null },
            now = { now }, playingChannelKey = { played.key }, cache = cache,
            accountHoldReason = { candidate ->
                SPORTS_PROBE_ACCOUNT_BUSY.takeIf { full && candidate.sourceId == played.sourceId }
            },
        )
        queue.open("game", listOf(played, sameLogin, saved, otherLogin), true)
        runCurrent()

        assertEquals(listOf(otherLogin.key), calls)
        assertTrue(queue.results.value.getValue(played.key).playbackVerified)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(saved.key).status)
        val held = queue.results.value.getValue(sameLogin.key)
        assertEquals(SportsProbeStatus.DEFERRED, held.status)
        assertEquals(SPORTS_PROBE_ACCOUNT_BUSY, held.detail)
        assertTrue(held.waitingForAccount)
        assertFalse(queue.blockedByPlayback.value)
        assertNull(cache.find(sameLoginKey, now))

        queue.refresh()
        runCurrent()
        assertEquals(listOf(otherLogin.key), calls)
        full = false
        queue.refresh()
        runCurrent()

        assertEquals(listOf(otherLogin.key, sameLogin.key), calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(sameLogin.key).status)
        assertEquals(SportsProbeStatus.WORKING, cache.find(sameLoginKey, now)?.status)
        queue.close()
    }

    @Test fun `a newly full login cancels its running check before another login starts`() = runTest {
        val sameLogin = channel("same-login")
        val otherLogin = channel("other-login").copy(sourceId = "other-account")
        var full = false
        val calls = mutableListOf<String>()
        val cleanup = CompletableDeferred<Unit>()
        val cache = SportsProbeCache()
        val queue = SportsProbeQueue(
            backgroundScope, SportsChannelProbe { channel ->
                calls += channel.key
                if (calls.size == 1) {
                    try {
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) { cleanup.await() }
                    }
                }
                working()
            }, { true }, { false }, now = { 100L }, cache = cache,
            accountHoldReason = { candidate -> SPORTS_PROBE_ACCOUNT_BUSY.takeIf { full && candidate == sameLogin } },
        )
        queue.open("game", listOf(sameLogin, otherLogin), true)
        runCurrent()

        full = true
        queue.refresh()
        runCurrent()
        assertEquals(listOf(sameLogin.key), calls)
        assertTrue(queue.results.value.getValue(sameLogin.key).waitingForAccount)

        cleanup.complete(Unit)
        runCurrent()
        assertEquals(listOf(sameLogin.key, otherLogin.key), calls)
        assertNull(cache.find(SportsProbeCache.key(0, sameLogin), 100L))
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(otherLogin.key).status)

        full = false
        queue.refresh()
        runCurrent()
        assertEquals(listOf(sameLogin.key, otherLogin.key, sameLogin.key), calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(sameLogin.key).status)
        queue.close()
    }

    @Test fun `a held manual request does not prevent another login from being rechecked`() = runTest {
        val held = channel("held")
        val otherLogin = channel("other-login").copy(sourceId = "other-account")
        var full = true
        val calls = mutableListOf<String>()
        val queue = SportsProbeQueue(
            backgroundScope, SportsChannelProbe { channel ->
                calls += channel.key
                if (calls.size == 1) SportsProbeResult(SportsProbeStatus.UNAVAILABLE) else working()
            }, { true }, { false },
            accountHoldReason = { candidate -> SPORTS_PROBE_ACCOUNT_BUSY.takeIf { full && candidate == held } },
        )
        queue.open("game", listOf(held, otherLogin), false)
        assertTrue(queue.recheck("game"))
        runCurrent()

        assertEquals(listOf(otherLogin.key), calls)
        assertTrue(queue.results.value.getValue(held.key).waitingForAccount)
        assertFalse(queue.rechecking.value)
        assertTrue(queue.recheck("game"))
        runCurrent()

        assertEquals(listOf(otherLogin.key, otherLogin.key), calls)
        assertFalse(queue.rechecking.value)
        full = false
        queue.refresh()
        runCurrent()

        assertEquals(listOf(otherLogin.key, otherLogin.key, held.key), calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(held.key).status)
        assertFalse(queue.rechecking.value)
        queue.close()
    }

    @Test fun `rapid replacements wait for cancelled cleanup and only start the newest game`() = runTest {
        val started = mutableListOf<String>()
        val cleanup = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        val engine = SportsChannelProbe { ch ->
            started += ch.key
            active++
            peak = maxOf(peak, active)
            try { awaitCancellation() } finally {
                if (ch.key == "first") withContext(NonCancellable) { cleanup.await() }
                active--
            }
        }
        val queue = SportsProbeQueue(backgroundScope, engine, { true }, { false })
        queue.open("a", listOf(channel("first")), true)
        runCurrent()
        queue.open("b", listOf(channel("obsolete")), true)
        queue.open("c", listOf(channel("newest")), true)
        runCurrent()
        assertEquals(listOf("first"), started)

        cleanup.complete(Unit)
        runCurrent()

        assertEquals(listOf("first", "newest"), started)
        assertEquals(1, peak)
        assertEquals(setOf("newest"), queue.results.value.keys)
        queue.close()
        runCurrent()
        assertEquals(0, active)
    }

    @Test fun `Off never opens a source and stop joins cleanup until a new automatic lease opens`() = runTest {
        val cleanup = CompletableDeferred<Unit>()
        var calls = 0
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls++
            try { awaitCancellation() } finally { withContext(NonCancellable) { cleanup.await() } }
        }, { true }, { false })
        val source = channel("one")
        queue.open("game", listOf(source), false)
        runCurrent()
        assertEquals(0, calls)
        queue.open("game", listOf(source), true)
        runCurrent()
        var stopped = false
        val stop = launch { queue.stopAndJoin(); stopped = true }
        runCurrent()
        assertFalse(stopped)
        cleanup.complete(Unit)
        runCurrent()
        assertTrue(stopped)
        assertEquals(0, queue.results.value.size)
        queue.refresh()
        queue.open("game", listOf(source), true)
        runCurrent()
        assertEquals(1, calls)
        queue.close("game")
        queue.open("game", listOf(source), true)
        runCurrent()
        assertEquals(2, calls)
        stop.join()
        queue.close()
    }

    @Test fun `resume restarts checks only for the open automatic game`() = runTest {
        val source = channel("one")
        var calls = 0
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls++
            if (calls == 1) awaitCancellation() else working()
        }, { true }, { false })

        queue.open("game", listOf(source), false)
        queue.resume("game")
        runCurrent()
        assertEquals(0, calls)

        queue.open("game", listOf(source), true)
        runCurrent()
        assertEquals(1, calls)
        queue.stopAndJoin()
        queue.resume("different-game")
        runCurrent()
        assertEquals(1, calls)

        queue.resume("game")
        runCurrent()
        assertEquals(2, calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(source.key).status)
        queue.close()
    }

    @Test fun `manual recheck bypasses saved unverified results and skips working and protected streams`() = runTest {
        val source = channel("unverified")
        val good = channel("working")
        val locked = channel("protected")
        val unrelated = channel("unrelated")
        var now = 100L
        val cache = SportsProbeCache()
        val sourceKey = SportsProbeCache.key(0, source)
        val unrelatedKey = SportsProbeCache.key(0, unrelated)
        val unverified = SportsProbeResult(SportsProbeStatus.UNVERIFIED)
        cache.remember(sourceKey, unverified.copy(checkedAtMs = now), now)
        cache.remember(SportsProbeCache.key(0, good), working().copy(checkedAtMs = now), now)
        cache.remember(SportsProbeCache.key(0, locked), SportsProbeResult(SportsProbeStatus.PROTECTED, checkedAtMs = now), now)
        cache.remember(unrelatedKey, working().copy(checkedAtMs = now), now)
        val calls = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe { calls += it.key; unverified },
            { true }, { false }, now = { now }, cache = cache)

        queue.open("game", listOf(source, good, locked), false)
        runCurrent()
        assertFalse(queue.recheck("other-game"))
        assertEquals(100L, queue.results.value.getValue(source.key).checkedAtMs)
        assertTrue(calls.isEmpty())

        now = 200L
        assertTrue(queue.recheck("game"))
        runCurrent()
        assertEquals(listOf(source.key), calls)
        assertEquals(200L, queue.results.value.getValue(source.key).checkedAtMs)
        assertEquals(100L, cache.find(unrelatedKey, now)?.checkedAtMs)
        assertEquals(100L, queue.results.value.getValue(good.key).checkedAtMs)
        assertEquals(100L, queue.results.value.getValue(locked.key).checkedAtMs)

        val added = channel("added")
        queue.open("game", listOf(source, added), false)
        queue.resume("game")
        runCurrent()
        assertEquals(listOf(source.key), calls)
        assertEquals(setOf(source.key), queue.results.value.keys)
        queue.close()
    }

    @Test fun `manual recheck waits for playback and ignores later additions and repeat presses`() = runTest {
        var busy = true
        val first = channel("first")
        val added = channel("added")
        val finish = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it.key
            finish.await()
            working()
        }, { true }, { busy })

        queue.open("game", listOf(first), false)
        assertTrue(queue.recheck("game"))
        queue.open("game", listOf(first, added), false)
        assertFalse(queue.recheck("game"))
        runCurrent()
        assertTrue(calls.isEmpty())
        assertTrue(queue.blockedByPlayback.value)
        assertTrue(queue.rechecking.value)

        busy = false
        queue.refresh()
        runCurrent()
        assertEquals(listOf(first.key), calls)
        assertFalse(queue.recheck("game"))
        finish.complete(Unit)
        runCurrent()
        assertEquals(listOf(first.key), calls)
        assertEquals(setOf(first.key), queue.results.value.keys)
        assertFalse(queue.rechecking.value)
        queue.close()
    }

    @Test fun `only previous timeouts get the longer deadline on manual recheck`() = runTest {
        val slow = channel("timed-out")
        val incomplete = channel("incomplete")
        val unavailable = channel("unavailable")
        val unchecked = channel("unchecked")
        val attempts = mutableListOf<Pair<String, Boolean>>()
        val engine = object : SportsChannelProbe {
            override suspend fun check(channel: LiveChannel): SportsProbeResult {
                attempts += channel.key to false
                return when (channel) {
                    slow -> SportsProbeResult(SportsProbeStatus.UNVERIFIED, detail = SPORTS_PROBE_TIMED_OUT)
                    incomplete -> SportsProbeResult(SportsProbeStatus.UNVERIFIED, detail = "No video track")
                    unavailable -> SportsProbeResult(SportsProbeStatus.UNAVAILABLE, detail = "HTTP 404")
                    else -> working()
                }
            }

            override suspend fun recheckTimeout(channel: LiveChannel): SportsProbeResult {
                attempts += channel.key to true
                return working()
            }
        }
        val queue = SportsProbeQueue(backgroundScope, engine, { true }, { false })
        queue.open("game", listOf(slow, incomplete, unavailable), true)
        runCurrent()
        assertEquals(listOf(slow.key to false, incomplete.key to false, unavailable.key to false), attempts)
        assertEquals(SPORTS_PROBE_TIMED_OUT, queue.results.value.getValue(slow.key).detail)

        queue.open("game", listOf(slow, incomplete, unavailable, unchecked), false)
        assertTrue(queue.recheck("game"))
        runCurrent()
        assertEquals(
            listOf(slow.key to true, incomplete.key to false, unavailable.key to false, unchecked.key to false),
            attempts.drop(3),
        )
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(slow.key).status)
        assertFalse(queue.rechecking.value)
        queue.close()
    }

    @Test fun `manual recheck skips the in-flight automatic probe and preserves recorded playback failures`() = runTest {
        val first = channel("first")
        val backup = channel("backup")
        val calls = mutableListOf<String>()
        val finish = CompletableDeferred<Unit>()
        val cache = SportsProbeCache()
        cache.recordBackup(SportsProbeCache.key(0, backup), 100L)
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it.key
            if (it == first) finish.await()
            working()
        }, { true }, { false }, now = { 200L }, cache = cache)

        queue.open("game", listOf(first, backup), true)
        runCurrent()
        assertEquals(listOf(first.key), calls)
        assertTrue(queue.recheck("game"))
        runCurrent()
        assertEquals(listOf(first.key), calls)
        finish.complete(Unit)
        runCurrent()
        assertEquals(listOf(first.key, backup.key), calls)
        assertTrue(queue.results.value.getValue(backup.key).failedOver)
        queue.close()
    }

    @Test fun `busy playback uses its observation and defers other network checks until idle`() = runTest {
        val played = channel("playing")
        val other = channel("other")
        var busy = true
        val calls = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it.key
            working()
        }, { true }, { busy }, observation = {
            if (busy && it == played) working(1280).copy(playbackVerified = true) else null
        }, now = { 100L })
        queue.open("game", listOf(played, other), true)
        runCurrent()
        assertTrue(calls.isEmpty())
        assertTrue(queue.results.value.getValue(played.key).playbackVerified)
        assertEquals(SportsProbeStatus.DEFERRED, queue.results.value.getValue(other.key).status)
        assertTrue(queue.blockedByPlayback.value)

        busy = false
        queue.refresh()
        runCurrent()

        assertEquals(listOf("other"), calls)
        assertEquals(1280, queue.results.value.getValue(played.key).width)
        assertFalse(queue.blockedByPlayback.value)
        queue.close()
    }

    @Test fun `playback starting cancels a check without negative caching and retries when idle`() = runTest {
        var busy = false
        var calls = 0
        val cleanup = CompletableDeferred<Unit>()
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls++
            if (calls == 1) {
                try { awaitCancellation() } finally { withContext(NonCancellable) { cleanup.await() } }
            } else working()
        }, { true }, { busy })
        queue.open("game", listOf(channel("one")), true)
        runCurrent()
        busy = true
        queue.refresh()
        runCurrent()
        assertEquals(SportsProbeStatus.DEFERRED, queue.results.value.getValue("one").status)
        assertTrue(queue.blockedByPlayback.value)
        busy = false
        queue.refresh()
        runCurrent()
        assertEquals(1, calls)
        cleanup.complete(Unit)
        runCurrent()
        assertEquals(2, calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue("one").status)
        queue.close()
    }

    @Test fun `the playing channel releases its check slot for other channels`() = runTest {
        val selected = channel("selected")
        val other = channel("other")
        var playingKey: String? = null
        val calls = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it.key
            if (calls.size == 1) awaitCancellation() else working()
        }, { true }, { false }, playingChannelKey = { playingKey })
        queue.open("game", listOf(selected, other), true)
        runCurrent()
        assertEquals(listOf(selected.key), calls)

        playingKey = selected.key
        queue.refresh()
        runCurrent()
        assertEquals(listOf(selected.key, other.key), calls)
        assertEquals(SportsProbeStatus.DEFERRED, queue.results.value.getValue(selected.key).status)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(other.key).status)

        playingKey = null
        queue.refresh()
        runCurrent()
        assertEquals(listOf(selected.key, other.key, selected.key), calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(selected.key).status)
        queue.close()
    }

    @Test fun `a playing observation keeps saved FPS only for matching dimensions`() = runTest {
        val source = channel("one")
        val checkedRate = 59.94f
        var calls = 0
        var observation: SportsProbeResult? = null
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls++
            working().copy(frameRate = checkedRate)
        }, { true }, { false }, observation = { observation }, now = { 100L })
        queue.open("game", listOf(source), true)
        runCurrent()

        observation = working().copy(playbackVerified = true)
        queue.refresh()
        runCurrent()
        val playing = queue.results.value.getValue(source.key)
        assertTrue(playing.playbackVerified)
        assertEquals(checkedRate, playing.frameRate, 0f)

        observation = null
        queue.close("game")
        queue.open("game", listOf(source), true)
        runCurrent()
        assertEquals(1, calls)
        assertEquals(checkedRate, queue.results.value.getValue(source.key).frameRate, 0f)
        assertFalse(queue.results.value.getValue(source.key).playbackVerified)

        observation = working(1280).copy(height = 720, playbackVerified = true)
        queue.refresh()
        runCurrent()
        val changed = queue.results.value.getValue(source.key)
        assertEquals(720, changed.height)
        assertEquals(0f, changed.frameRate, 0f)
        queue.close()
    }

    @Test fun `completed checks last an hour and a different URL or headers need a check`() = runTest {
        var now = 100L
        var epoch = 1
        val calls = mutableListOf<LiveChannel>()
        val good = channel("good")
        val bad = channel("bad")
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it
            if (it.key == "bad") SportsProbeResult(SportsProbeStatus.UNAVAILABLE) else working()
        }, { true }, { false }, epoch = { epoch }, now = { now })
        fun reopen(channels: List<LiveChannel>) { queue.close("game"); queue.open("game", channels, true) }
        reopen(listOf(good, bad)); runCurrent()
        now += SportsProbeCache.RETENTION_MS - 1
        reopen(listOf(good, bad)); runCurrent()
        assertEquals(2, calls.size)
        assertEquals(100L, queue.results.value.getValue(bad.key).checkedAtMs)
        now++
        reopen(listOf(good, bad)); runCurrent()
        assertEquals(listOf("good", "bad", "good", "bad"), calls.map { it.key })
        val replaced = good.copy(url = "https://fixture.invalid/replaced.ts", headers = mapOf("X-Test" to "new"))
        reopen(listOf(replaced)); runCurrent()
        assertEquals(5, calls.size)
        reopen(listOf(replaced.copy(headers = mapOf("X-Test" to "newer")))); runCurrent()
        assertEquals(6, calls.size)
        epoch++
        queue.refresh(); runCurrent()
        assertEquals(6, calls.size)
        queue.close()
    }

    @Test fun `opening other games and replacing the queue reuses completed channels with unknown FPS`() = runTest {
        var time = 100L
        val shared = SportsProbeCache()
        val first = channel("first")
        val second = channel("second")
        val calls = mutableListOf<String>()
        val engine = SportsChannelProbe { channel ->
            calls += channel.key
            if (channel.key == first.key) working() else working().copy(width = 0, height = 0)
        }
        fun queue(profileId: Int = 1) = SportsProbeQueue(backgroundScope, engine, { true }, { false },
            now = { time }, cache = shared, profileId = profileId)

        val firstPage = queue()
        firstPage.open("one", listOf(first), true)
        runCurrent()
        firstPage.close()

        time += 20 * 60_000L
        val nextPage = queue()
        val renamed = first.copy(name = "New guide name", logo = "new logo", number = 5)
        nextPage.open("two", listOf(renamed, second), true)
        runCurrent()
        assertEquals(listOf(first.key, second.key), calls)
        val saved = nextPage.results.value.getValue(first.key)
        assertEquals(1080, saved.height)
        assertEquals(0f, saved.frameRate, 0f)
        assertEquals(100L, saved.checkedAtMs)

        nextPage.close("two")
        nextPage.open("one", listOf(second, first), true)
        runCurrent()
        assertEquals(listOf(first.key, second.key), calls)
        assertEquals(0, nextPage.results.value.getValue(second.key).height)
        nextPage.close()

        val otherProfile = queue(profileId = 2)
        otherProfile.open("one", listOf(first), true)
        runCurrent()
        assertEquals(listOf(first.key, second.key, first.key), calls)
        otherProfile.close()
    }

    @Test fun `leaving during a check keeps completed results and only retries unfinished work`() = runTest {
        val finished = channel("finished")
        val pending = channel("pending")
        val cleanup = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it.key
            if (calls.size == 2) {
                try { awaitCancellation() } finally { withContext(NonCancellable) { cleanup.await() } }
            } else working()
        }, { true }, { false })
        queue.open("one", listOf(finished, pending), true)
        runCurrent()
        queue.close("one")
        queue.open("two", listOf(finished, pending), true)
        runCurrent()
        assertEquals(listOf(finished.key, pending.key), calls)
        cleanup.complete(Unit)
        runCurrent()
        assertEquals(listOf(finished.key, pending.key, pending.key), calls)
        queue.close()
    }

    @Test fun `backup failure replaces saved health and only real playback clears it`() = runTest {
        val source = channel("original")
        val backup = channel("backup")
        val rate = 59.94f
        val shared = SportsProbeCache()
        val failedKey = SportsProbeCache.key(1, source)
        var time = 100L
        var playing: SportsProbeResult? = null
        var calls = 0
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe { calls++; working().copy(frameRate = rate) },
            { true }, { false }, observation = { if (it.key == source.key) playing else null },
            now = { time }, cache = shared, profileId = 1)
        queue.open("game", listOf(source, backup), true)
        runCurrent()

        time++
        shared.recordBackup(failedKey, time)
        shared.remember(failedKey, working(), time)
        queue.refresh()
        runCurrent()
        val failed = queue.results.value.getValue(source.key)
        assertEquals(SportsProbeStatus.UNAVAILABLE, failed.status)
        assertTrue(failed.failedOver)
        assertEquals(rate, failed.frameRate, 0f)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(backup.key).status)

        playing = working().copy(playbackVerified = true)
        queue.refresh()
        runCurrent()
        playing = null
        queue.close("game")
        queue.open("game", listOf(source, backup), true)
        runCurrent()
        val recovered = queue.results.value.getValue(source.key)
        assertEquals(SportsProbeStatus.WORKING, recovered.status)
        assertFalse(recovered.failedOver)
        assertEquals(rate, recovered.frameRate, 0f)
        assertEquals(2, calls)
        queue.close()
    }

    @Test fun `same game source replacement rejects the cancelled result and permissions are rechecked`() = runTest {
        val first = channel("same")
        val replacement = first.copy(headers = mapOf("X-Test" to "replacement"))
        val cleanup = CompletableDeferred<Unit>()
        val calls = mutableListOf<LiveChannel>()
        var permitted = true
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it
            if (it == first) {
                try { awaitCancellation() } finally { withContext(NonCancellable) { cleanup.await() } }
            } else {
                permitted = false
                working()
            }
        }, { permitted }, { false })
        queue.open("game", listOf(first), true); runCurrent()
        queue.open("game", listOf(replacement), true); runCurrent()
        assertEquals(listOf(first), calls)
        cleanup.complete(Unit); runCurrent()
        assertEquals(listOf(first, replacement), calls)
        assertEquals(SportsProbeStatus.DEFERRED, queue.results.value.getValue("same").status)
        assertFalse(queue.results.value.getValue("same").status == SportsProbeStatus.WORKING)
        queue.close()
    }

    @Test fun `visible priority does not interrupt the current check and the cache stays bounded`() = runTest {
        val firstReady = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val channels = (0..128).map { channel("channel-$it") }
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe {
            calls += it.key
            if (calls.size == 1) firstReady.await()
            working()
        }, { true }, { false }, now = { 100L })
        queue.open("game", channels, true); runCurrent()
        queue.prioritize(listOf(channels[2].key, channels[1].key)); runCurrent()
        assertEquals(listOf(channels[0].key), calls)
        firstReady.complete(Unit); runCurrent()
        assertEquals(listOf(channels[0].key, channels[2].key, channels[1].key), calls.take(3))
        assertEquals(129, calls.size)
        queue.refresh(); runCurrent()
        assertEquals(129, calls.size)
        queue.close("game")
        queue.open("game", listOf(channels[0]), true); runCurrent()
        assertEquals(130, calls.size)
        queue.close()
    }

    @Test fun `fresh permission gate suppresses cached and playing health before asynchronous validation`() = runTest {
        val cached = channel("cached")
        val played = channel("playing")
        var allowed = true
        var busy = false
        var showObservation = false
        var calls = 0
        val queue = SportsProbeQueue(backgroundScope, SportsChannelProbe { calls++; working() },
            { allowed }, { busy }, observation = {
                if (showObservation && it == played) working(1280).copy(playbackVerified = true) else null
            }, publishable = { allowed })
        queue.open("game", listOf(cached, played), true); runCurrent()
        assertEquals(2, calls)
        busy = true
        showObservation = true
        queue.refresh(); runCurrent()
        assertEquals(1280, queue.results.value.getValue(played.key).width)

        allowed = false
        queue.refresh(); runCurrent()
        assertTrue(queue.results.value.isEmpty())
        assertFalse(queue.blockedByPlayback.value)
        assertEquals(2, calls)

        allowed = true
        queue.invalidate(); runCurrent()
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(cached.key).status)
        assertTrue(queue.results.value.getValue(played.key).playbackVerified)
        busy = false
        showObservation = false
        queue.refresh(); runCurrent()
        assertEquals(2, calls)
        assertEquals(SportsProbeStatus.WORKING, queue.results.value.getValue(cached.key).status)
        queue.close()
    }
}
