/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.data

import com.nuvio.tv.livetv.model.*
import com.nuvio.vpn.android.VpnHttpClient
import io.mockk.*
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class XtreamArchiveTest {
    private val source = PlaylistSource("p", "Fixture", "", xtreamServer = "https://fixture.invalid")
    private val channel = LiveChannel("k", "p", "Fixture", "News", null, null, null, "g", "Live", 1,
        "https://fixture.invalid/live/42.ts")
    private val prefs = spyk(LiveTvPreferences(RuntimeEnvironment.getApplication(),
        mockk(relaxed = true) { every { activeProfileId } returns MutableStateFlow(1) },
        mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
        mockk(relaxed = true) { every { changes } returns flowOf(Unit) }, mockk(relaxed = true)))
    private val db = mockk<EpgDatabase>(relaxed = true)
    private val call = mockk<okhttp3.Call>()
    private val repository: LiveTvRepository

    private fun field(name: String) = LiveTvRepository::class.java.getDeclaredField(name).apply { isAccessible = true }

    init {
        every { prefs.playlists } returns flowOf(listOf(source))
        every { prefs.userState } returns flowOf(LiveUserState())
        coEvery { prefs.currentPlaylists() } returns listOf(source)
        coEvery { prefs.currentSettings() } returns LiveTvSettings()
        repository = LiveTvRepository(RuntimeEnvironment.getApplication(), prefs, db, mockk(relaxed = true))
        val client = mockk<VpnHttpClient>()
        every { client.newCall(any()) } returns call
        field("http").set(repository, client)
    }

    private fun answer(ageSeconds: Long = 0): Response {
        val now = System.currentTimeMillis() / 1000 - ageSeconds
        val json = """{"epg_listings":[{"start_timestamp":${now - 600},"stop_timestamp":${now - 10},"title":"TmV3cw=="}]}"""
        return Response.Builder().request(Request.Builder().url(channel.url).build())
            .protocol(Protocol.HTTP_1_1).code(200).message("OK").body(json.toResponseBody()).build()
    }

    private suspend fun visit() {
        val parent = (field("scope").get(repository) as CoroutineScope).coroutineContext.job
        // Ignore the permanent repository observers, wait for this visit's actual import.
        val existing = parent.children.toSet()
        repository.loadXtreamArchive(listOf(channel), missingOnly = true)
        withTimeout(10000) { parent.children.filterNot { it in existing }.toList().joinAll() }
    }

    private suspend fun rewind(ch: LiveChannel) {
        val parent = (field("scope").get(repository) as CoroutineScope).coroutineContext.job
        val existing = parent.children.toSet()
        val now = System.currentTimeMillis()
        repository.fillGuideHistory(ch, now - 6 * 3_600_000L, now - 1_800_000L)
        withTimeout(10000) { parent.children.filterNot { it in existing }.toList().joinAll() }
    }

    @Test fun rewindPastShortGuideFetchesArchiveOnceAcrossCustomGroups() = runBlocking {
        val live = channel.copy(catchup = CatchupInfo("xtream", null, 3))
        val copy = live.copy(key = ChannelPlacement.keyFor(live.key, "custom:weekend"))
        every { call.execute() } returns answer(3600)
        rewind(copy)
        rewind(live)
        verify(exactly = 1) { call.execute() }
        assertEquals("News", repository.programs.value[live.key]?.single()?.title)
        assertNull(repository.programs.value[copy.key])
    }

    @Test fun rewindChecksDiskBeforeNetworkAndRespectsChannelEligibility() = runBlocking {
        val live = channel.copy(catchup = CatchupInfo("xtream", null, 3))
        field("guideInDb").setBoolean(repository, true)
        every { db.channelRange(live.key, any(), any()) } answers {
            listOf(EpgProgram(secondArg<Long>(), thirdArg<Long>(), "Saved"))
        }
        rewind(channel)
        rewind(live)
        val spot = ChannelPlacement.keyFor(live.key, "custom:local")
        field("placementGuideKeys").set(repository, setOf(spot))
        rewind(live.copy(key = spot))
        verify(exactly = 1) { db.channelRange(any(), any(), any()) }
        verify(exactly = 0) { call.execute() }
    }

    @Test fun revisitAfterNetworkFailureCanRecoverWithoutRestart() = runBlocking {
        every { call.execute() } throws IOException("offline") andThen answer()
        visit()
        assertTrue(repository.programs.value.isEmpty())
        visit()
        assertEquals("News", repository.programs.value[channel.key]?.single()?.title)
        verify(exactly = 2) { call.execute() }
    }

    @Test fun removedPlaylistCannotPublishALateGuideResponse() = runBlocking {
        every { call.execute() } answers {
            coEvery { prefs.currentPlaylists() } returns emptyList()
            answer()
        }
        visit()
        verify(exactly = 1) { call.execute() }
        assertTrue(repository.programs.value.isEmpty())
    }

    @Test fun replacementWithTheSameIdCannotInheritOldArchiveRows() = runBlocking {
        field("guideInDb").setBoolean(repository, true)
        every { call.execute() } answers {
            coEvery { prefs.currentPlaylists() } returns listOf(source.copy(xtreamServer = "https://new.invalid"))
            answer()
        }
        visit()
        verify(exactly = 1) { call.execute() }
        verify(exactly = 0) { db.putChannelRange(any(), any(), any(), any()) }
        assertTrue(repository.programs.value.isEmpty())
    }

    @Test fun compactPlaybackKeepsArchiveOnDiskWithoutReopeningNowNext() = runBlocking {
        field("guideInDb").setBoolean(repository, true)
        @Suppress("UNCHECKED_CAST")
        val compact = PlaybackMemory::class.java.getDeclaredField("trimming").apply { isAccessible = true }
            .get(PlaybackMemory) as MutableStateFlow<Boolean>
        val previous = compact.value
        try {
            every { call.execute() } answers { compact.value = true; answer() }
            visit()
            verify(exactly = 1) { db.putChannelRange(channel.key, any(), any(), any()) }
            // Only the initial missing-listings check before the network call.
            verify(exactly = 1) { db.nowNext(any(), channels = listOf(channel.key)) }
            assertTrue(repository.programs.value.isEmpty())
        } finally {
            compact.value = previous
        }
    }
}
