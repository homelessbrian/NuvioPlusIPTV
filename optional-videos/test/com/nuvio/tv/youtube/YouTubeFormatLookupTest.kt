/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.youtube

import java.util.concurrent.CancellationException
import java.util.concurrent.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class YouTubeFormatLookupTest {
    private var remaining = 75_000L
    private var switches = 0
    private var calls = 0
    private val budgets = mutableListOf<Long>()

    private fun lookup(vararg answers: Any?): String? = lookupVideoFormats(
        maxSwitches = 5,
        remainingMs = { remaining },
        read = { budget ->
            budgets += budget
            remaining -= 10_000
            val reply = answers[calls++]
            if (reply is Throwable) throw reply
            reply as String?
        },
        playable = { it == "stream" },
        switchClient = { switches++ },
    )

    @Test fun aRefusedStreamIsReplacedPastSeveralClientsWhoseLinksDoNotPlay() {
        val clients = listOf("WEB", "MWEB", "iOS", "WEB_REMIX", "WEB_CREATOR", "ANDROID_VR", "VISIONOS", "TVHTML5")
        val playing = setOf("VISIONOS", "TVHTML5")
        fun pick(vararg avoid: String): String? {
            var at = 0
            return lookupVideoFormats(
                maxSwitches = maxClientSwitches(avoid.toSet()),
                remainingMs = { 75_000L },
                read = { clients[at] },
                playable = { it in playing },
                switchClient = { at = (at + 1) % clients.size },
                clientName = { it },
                avoidClients = avoid.toSet(),
            )
        }
        assertEquals("TVHTML5", pick("VISIONOS"))
        // Both were refused: the first of them is still better than nothing.
        assertEquals("VISIONOS", pick("VISIONOS", "TVHTML5"))
        // An ordinary lookup of a video nothing can play still gives up quickly.
        assertEquals("ANDROID_VR", pick())
    }

    @Test fun validFirstResultDoesNotRetry() {
        assertEquals("stream", lookup("stream"))
        assertEquals(0, switches)
    }

    @Test fun emptyResponseRetriesOnceUsingTheRemainingBudget() {
        assertEquals("stream", lookup(null, "stream"))
        assertEquals(listOf(75_000L, 65_000L), budgets)
        assertEquals(1, switches)
    }

    @Test fun twoEmptyRepliesReturnNoStreamWithoutAnEngineException() {
        assertNull(lookup(null, null))
        assertEquals(1, switches)
        assertEquals(2, calls)
    }

    @Test fun anEmptyFallbackCanRecoverAfterAClientWithoutPlainStreams() {
        assertEquals("stream", lookup("unsupported", null, "stream"))
        assertEquals(2, switches)
    }

    @Test fun aWrappedTimeoutAndEmptyReplyShareOneRetry() {
        assertNull(lookup(RuntimeException(TimeoutException()), null))
        assertEquals(1, switches)
    }

    @Test fun aTimeoutOnTheOnlyRetryStaysATimeout() {
        assertThrows(TimeoutException::class.java) { lookup(null, RuntimeException(TimeoutException())) }
        assertEquals(1, switches)
    }

    @Test fun exhaustedBudgetDoesNotStartAnotherRequest() {
        remaining = 5_000L
        assertThrows(TimeoutException::class.java) { lookup(null) }
        assertEquals(0, switches)
        assertEquals(1, calls)
    }

    @Test fun unusableClientsStillHaveABoundedFallbackAndKeepTheLastReason() {
        assertEquals("private", lookup("a", "b", "c", "d", "e", "private"))
        assertEquals(5, switches)
    }

    @Test fun unrelatedErrorsAreNotRetried() {
        val error = IllegalStateException("unrelated")
        assertSame(error, assertThrows(IllegalStateException::class.java) { lookup(error) })
        assertEquals(0, switches)
    }

    @Test fun cancellationIsNotRetried() {
        assertThrows(CancellationException::class.java) { lookup(CancellationException()) }
        assertEquals(0, switches)
    }

    @Test fun avoidClientSkipsFailingClientAndPicksNextPlayableClient() {
        val replies = listOf("VISIONOS" to true, "ANDROID" to false, "TV" to true)
        var idx = 0
        var switched = 0
        val picked = lookupVideoFormats(
            maxSwitches = 5,
            remainingMs = { 60_000L },
            read = { replies[idx++] },
            playable = { it.second },
            switchClient = { switched++ },
            clientName = { it.first },
            avoidClients = setOf("VISIONOS"),
        )
        assertEquals("TV" to true, picked)
        assertEquals(2, switched)
    }

    @Test fun avoidClientFallsBackToSameClientIfNoOtherClientIsPlayable() {
        val replies = listOf("VISIONOS" to true, "ANDROID" to false, "TV" to false)
        var idx = 0
        var switched = 0
        val picked = lookupVideoFormats(
            maxSwitches = 2,
            remainingMs = { 60_000L },
            read = { replies[idx++] },
            playable = { it.second },
            switchClient = { switched++ },
            clientName = { it.first },
            avoidClients = setOf("VISIONOS"),
        )
        assertEquals("VISIONOS" to true, picked)
        assertEquals(2, switched)
    }
}
