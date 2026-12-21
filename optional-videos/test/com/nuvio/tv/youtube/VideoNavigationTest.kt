/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class VideoNavigationTest {
    @Test fun pauseReleasesTheWaitAndAllowsANewRequest() {
        val navigation = VideoNavigation()
        val old = Job()
        navigation.start { old }
        navigation.start { error("Already looking up a video") }
        assertTrue(navigation.waiting)

        navigation.cancel()
        assertTrue(old.isCancelled)
        assertFalse(navigation.waiting)

        val next = Job()
        navigation.start { next }
        assertTrue(navigation.waiting)
        next.complete()
        assertFalse(navigation.waiting)
    }

    @Test fun completionOfCancelledWaitCannotUnlockTheNextOne() {
        val navigation = VideoNavigation()
        val old = Job()
        // Keep cancellation in progress while the replacement starts.
        val gate = CompletableDeferred<Unit>()
        val scope = CoroutineScope(old + Dispatchers.Unconfined)
        scope.launch {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { gate.await() }
            }
        }
        navigation.start { old }
        navigation.cancel()
        assertFalse(old.isCompleted)

        val replacement = Job()
        navigation.start { replacement }
        gate.complete(Unit)
        assertTrue(old.isCompleted)
        assertTrue(navigation.waiting)
        replacement.complete()
    }

    @Test fun cachedAndFailedRequestsDoNotLeaveThePlayerWaiting() {
        val navigation = VideoNavigation()
        navigation.start { Job().also { it.complete() } }
        assertFalse(navigation.waiting)
        navigation.start { Job().also { it.cancel() } }
        assertFalse(navigation.waiting)
    }
}
