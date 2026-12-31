/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import android.app.Application
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.nuvio.tv.livetv.model.LiveTvLoadReport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HttpStreamRecoveryTest {
    private fun errorFor(code: Int): PlaybackException {
        val request = DataSpec.Builder().setUri("https://private.invalid/secret?token=secret").build()
        val cause = HttpDataSource.InvalidResponseCodeException(
            code, "secret", null, mapOf("Cookie" to listOf("secret")), request, "secret".toByteArray()
        )
        return PlaybackException("Playback failed", IllegalStateException(cause), 2004)
    }

    private fun HttpStreamRecovery.start(
        scope: CoroutineScope,
        error: Throwable = errorFor(403),
        position: Long = 61_234L,
        eligible: Boolean = true,
        refresh: () -> String? = { "new" },
        current: () -> Boolean = { true },
        resume: (String, Long) -> Unit = { _, _ -> kotlin.error("Unexpected resume") },
        failed: () -> Unit = { kotlin.error("Unexpected error UI") }
    ) = attempt(scope, error, position, eligible, refresh, current, resume, failed)

    @Test fun bothHttpStacksReportTheServerCodeAndAcceptFreshStream() = runBlocking {
        val sources = mapOf(
            "Music" to OkHttpDataSource.Factory(OkHttpClient()),
            "NuTube" to DefaultHttpDataSource.Factory()
        )
        for ((name, factory) in sources) {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setResponseCode(403))
                server.enqueue(MockResponse().setBody("ok"))
                server.start()
                fun open(url: String): Long {
                    val source = factory.createDataSource()
                    return try { source.open(DataSpec.Builder().setUri(url).build()) }
                    finally { source.close() }
                }
                val failure = withContext(Dispatchers.IO) {
                    runCatching { open(server.url("/expired?token=private").toString()) }.exceptionOrNull()
                }
                val recovery = HttpStreamRecovery(name)
                val resumed = CompletableDeferred<Pair<String, Long>>()
                assertTrue(recovery.start(this, checkNotNull(failure),
                    refresh = { server.url("/replacement").toString() },
                    resume = { url, ms -> resumed.complete(url to ms) }))
                val (url, ms) = withTimeout(5_000) { resumed.await() }
                assertEquals(61_234L, ms)
                assertEquals(2L, withContext(Dispatchers.IO) { open(url) })
                assertEquals(2, server.requestCount)
                val report = LiveTvLoadReport.fullText()
                assertTrue(report.contains("$name: HTTP 403 at 61234ms"))
                assertFalse(report.contains("token=private"))
            }
        }
    }

    @Test fun refreshesOnceAndKeepsExactPosition() = runBlocking {
        for (status in listOf(403, 410, 416)) {
            val lines = mutableListOf<String>()
            val recovery = HttpStreamRecovery("NuTube") { lines.add(it) }
            val result = CompletableDeferred<Pair<String, Long>>()
            assertTrue(recovery.start(this, errorFor(status), resume = { stream, ms -> result.complete(stream to ms) }))
            assertEquals("new" to 61_234L, withTimeout(5_000) { result.await() })
            assertFalse(recovery.start(this, errorFor(status)))
            assertTrue(lines.first().contains("NuTube: HTTP $status at 61234ms"))
            assertTrue(lines.last().contains("no automatic refresh"))
            assertFalse(lines.any { it.contains("secret") || it.contains("private.invalid") })
        }
    }

    @Test fun aRefusedItemMayGetNewLinksSeveralTimesButOtherErrorsOnlyOnce() = runBlocking {
        val refused = HttpStreamRecovery("NuTube", tries = STREAM_REFRESH_TRIES) {}
        repeat(STREAM_REFRESH_TRIES) {
            val result = CompletableDeferred<String>()
            assertTrue(refused.start(this, errorFor(403), resume = { stream, _ -> result.complete(stream) }))
            assertEquals("new", withTimeout(5_000) { result.await() })
        }
        assertFalse(refused.start(this, errorFor(403)))
        val busy = HttpStreamRecovery("NuTube", tries = STREAM_REFRESH_TRIES) {}
        val result = CompletableDeferred<String>()
        assertTrue(busy.start(this, errorFor(503), resume = { stream, _ -> result.complete(stream) }))
        withTimeout(5_000) { result.await() }
        assertFalse(busy.start(this, errorFor(503)))
    }

    @Test fun logsOtherCodesWithoutRetryingOrGuessing() = runBlocking {
        val lines = mutableListOf<String>()
        val recovery = HttpStreamRecovery("Music") { lines.add(it) }
        for (code in listOf(400, 401, 404, 429, 500)) {
            assertFalse(recovery.start(this, errorFor(code)))
            assertTrue(lines.last().contains("Music: HTTP $code "))
        }

        assertFalse(recovery.start(this, eligible = false))
        val generic = PlaybackException("HTTP 403", null, 2004)
        assertNull(generic.mediaHttpStatus())
        assertFalse(recovery.start(this, generic))
        assertEquals(6, lines.size)
    }

    @Test fun closedPlayerOrNewTrackNeverReceivesLateResult() {
        for (cancel in listOf(false, true)) runBlocking {
            val recovery = HttpStreamRecovery("Music") {}
            val started = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            var sameItem = true
            assertTrue(recovery.start(this, refresh = {
                started.complete(Unit)
                release.await()
                "new"
            }, current = { sameItem }))
            try {
                withTimeout(5_000) { started.await() }
                if (cancel) recovery.cancel() else sameItem = false
            } finally {
                release.countDown()
            }
        }
    }

    @Test fun failedOrMissingStreamShowsErrorAndExhaustsBudget() = runBlocking {
        for (throws in listOf(false, true)) {
            val lines = mutableListOf<String>()
            val recovery = HttpStreamRecovery("Music video") { lines.add(it) }
            val failed = CompletableDeferred<Unit>()
            assertTrue(recovery.start(this, refresh = { if (throws) throw errorFor(429) else null },
                failed = { failed.complete(Unit) }))
            withTimeout(5_000) { failed.await() }
            assertFalse(recovery.start(this))
            if (throws) assertTrue(lines.any { it.contains("refresh HTTP 429") })
            assertFalse(lines.any { it.contains("secret") })
        }
    }

    @Test fun timeoutReleasesUiEvenIfLookupIgnoresInterruption() = runBlocking {
        val recovery = HttpStreamRecovery("Music", timeoutMs = 100) {}
        val release = CountDownLatch(1)
        val failed = CompletableDeferred<Unit>()
        try {
            assertTrue(recovery.start(this, refresh = {
                try { release.await() } catch (_: InterruptedException) { release.await() }
                "late"
            }, failed = { failed.complete(Unit) }))
            withTimeout(5_000) { failed.await() }
        } finally {
            release.countDown()
        }
    }

    @Test fun aSlowFirstClientSwitchIsStillWaitedFor() = runTest {
        val recovery = HttpStreamRecovery("NuTube") {}
        val release = CountDownLatch(1)
        var failed = false
        try {
            assertTrue(recovery.start(this, refresh = {
                release.await()
                "new"
            }, failed = { failed = true }))
            // Making the first security token took longer than the 15 seconds allowed before.
            advanceTimeBy(30_000)
            assertFalse(failed)
            advanceTimeBy(STREAM_RECOVERY_TIMEOUT_MS)
            assertTrue(failed)
        } finally {
            release.countDown()
        }
    }

    @Test fun refreshesAnExpiredInitialUrlOnceAtTheBeginning() = runBlocking {
        for (status in listOf(403, 410, 502, 503, 504)) {
            val recovery = HttpStreamRecovery("NuTube") {}
            val result = CompletableDeferred<Long>()
            assertTrue(recovery.start(this, errorFor(status), position = 0,
                resume = { _, ms -> result.complete(ms) }))
            assertEquals(0L, withTimeout(5_000) { result.await() })
            assertFalse(recovery.start(this, errorFor(status), position = 0))
        }
        assertFalse(HttpStreamRecovery("NuTube") {}.start(this, errorFor(416), position = 0))
    }
}
