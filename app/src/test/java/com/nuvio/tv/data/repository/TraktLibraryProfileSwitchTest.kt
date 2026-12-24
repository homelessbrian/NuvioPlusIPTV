package com.nuvio.tv.data.repository

import android.content.Context
import com.nuvio.tv.R
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.remote.api.TraktApi
import com.nuvio.tv.data.remote.dto.trakt.TraktIdsDto
import com.nuvio.tv.data.remote.dto.trakt.TraktListItemDto
import com.nuvio.tv.data.remote.dto.trakt.TraktShowDto
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class TraktLibraryProfileSwitchTest {
    @Test
    fun `a library asked for as the profile changes starts empty`() = runBlocking {
        var profile = 1
        // The switch is visible to callers before the service's own collector hears of it.
        val activeProfile = mockk<StateFlow<Int>> {
            every { value } answers { profile }
            coEvery { collect(any()) } coAnswers {
                firstArg<FlowCollector<Int>>().emit(1)
                awaitCancellation()
            }
        }
        val show = TraktListItemDto(
            rank = 1,
            listedAt = "2026-12-01T10:00:00.000Z",
            type = "show",
            show = TraktShowDto(title = "First profile's show", year = 2026, ids = TraktIdsDto(trakt = 10, imdb = "tt0000001", tmdb = 100))
        )
        val traktApi = mockk<TraktApi>(relaxed = true)
        coEvery { traktApi.getUserWatchlist(any(), any(), type = "movies", any(), any(), any(), any()) } returns Response.success(emptyList())
        coEvery { traktApi.getUserWatchlist(any(), any(), type = "shows", any(), any(), any(), any()) } coAnswers {
            if (profile != 1) throw IOException("offline")
            Response.success(listOf(show))
        }
        coEvery { traktApi.getUserLists(any(), any()) } returns Response.success(emptyList())
        val auth = mockk<TraktAuthService>()
        coEvery { auth.executeAuthorizedRequest<Any>(any()) } coAnswers {
            firstArg<suspend (String) -> Response<Any>>()("Bearer test-token")
        }
        val service = TraktLibraryService(
            appContext = mockk<Context>(relaxed = true) { every { getString(R.string.library_watchlist) } returns "Watchlist" },
            traktApi = traktApi,
            traktAuthService = auth,
            profileManager = mockk<ProfileManager> { every { activeProfileId } returns activeProfile },
            storage = FakeTraktLibraryStorage(),
            syncRepository = mockk(relaxed = true) {
                every { state } returns MutableStateFlow(com.nuvio.tv.data.trakt.TraktSyncState())
            }
        )
        assertEquals(listOf("tt0000001"), withTimeout(10_000) { service.observeAllItems().first { it.isNotEmpty() } }.map { it.id })

        profile = 2
        service.ensureFresh()

        assertEquals(emptyList<String>(), service.observeAllItems().first().map { it.id })
    }
}
