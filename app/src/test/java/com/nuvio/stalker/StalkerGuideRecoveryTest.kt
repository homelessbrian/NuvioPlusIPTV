/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.stalker

import com.nuvio.tv.livetv.data.StalkerGuideRequests
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.io.StringReader
import kotlin.test.*

class StalkerGuideRecoveryTest {
    private val show = """{"name":"Game","start_timestamp":1700000000,"stop_timestamp":1700003600}"""
    private val periods = mutableListOf<Int>()
    private val messages = mutableListOf<String>()
    private val output = mutableListOf<StalkerProgramme>()

    private fun portal(
        page: (Int) -> String = { error("No channel requests during import") },
        bulk: (Int) -> String = { error("No bulk request while browsing") }
    ): StalkerClient {
        val transport = object : StalkerStreamingGuideTransport {
            override suspend fun get(url: String, headers: Map<String, String>): StalkerHttpResponse {
                val q = Url(url).parameters
                return StalkerHttpResponse(200, when (q["action"]) {
                    "handshake" -> """{"js":{"token":"fixture"}}"""
                    "get_profile" -> """{"js":{"status":0,"id":"fixture"}}"""
                    "get_simple_data_table" -> {
                        assertEquals("epg", q["type"])
                        assertEquals("10", q["ch_id"])
                        assertEquals("2023-11-14", q["date"])
                        assertEquals("Bearer fixture", headers["Authorization"])
                        page(q["p"]!!.toInt())
                    }
                    else -> fail("Unexpected action")
                })
            }

            override suspend fun getGuide(url: String, headers: Map<String, String>,
                onRow: (String?, StalkerGuideRow) -> Unit): StalkerGuideHttpResponse {
                val period = Url(url).parameters["period"]!!.toInt()
                periods += period
                return StalkerGuideHttpResponse(200, StalkerGuideReader.read(StringReader(bulk(period)), onRow))
            }
        }
        return StalkerClient(StalkerConfig("https://portal.example.test/c/", "02:00:00:00:00:01"),
            transport, { 1_700_000_000_000 })
    }

    private suspend fun StalkerClient.load() = streamUsableGuide(24, 3, { it.channelId == "10" },
        { messages += it }, { output += it })

    @Test fun usesConfiguredWindowAndStopsAtFirstUsableGuide() = runBlocking {
        assertTrue(portal { """{"js":{"10":[$show]}}""" }.load())
        assertEquals(listOf(96), periods)
        assertEquals("Game", output.single().title)
    }

    @Test fun retriesEmptyAndUnusableRepliesWithoutDuplicatingRows() = runBlocking {
        assertTrue(portal { hours -> when (hours) {
            96 -> """{"js":[]}"""
            24 -> """{"js":{"11":[$show,{}]}}"""
            else -> """{"js":{"10":[$show]}}"""
        } }.load())
        assertEquals(listOf(96, 24, 6), periods)
        assertEquals(1, output.size)
        assertTrue(messages[1].contains("2 rows, 2 rejected, 0 usable"))
        assertFalse(messages.any { "Game" in it || "fixture" in it })
    }

    @Test fun neverPublishesAChannelOnlyGuide() = runBlocking {
        val empty = (1..10_527).joinToString(",") { """"$it":[]""" }
        assertFalse(portal { """{"js":{$empty}}""" }.load())
        assertEquals(listOf(96, 24, 6), periods)
        assertTrue(output.isEmpty())
    }

    @Test fun smallerSettingDoesNotExpandToAWeekAndBadRowsDoNotCauseExtraRequests() = runBlocking {
        val client = portal { """{"js":{"10":[{},$show]}}""" }
        assertTrue(client.streamUsableGuide(12, 1, { true }, { messages += it }, { output += it }))
        assertEquals(listOf(36), periods)
        assertEquals(1, output.size)
        assertTrue(messages.single().contains("2 rows, 1 rejected, 1 usable"))
    }

    @Test fun truncatedGuideFailsWithoutReplayingIntoPartialOutput() = runBlocking {
        assertFailsWith<StalkerException> { portal { """{"js":{"10":[$show]""" }.load() }
        assertEquals(1, output.size)
        assertEquals(listOf(96), periods)
        assertTrue(messages.single().contains("incomplete"))
    }

    @Test fun browsesOnlyOneChannelAndAcceptsListingsWithoutAnArchiveId() = runBlocking {
        val rows = portal(page = { """{"js":{"data":[$show,{"ch_id":"11","name":"Wrong","start_timestamp":1700000000,"stop_timestamp":1700003600}]}}""" })
            .channelDay("10", "2023-11-14")
        assertEquals("Game", rows.single().title)
        assertNull(rows.single().archiveProgramId)
    }

    @Test fun oversizedDayStopsAfterThreePages() = runBlocking {
        val pages = mutableListOf<Int>()
        val rows = portal(page = { n ->
            pages += n
            """{"js":{"total_items":9999,"max_page_items":1,"data":[{"name":"Show","start_timestamp":${100*n},"stop_timestamp":${100*n+80}}]}}"""
        }).channelDay("10", "2023-11-14")
        assertEquals(listOf(1, 2, 3), pages)
        assertEquals(3, rows.size)
    }

    @Test fun emptyDaysAreCachedAndFailuresPauseOnlyOnePortal() = runBlocking {
        var now = 0L
        val gate = StalkerGuideRequests { now }
        gate.request("one", "10", "today") {}
        now += 1_000
        gate.request("one", "10", "today") { fail("Repeated empty day") }
        assertFailsWith<StalkerException> {
            gate.request("one", "11", "today") { throw StalkerException(StalkerError.SERVER_ERROR, 429) }
        }
        now += 1_000
        gate.request("one", "12", "today") { fail("Portal on cooldown") }
        var count = 0
        gate.request("two", "12", "today") { count++ }
        now += 5 * 60_000
        gate.request("one", "12", "today") { count++ }
        now += 15 * 60_000
        gate.request("one", "10", "today") { count++ }
        assertEquals(3, count)
    }

    @Test fun leavingTheGuideDoesNotCacheACancelledRead() = runBlocking {
        var now = 0L
        val gate = StalkerGuideRequests { now }
        assertFailsWith<CancellationException> {
            gate.request("one", "10", "today") { throw CancellationException() }
        }
        now += 1_000
        var retried = false
        gate.request("one", "10", "today") { retried = true }
        assertTrue(retried)
    }
}
