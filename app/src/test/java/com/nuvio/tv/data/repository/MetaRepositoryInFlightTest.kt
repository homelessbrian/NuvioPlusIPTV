/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.MetaDto
import com.nuvio.tv.data.remote.dto.MetaResponseDto
import com.nuvio.tv.data.remote.dto.VideoDto
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.AddonResource
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.util.concurrent.atomic.AtomicInteger

class MetaRepositoryInFlightTest {
    private val contentId = "tt0944947"
    private val firstAddon = addon("first")
    private val secondAddon = addon("second")

    @Test
    fun `overlapping all-addons callers receive one missing result from one request`() = runBlocking {
        withTimeout(5_000) {
            val requestStarted = CompletableDeferred<Unit>()
            val releaseRequest = CompletableDeferred<Unit>()
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(url(firstAddon)) } coAnswers {
                requestStarted.complete(Unit)
                releaseRequest.await()
                missingMeta()
            }
            val repository = repository(api, firstAddon)

            val first = async { repository.getMetaFromAllAddons("movie", contentId).last() }
            requestStarted.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                repository.getMetaFromAllAddons("movie", contentId).last()
            }
            releaseRequest.complete(Unit)

            assertEquals(NetworkResult.META_NOT_FOUND_CODE, (first.await() as NetworkResult.Error).code)
            assertEquals(NetworkResult.META_NOT_FOUND_CODE, (second.await() as NetworkResult.Error).code)
            coVerify(exactly = 1) { api.getMeta(url(firstAddon)) }
        }
    }

    @Test
    fun `all-addons lookups with different candidate types do not share a missing result`() =
        assertSeparateMetadataRoutes { repository, type -> repository.getMetaFromAllAddons(type, contentId) }

    @Test
    fun `primary lookups at different endpoints do not share a missing result`() =
        assertSeparateMetadataRoutes { repository, type -> repository.getMetaFromPrimaryAddon(type, contentId) }

    private fun assertSeparateMetadataRoutes(
        lookup: (MetaRepositoryImpl, String) -> Flow<NetworkResult<Meta>>
    ) = runBlocking {
        withTimeout(5_000) {
            val seriesStarted = CompletableDeferred<Unit>()
            val releaseSeries = CompletableDeferred<Unit>()
            val addon = firstAddon.copy(
                types = listOf(ContentType.SERIES),
                rawTypes = listOf("tv", "series"),
                resources = listOf(AddonResource("meta", listOf("tv", "series"), idPrefixes = null))
            )
            val seriesUrl = "${addon.baseUrl}/meta/series/$contentId.json"
            val tvUrl = "${addon.baseUrl}/meta/tv/$contentId.json"
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(seriesUrl) } coAnswers {
                seriesStarted.complete(Unit)
                releaseSeries.await()
                missingMeta()
            }
            coEvery { api.getMeta(tvUrl) } returns Response.success(
                MetaResponseDto(
                    MetaDto(
                        id = contentId,
                        type = "series",
                        name = "TV Fixture",
                        videos = listOf(VideoDto(id = "$contentId:1:1", name = "Pilot", season = 1, episode = 1))
                    )
                )
            )
            val repository = repository(api, addon)

            val series = async { lookup(repository, "series").last() }
            seriesStarted.await()
            val tv = async(start = CoroutineStart.UNDISPATCHED) {
                lookup(repository, "tv").last()
            }
            releaseSeries.complete(Unit)

            assertTrue("The series endpoint should report missing metadata", series.await() is NetworkResult.Error)
            val tvResult = tv.await()
            assertTrue("The TV endpoint should return metadata, got $tvResult", tvResult is NetworkResult.Success)
            assertEquals("TV Fixture", (tvResult as NetworkResult.Success).data.name)
            coVerify(exactly = 1) { api.getMeta(seriesUrl) }
            coVerify(exactly = 1) { api.getMeta(tvUrl) }
        }
    }

    @Test
    fun `late success cannot overwrite a newer result after clearing metadata`() = runBlocking {
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(url(firstAddon)) } coAnswers {
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    release.await()
                    foundMeta("Old")
                } else foundMeta("Fresh")
            }
            val repository = repository(api, firstAddon)
            suspend fun title() = (repository.getMeta(firstAddon.baseUrl, "movie", contentId)
                .last() as NetworkResult.Success).data.name
            val old = async { title() }
            started.await()
            repository.clearCache()
            try {
                assertEquals("Fresh", title())
            } finally {
                release.complete(Unit)
            }
            assertEquals("Old", old.await())
            assertEquals("Fresh", repository.getCachedMeta("movie", contentId)?.name)
            assertEquals("Fresh", title())
            assertEquals(2, calls.get())
        }
    }

    @Test
    fun `a direct lookup cannot override the preferred addon for a later search`() = runBlocking {
        val api = mockk<AddonApi>()
        coEvery { api.getMeta(url(firstAddon)) } returns foundMeta("Preferred")
        coEvery { api.getMeta(url(secondAddon)) } returns foundMeta("Direct")
        val repository = repository(api, firstAddon, secondAddon)
        repository.getMeta(secondAddon.baseUrl, "movie", contentId).last()
        assertEquals("Direct", repository.getCachedMeta("movie", contentId)?.name)
        val result = repository.getMetaFromAllAddons("movie", contentId).last()
        assertEquals("Preferred", (result as NetworkResult.Success).data.name)
    }

    @Test
    fun `cached unrestricted result cannot bypass the catalog source rule`() = runBlocking {
        val api = mockk<AddonApi>()
        coEvery { api.getMeta(url(firstAddon)) } returns foundMeta()
        val repository = repository(api, firstAddon)
        assertTrue(repository.getMetaFromAllAddons("movie", contentId).last() is NetworkResult.Success)
        val scoped = repository.getMetaFromAllAddons("movie", contentId, firstAddon.baseUrl).last()
        assertEquals(NetworkResult.SOURCE_SUFFICIENT_CODE, (scoped as NetworkResult.Error).code)
        coVerify(exactly = 1) { api.getMeta(url(firstAddon)) }
    }

    @Test
    fun `a request that finishes after a clear cannot remove the replacement request`() = runBlocking {
        withTimeout(5_000) {
            val oldStarted = CompletableDeferred<Unit>()
            val replacementStarted = CompletableDeferred<Unit>()
            val releaseOld = CompletableDeferred<Unit>()
            val releaseReplacement = CompletableDeferred<Unit>()
            val calls = AtomicInteger()
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(url(firstAddon)) } coAnswers {
                if (calls.incrementAndGet() == 1) {
                    oldStarted.complete(Unit)
                    releaseOld.await()
                    missingMeta()
                } else {
                    replacementStarted.complete(Unit)
                    releaseReplacement.await()
                    foundMeta()
                }
            }
            val repository = repository(api, firstAddon)

            val old = async { repository.getMeta(firstAddon.baseUrl, "movie", contentId).last() }
            oldStarted.await()
            repository.clearCache()
            val replacement = async { repository.getMeta(firstAddon.baseUrl, "movie", contentId).last() }
            replacementStarted.await()
            releaseOld.complete(Unit)
            old.await()

            val joined = async(start = CoroutineStart.UNDISPATCHED) {
                repository.getMeta(firstAddon.baseUrl, "movie", contentId).last()
            }
            releaseReplacement.complete(Unit)

            assertEquals("Fixture Meta", (replacement.await() as NetworkResult.Success).data.name)
            assertEquals(replacement.await(), joined.await())
            coVerify(exactly = 2) { api.getMeta(url(firstAddon)) }
        }
    }

    @Test
    fun `all-addons callers retain their own source addon policy`() = runBlocking {
        withTimeout(5_000) {
            val secondAddonStarted = CompletableDeferred<Unit>()
            val releaseSecondAddon = CompletableDeferred<Unit>()
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(url(firstAddon)) } returns missingMeta()
            coEvery { api.getMeta(url(secondAddon)) } coAnswers {
                secondAddonStarted.complete(Unit)
                releaseSecondAddon.await()
                foundMeta()
            }
            val repository = repository(api, firstAddon, secondAddon)

            val unrestricted = async { repository.getMetaFromAllAddons("movie", contentId).last() }
            secondAddonStarted.await()
            val scoped = async(start = CoroutineStart.UNDISPATCHED) {
                repository.getMetaFromAllAddons("movie", contentId, secondAddon.baseUrl).last()
            }
            // If the scoped request joins the unrestricted one, completing this request would
            // make both callers consume the addon's meta instead of using the catalog item.
            val scopedResult = try {
                withTimeout(2_000) { scoped.await() }
            } finally {
                releaseSecondAddon.complete(Unit)
            }

            assertEquals(NetworkResult.SOURCE_SUFFICIENT_CODE, (scopedResult as NetworkResult.Error).code)
            assertEquals("Fixture Meta", (unrestricted.await() as NetworkResult.Success).data.name)
        }
    }

    @Test
    fun `a lookup that finishes during a caller's loading emission supplies the cached result`() = runBlocking {
        withTimeout(5_000) {
            val loading = CompletableDeferred<Unit>()
            val releaseLoading = CompletableDeferred<Unit>()
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(url(firstAddon)) } returns foundMeta()
            val repository = repository(api, firstAddon)

            val paused = async {
                repository.getMeta(firstAddon.baseUrl, "movie", contentId).onEach {
                    if (it is NetworkResult.Loading) {
                        loading.complete(Unit)
                        releaseLoading.await()
                    }
                }.last()
            }
            loading.await()
            val fetched = repository.getMeta(firstAddon.baseUrl, "movie", contentId).last()
            releaseLoading.complete(Unit)

            assertEquals("Fixture Meta", (fetched as NetworkResult.Success).data.name)
            assertEquals(fetched, paused.await())
            coVerify(exactly = 1) { api.getMeta(url(firstAddon)) }
        }
    }

    @Test
    fun `cancelling a primary lookup caller leaves the request available to another caller`() = runBlocking {
        withTimeout(5_000) {
            val requestStarted = CompletableDeferred<Unit>()
            val releaseRequest = CompletableDeferred<Unit>()
            val api = mockk<AddonApi>()
            coEvery { api.getMeta(url(firstAddon)) } coAnswers {
                requestStarted.complete(Unit)
                releaseRequest.await()
                foundMeta()
            }
            val repository = repository(api, firstAddon)

            val first = async { repository.getMetaFromPrimaryAddon("movie", contentId).last() }
            requestStarted.await()
            first.cancelAndJoin()
            val second = async(start = CoroutineStart.UNDISPATCHED) {
                repository.getMetaFromPrimaryAddon("movie", contentId).last()
            }
            releaseRequest.complete(Unit)

            assertEquals("Fixture Meta", (second.await() as NetworkResult.Success).data.name)
            coVerify(exactly = 1) { api.getMeta(url(firstAddon)) }
        }
    }

    private fun addon(key: String) = Addon(
        id = "fixture.$key",
        name = "Fixture $key",
        version = "1.0.0",
        description = null,
        logo = null,
        baseUrl = "https://$key.addon.example",
        catalogs = emptyList(),
        types = listOf(ContentType.MOVIE),
        rawTypes = listOf("movie"),
        resources = listOf(AddonResource(name = "meta", types = listOf("movie"), idPrefixes = null)),
        idPrefixes = listOf("tt")
    )

    private fun url(addon: Addon) = "${addon.baseUrl}/meta/movie/$contentId.json"

    private fun missingMeta() = Response.success(MetaResponseDto(meta = null))

    private fun foundMeta(name: String = "Fixture Meta") = Response.success(
        MetaResponseDto(meta = MetaDto(id = contentId, type = "movie", name = name))
    )

    private fun repository(api: AddonApi, vararg addons: Addon): MetaRepositoryImpl {
        val context = mockk<Context> {
            every { getString(any()) } returns "Episode"
            every { getString(any(), *anyVararg()) } returns "Fixture error"
        }
        val addonsRepository = mockk<AddonRepository> {
            every { getInstalledAddons() } returns flowOf(addons.toList())
        }
        return MetaRepositoryImpl(context, api, addonsRepository, mockk())
    }
}
