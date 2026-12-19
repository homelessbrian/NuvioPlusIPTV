/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.livetv.ondemand

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class VodDownloadRecoveryTest {
    private val client = OkHttpClient.Builder().followRedirects(false).build()
    private val tag = "\"revision1\""

    private fun open(server: MockWebServer, resume: VodResume? = null, path: String = "/movie") =
        openVodFile(client, server.url(path).toString(), "app", "default", emptyMap(), resume) {}

    private fun first() = MockResponse().setBody("abcdef").setHeader("ETag", tag)
    private fun slice() = MockResponse().setResponseCode(206).setHeader("ETag", tag)
        .setHeader("Content-Range", "bytes 3-5/6").setBody("def")

    private fun prepare(server: MockWebServer): VodResume {
        server.enqueue(first())
        val validator = open(server).use { checkNotNull(it.vodValidator(6)) }
        server.takeRequest()
        return VodResume(validator, 3)
    }

    @Test fun interruptedDownloadResumesFromActualLengthAfterReload() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(first().setBody("abc").setHeader("Content-Length", "6")
                .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END))
            server.enqueue(slice())
            val out = ByteArrayOutputStream()
            var saved: String? = null
            var waited = 0L
            retryVodTransfer({}, {}, { waited += it }) {
                val resume = saved?.let {
                    VodResume(Json.decodeFromString<VodValidator>(it), out.size().toLong())
                }
                open(server, resume).use {
                    if (it.code == 200) {
                        saved = Json.encodeToString(VodValidator.serializer(), checkNotNull(it.vodValidator(6)))
                        out.reset()
                    }
                    copyVodVideo(it.body.byteStream(), out, 6L - out.size()) {}
                }
            }
            assertArrayEquals("abcdef".toByteArray(), out.toByteArray())
            assertEquals(2000L, waited)
            assertNull(server.takeRequest().getHeader("Range"))
            val retry = server.takeRequest()
            assertEquals("bytes=3-", retry.getHeader("Range"))
            assertEquals(tag, retry.getHeader("If-Range"))
        }
    }

    @Test fun refusesChangedOrMalformedSlicesAndRestartsOnce() {
        MockWebServer().use { server ->
            val resume = prepare(server)
            for (bad in listOf(
                slice().setHeader("ETag", "\"other\""), slice().removeHeader("ETag"),
                slice().setHeader("Content-Range", "bytes 2-4/6"),
                slice().setHeader("Content-Range", "bytes 3-5/7"),
                slice().setHeader("Content-Range", "bytes 3-4/6"),
                slice().setHeader("Content-Type", "multipart/byteranges"),
                slice().setBody("short"), slice().setHeader("Content-Encoding", "gzip"),
                MockResponse().setResponseCode(416), MockResponse().setResponseCode(400),
            )) {
                server.enqueue(bad)
                server.enqueue(first())
                open(server, resume).use { assertEquals(200, it.code) }
                assertEquals("bytes=3-", server.takeRequest().getHeader("Range"))
                assertNull(server.takeRequest().getHeader("Range"))
            }
            server.enqueue(slice())
            assertThrows(VodDownloadError::class.java) { open(server) }
            server.enqueue(slice().setResponseCode(200))
            assertThrows(VodDownloadError::class.java) { open(server, resume) }
        }
    }

    @Test fun ignoredRangeAndReplacedSourceReturnFullResponses() {
        MockWebServer().use { server ->
            val resume = prepare(server)
            server.enqueue(first().setBody("uvwxyz"))
            open(server, resume).use {
                assertEquals(200, it.code)
                assertEquals("uvwxyz", it.body.string())
            }
            assertNotNull(server.takeRequest().getHeader("If-Range"))
            server.enqueue(first())
            open(server, resume, "/movie?new").close()
            assertNull(server.takeRequest().getHeader("Range"))
        }
    }

    @Test fun redirectNeverReceivesAnotherResourcesValidator() {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                val resume = prepare(server)
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/movie")))
                other.enqueue(first())
                open(server, resume).close()
                val request = other.takeRequest()
                assertNull(request.getHeader("Range"))
                assertNull(request.getHeader("If-Range"))
            }
        }
    }

    @Test fun weakMissingAndUnknownSizeValidatorsCannotResume() {
        MockWebServer().use { server ->
            for (response in listOf(first().setHeader("ETag", "W/$tag"), first().removeHeader("ETag"))) {
                server.enqueue(response)
                open(server).use { assertNull(it.vodValidator(6)) }
            }
            server.enqueue(first())
            open(server).use { assertNull(it.vodValidator(-1)) }
        }
    }

    @Test fun retriesAreBoundedAndRedacted() {
        fun attempts(failure: IOException, expected: Int) {
            var count = 0
            val notes = mutableListOf<String>()
            var elapsed = 0L
            assertThrows(IOException::class.java) {
                runBlocking {
                    retryVodTransfer({}, { notes.add(it) }, { elapsed += it }) {
                        count++
                        throw failure
                    }
                }
            }
            assertEquals(expected, count)
            assertEquals(listOf(0L, 2000L, 7000L)[expected - 1], elapsed)
            assertFalse(notes.any { "secret" in it })
        }
        attempts(VodReadFailure(SocketTimeoutException("secret")), 3)
        attempts(VodHttpFailure(503, false, false), 3)
        attempts(VodHttpFailure(503, false, true), 1)
        attempts(VodHttpFailure(400, true, false), 2)
        attempts(VodHttpFailure(400, false, false), 1)
        attempts(VodHttpFailure(429, false, false), 1)
        attempts(VodWriteFailure(IOException("secret")), 1)
    }

    @Test fun oldQueueRowsStillLoadAndNewRowsKeepTheValidatorPrivate() {
        val old = """{"view":{"id":"a","title":"Movie"},"uid":"movie","episodeId":null,"season":null,"number":null,"destination":{"id":"app:primary","label":"Device"}}"""
        val row = Json.decodeFromString<SavedVod>(old)
        assertNull(row.validator)
        val saved = row.copy(validator = VodValidator("resource", tag, 100))
        assertEquals(saved, Json.decodeFromString<SavedVod>(Json.encodeToString(SavedVod.serializer(), saved)))
        assertFalse(saved.toString().contains("revision1"))
    }

    @Test fun rangeOnlyGoesToThePreviousFinalUrl() {
        MockWebServer().use { server ->
            val resume = prepare(server)
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/movie"))
            server.enqueue(slice())
            open(server, resume, "/start").use { assertEquals(206, it.code) }
            assertNull(server.takeRequest().getHeader("If-Range"))
            assertEquals(tag, server.takeRequest().getHeader("If-Range"))
        }
    }

    @Test fun cancellationDuringBackoffPreventsReopening() {
        var cancelled = false
        var calls = 0
        assertThrows(CancellationException::class.java) {
            runBlocking {
                retryVodTransfer({ if (cancelled) throw CancellationException() }, {}, { cancelled = true }) {
                    calls++
                    throw VodReadFailure(SocketTimeoutException())
                }
            }
        }
        assertEquals(1, calls)
    }
}
