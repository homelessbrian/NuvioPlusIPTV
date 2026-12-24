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

    @Test fun finishedLookupNotYetClearedDoesNotSwallowTheNextVisit() = runBlocking {
        @Suppress("UNCHECKED_CAST")
        val lookups = field("archiveFetched").get(repository) as MutableMap<String, Job>
        lookups[channel.key] = Job().apply { complete() }
        every { call.execute() } returns answer()
        visit()
        assertEquals("News", repository.programs.value[channel.key]?.single()?.title)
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

    @Test fun pastShowsFillsShortHistoryAndExpandsOnceWhenTheLimitChanges() = runBlocking {
        val ch = channel.copy(catchup = CatchupInfo("xtream", null, 3))
        every { call.execute() } answers {
            val now = System.currentTimeMillis() / 1000
            val rows = """{"epg_listings":[
                {"start_timestamp":${now - 600},"stop_timestamp":${now - 10},"title":"TmV3cw=="},
                {"start_timestamp":${now - 43200},"stop_timestamp":${now - 39600},"title":"R2FtZQ=="}]}"""
            answer().newBuilder().body(rows.toResponseBody()).build()
        }
        repository.fillPastShows(channel)
        verify(exactly = 0) { call.execute() }
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 6)
        repository.fillPastShows(ch)
        assertEquals(listOf("News"), repository.programs.value[ch.key]?.map { it.title })
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 72)
        repository.fillPastShows(ch)
        repository.fillPastShows(ch)
        assertEquals(listOf("Game", "News"), repository.programs.value[ch.key]?.map { it.title })
        verify(exactly = 2) { call.execute() }
    }

    @Test fun emptyArchiveIsThrottledThenRetriedWithoutRestart() = runBlocking {
        val ch = channel.copy(catchup = CatchupInfo("xtream", null, 3))
        val empty = answer().newBuilder().body("""{"epg_listings":[]}""".toResponseBody()).build()
        every { call.execute() } returns empty andThen answer()
        repository.fillPastShows(ch)
        repository.fillPastShows(ch)
        verify(exactly = 1) { call.execute() }
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(31))
        repository.fillPastShows(ch)
        assertEquals("News", repository.programs.value[ch.key]?.single()?.title)
        verify(exactly = 2) { call.execute() }
    }

    private val catchup = channel.copy(catchup = CatchupInfo("xtream", null, 3))

    @Test fun positiveDisplayShiftShouldKeepEligibleBroadcasts() = runBlocking {
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 6, epgOffsetMinutes = 120)
        every { call.execute() } returns answer(7 * 3600)
        repository.fillPastShows(catchup)
        verify(exactly = 1) { call.execute() }
        assertEquals("The shifted airing falls inside six hours", "News", repository.programs.value[channel.key]?.firstOrNull()?.title)
    }

    @Test fun currentOnlyResponseShouldNotCertifyAnArchive() = runBlocking {
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 6)
        val now = System.currentTimeMillis() / 1000
        val js = """{"epg_listings":[{"start_timestamp":${now - 40},"stop_timestamp":${now + 1000},"title":"TGl2ZQ=="}]}"""
        val current = answer().newBuilder().body(js.toResponseBody()).build()
        every { call.execute() } returns current andThen answer(3600)
        repository.fillPastShows(catchup)
        assertEquals("Live", repository.programs.value[channel.key]?.firstOrNull()?.title)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(5))
        repository.fillPastShows(catchup)
        assertTrue("Retry after 5 min should retrieve older broadcasts", repository.programs.value[channel.key].orEmpty().any { it.title == "News" })
    }

    @Test fun switchingProfileDuringRequestShouldNotSwallowNewRead() = runBlocking {
        val profiles = prefs.activeProfileId as MutableStateFlow<Int>
        val began = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        every { call.execute() } answers {
            began.countDown()
            release.await(5, java.util.concurrent.TimeUnit.SECONDS)
            answer(1800)
        } andThen answer(3600)
        val one = launch(Dispatchers.Default) { repository.fillPastShows(catchup) }
        assertTrue("first started",began.await(5, java.util.concurrent.TimeUnit.SECONDS))
        profiles.value = 2
        val two = launch(start = CoroutineStart.UNDISPATCHED) { repository.fillPastShows(catchup) }
        release.countDown()
        joinAll(one, two)
        assertEquals("New profile should have its own reply","News",repository.programs.value[channel.key]?.firstOrNull()?.title)
    }
    @Test fun changingHistoryWhileLoadingShouldReturnExpandedArchive() = runBlocking {
        val began = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val age = 12 * 3600L
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 6)
        every { call.execute() } answers {
            began.countDown()
            release.await(5, java.util.concurrent.TimeUnit.SECONDS)
            answer(age)
        } andThen answer(age)
        val one = launch(Dispatchers.Default) { repository.fillPastShows(catchup) }
        assertTrue(began.await(5, java.util.concurrent.TimeUnit.SECONDS))
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 72)
        val two = launch(start = CoroutineStart.UNDISPATCHED) { repository.fillPastShows(catchup) }
        release.countDown()
        joinAll(one, two)
        assertEquals("expanded while a six-hour lookup was running", "News",repository.programs.value[channel.key]?.firstOrNull()?.title)
    }

    @Test fun completeCoverageIncludesPartialFirstAndLastShowsButNotInteriorGaps() {
        val rows = (0L..6L).map { EpgProgram(it * 100, it * 100 + 100, "Episode $it") }
        assertTrue(archiveCovers(rows, catchup, 20, 620))
        assertFalse(archiveCovers(rows.drop(1), catchup, 20, 620))
        assertFalse(archiveCovers(rows.filterIndexed { i, _ -> i != 2 }, catchup, 20, 620))
        assertFalse(archiveCovers(rows.take(6), catchup, 20, 620))
    }

    @Test fun providerRowsOnlyFillGapsInTheStoredGuide() = runBlocking {
        val saved = EpgProgram(100, 200, "Custom", description = "Description")
        val rows = listOf(EpgProgram(0, 100, "First"), EpgProgram(105, 210, "Conflicting"), EpgProgram(210, 250, "Last"))
        assertEquals(listOf("First", "Last"), archiveGaps(rows, listOf(saved)).map { it.title })
        field("guideInDb").setBoolean(repository, true)
        every { db.channelRange(channel.key, any(), any()) } answers {
            listOf(saved.copy(startMs = secondArg<Long>(), stopMs = thirdArg<Long>()))
        }
        every { call.execute() } returns answer(1800)
        repository.fillPastShows(catchup)
        verify(exactly = 1) { call.execute() }
        verify(exactly = 0) { db.putChannelRange(any(), any(), any(), any()) }
    }
}
