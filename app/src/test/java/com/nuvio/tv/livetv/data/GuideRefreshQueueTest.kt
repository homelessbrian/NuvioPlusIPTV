package com.nuvio.tv.livetv.data

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class GuideRefreshQueueTest {
    @Test fun fullScanWinsWhenMergedWithAnOrdinaryManualUpdate() {
        val manual = GuideRefreshRequest(forcePlaylists = true, forceEpg = true, forceGuideRead = false)
        val scan = GuideRefreshRequest(forceEpg = true)
        assertTrue(manual.merge(scan).forceGuideRead)
        assertTrue(scan.merge(manual).forceGuideRead)
        assertFalse(manual.merge(GuideRefreshRequest(automatic = true)).forceGuideRead)
    }

    @Test fun burstMergesAllForcedSourcesAndManualPriority() = runTest {
        val received = mutableListOf<GuideRefreshRequest>()
        val queue = GuideRefreshQueue(backgroundScope) { request, _ -> received += request }
        val a = async { queue.submit(GuideRefreshRequest(forceIds = setOf("one"), automatic = true, quiet = true)) }
        val b = async { queue.submit(GuideRefreshRequest(forceIds = setOf("two"), forceEpg = true, rebuildChannels = true)) }
        val c = async { queue.submit(GuideRefreshRequest(forcePlaylists = true)) }
        runCurrent(); advanceTimeBy(101); runCurrent()
        a.await(); b.await(); c.await()
        assertEquals(1, received.size)
        assertEquals(setOf("one", "two"), received.single().forceIds)
        assertTrue(received.single().forceEpg && received.single().forcePlaylists && received.single().rebuildChannels)
        assertFalse(received.single().automatic || received.single().quiet)
    }

    @Test fun requestDuringDownloadJoinsBeforeOneFinalMatchAndWaitsForIt() = runTest {
        val download = CompletableDeferred<Unit>()
        val match = CompletableDeferred<Unit>()
        val rounds = mutableListOf<GuideRefreshRequest>()
        var matches = 0
        val queue = GuideRefreshQueue(backgroundScope) { first, drain ->
            var request = first
            do {
                rounds += request
                if (rounds.size == 1) download.await()
                request = drain() ?: break
            } while (true)
            matches++
            match.await()
        }
        val first = async { queue.submit(GuideRefreshRequest(forceIds = setOf("one"))) }
        runCurrent(); advanceTimeBy(101); runCurrent()
        val second = async { queue.submit(GuideRefreshRequest(forceIds = setOf("two"), forceEpg = true)) }
        runCurrent(); download.complete(Unit); runCurrent()
        assertEquals(listOf(setOf("one"), setOf("two")), rounds.map { it.forceIds })
        assertTrue(rounds.last().forceEpg)
        assertEquals(1, matches)
        assertFalse(first.isCompleted || second.isCompleted)
        match.complete(Unit); runCurrent()
        first.await(); second.await()
    }

    @Test fun requestDuringMatchRunsAfterPublicationWithoutCancellingFirstMatch() = runTest {
        val publication = CompletableDeferred<Unit>()
        val received = mutableListOf<Set<String>>()
        val queue = GuideRefreshQueue(backgroundScope) { first, drain ->
            val current = drain()?.let(first::merge) ?: first
            received += current.forceIds
            if (received.size == 1) publication.await()
        }
        val first = async { queue.submit(GuideRefreshRequest(forceIds = setOf("one"))) }
        runCurrent(); advanceTimeBy(101); runCurrent()
        val second = async { queue.submit(GuideRefreshRequest(forceIds = setOf("two"))) }
        runCurrent()
        assertEquals(listOf(setOf("one")), received)
        publication.complete(Unit); runCurrent()
        first.await()
        assertFalse(second.isCompleted)
        advanceTimeBy(101); runCurrent(); second.await()
        assertEquals(listOf(setOf("one"), setOf("two")), received)
    }

    @Test fun requestsQueuedWhileWaitingForRepositoryLockAreMerged() = runTest {
        val lock = CompletableDeferred<Unit>()
        var result: GuideRefreshRequest? = null
        val queue = GuideRefreshQueue(backgroundScope) { first, drain ->
            lock.await()
            result = drain()?.let(first::merge) ?: first
        }
        val first = async { queue.submit(GuideRefreshRequest(download = false, rebuildChannels = true)) }
        runCurrent(); advanceTimeBy(101); runCurrent()
        val second = async { queue.submit(GuideRefreshRequest(forceIds = setOf("new"))) }
        runCurrent(); lock.complete(Unit); runCurrent()
        first.await(); second.await()
        assertTrue(result!!.download && result!!.rebuildChannels)
        assertEquals(setOf("new"), result!!.forceIds)
    }

    @Test fun failedBatchDoesNotStrandCallersOrBreakNextUpdate() = runTest {
        var runs = 0
        val queue = GuideRefreshQueue(backgroundScope) { _, _ ->
            if (++runs == 1) error("synthetic failure")
        }
        val failed = async { runCatching { queue.submit(GuideRefreshRequest()) } }
        runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals("synthetic failure", failed.await().exceptionOrNull()?.message)
        val retry = async { queue.submit(GuideRefreshRequest()) }
        runCurrent(); advanceTimeBy(101); runCurrent(); retry.await()
        assertEquals(2, runs)
    }

    @Test fun cancelledCallerDoesNotCancelOtherCallersUpdate() = runTest {
        var runs = 0
        val queue = GuideRefreshQueue(backgroundScope) { _, _ -> runs++ }
        val abandoned = launch { queue.submit(GuideRefreshRequest(forceEpg = true)) }
        val retained = async { queue.submit(GuideRefreshRequest()) }
        runCurrent(); abandoned.cancelAndJoin(); advanceTimeBy(101); runCurrent()
        retained.await(); assertEquals(1, runs)
    }

    @Test fun cancellingOwnerReleasesPendingAndActiveCallers() = runTest {
        val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val queue = GuideRefreshQueue(owner) { _, _ -> awaitCancellation() }
        val active = async { runCatching { queue.submit(GuideRefreshRequest()) } }
        runCurrent(); advanceTimeBy(101); runCurrent()
        val pending = async { runCatching { queue.submit(GuideRefreshRequest()) } }
        runCurrent(); owner.cancel(); runCurrent()
        assertTrue(active.await().isFailure)
        assertTrue(pending.await().isFailure)
    }

    @Test fun repeatedRequestsCannotPostponePublicationIndefinitely() = runTest {
        val submitted = mutableListOf<Deferred<Unit>>()
        var publications = 0
        var rounds = 0
        lateinit var queue: GuideRefreshQueue
        queue = GuideRefreshQueue(backgroundScope) { first, drain ->
            var request = first
            do {
                rounds++
                if (rounds <= 5) {
                    submitted += async { queue.submit(request.copy(forceIds = setOf("round-$rounds"))) }
                    yield()
                }
                request = drain() ?: break
            } while (true)
            publications++
        }
        val first = async { queue.submit(GuideRefreshRequest()) }
        runCurrent(); advanceTimeBy(101); runCurrent()
        assertEquals(1, publications)
        assertEquals(3, rounds)
        assertTrue(first.isCompleted)
        advanceTimeBy(500); runCurrent()
        first.await(); submitted.forEach { it.await() }
        assertTrue(publications >= 2)
    }
}
