/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.nuvio.tv.livetv.data

import com.nuvio.stalker.*
import com.nuvio.tv.livetv.model.*
import com.nuvio.tv.livetv.stalker.StalkerGateway
import io.mockk.*
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class StalkerGuideStorageTest {
    private val source = PlaylistSource("p", "Fixture", "", sourceType = "stalker",
        stalkerConfig = StalkerConfig("https://portal.invalid/c/", "02:00:00:00:00:01"))
    private val ref = StalkerStreamRef(StalkerContentKind.LIVE, "10", "fixture", sourceIdentity = StalkerGateway.identity(source))
    private val row = LiveChannel("key", "p", "Fixture", "TV", "10", null, null, "g", "Live", 1, "", stalkerRef = ref)
    private val now = System.currentTimeMillis()
    private val show = StalkerProgramme("10", "id", "Game", now - 60_000, now + 3_600_000)
    private val client = mockk<StalkerClient>()
    private val prefs = mockk<LiveTvPreferences>(relaxed = true)
    private val gateway = mockk<StalkerGateway>(relaxed = true)

    private fun repository(): LiveTvRepository {
        every { prefs.playlists } returns flowOf(listOf(source))
        every { prefs.userState } returns flowOf(LiveUserState())
        coEvery { prefs.currentPlaylists() } returns listOf(source)
        coEvery { prefs.currentSettings() } returns LiveTvSettings()
        coEvery { prefs.withCurrentPlaylist<Any>(any(), any()) } coAnswers { secondArg<() -> Any>()() }
        coEvery { gateway.client(source) } returns client
        return LiveTvRepository(RuntimeEnvironment.getApplication(), prefs, mockk(relaxed = true), gateway)
    }

    private suspend fun download(repo: LiveTvRepository, file: File): Boolean =
        suspendCoroutineUninterceptedOrReturn { continuation ->
            LiveTvRepository::class.java.declaredMethods.single { it.name == "downloadStalkerGuide" }
                .apply { isAccessible = true }.invoke(repo, source, file, LiveTvSettings(), continuation)
        }

    @Suppress("UNCHECKED_CAST")
    private fun <T> LiveTvRepository.seed(name: String, value: T) {
        val field = LiveTvRepository::class.java.getDeclaredField(name).apply { isAccessible = true }
        (field.get(this) as MutableStateFlow<T>).value = value
    }

    @Test fun emptyRefreshCannotReplaceTheLastGoodGuide() = runBlocking {
        val repo = repository()
        repo.seed("_channels", listOf(row))
        // The portal has no cache on first sync. Windows cannot rename over an existing file.
        val file = File(RuntimeEnvironment.getApplication().cacheDir, "guide-$now.gz")
        try {
            coEvery { client.streamGuide(any(), any(), any()) } coAnswers { thirdArg<(StalkerProgramme) -> Unit>()(show) }
            assertTrue(download(repo, file))
            val saved = file.readBytes()
            assertTrue(GZIPInputStream(saved.inputStream()).bufferedReader().use { it.readText() }.contains("Game"))
            coEvery { client.streamGuide(any(), any(), any()) } returns Unit
            assertFalse(download(repo, file))
            assertArrayEquals(saved, file.readBytes())
            assertFalse(File(file.path + ".tmp").exists())
        } finally { file.delete() }
    }

    @Test fun missingLiveRowFillsWithoutCatchupOrOverwritingOtherGuides() = runBlocking {
        val repo = repository()
        val external = row.copy(key = "external")
        val unassigned = row.copy(key = "off")
        repo.seed("_autoMatches", mapOf(external.key to EpgAssignment("xmltv", "station")))
        every { prefs.userState } returns flowOf(LiveUserState(epgOverrides = mapOf(unassigned.key to EpgAssignment.None)))
        coEvery { client.channelDay("10", any()) } returns listOf(show)
        repo.fillStalkerGuide(listOf(external, unassigned, row), now)
        assertEquals(setOf(row.key), repo.programs.value.keys)
        assertEquals("Game", repo.programs.value.getValue(row.key).single().title)
        repo.fillStalkerGuide(listOf(row), now)
        coVerify(exactly = 1) { client.channelDay(any(), any()) }
    }

    private suspend fun LiveTvRepository.readArchive() {
        val parent = (LiveTvRepository::class.java.getDeclaredField("scope")
            .apply { isAccessible = true }.get(this) as CoroutineScope).coroutineContext.job
        val existing = parent.children.toSet()
        loadXtreamArchive(listOf(row.copy(catchup = CatchupInfo("stalker", null, 7))))
        withTimeout(10_000) { parent.children.filterNot { it in existing }.toList().joinAll() }
    }

    @Test fun shortHistoryOnlyRequestsIntersectingDates() = runBlocking {
        every { prefs.activeProfileId } returns MutableStateFlow(1)
        val repo = repository()
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 6)
        val dates = mutableListOf<String>()
        coEvery { client.archiveGuide("10", capture(dates)) } returns listOf(show)
        repo.readArchive()
        assertEquals("Game", repo.programs.value[row.key]?.firstOrNull()?.title)
        org.junit.Assert.assertTrue(dates.size in 1..2)
        assertEquals(dates.distinct(), dates)
    }

    @Test fun failureOnOlderDateKeepsTheGoodDayAndAllowsRetry() = runBlocking {
        every { prefs.activeProfileId } returns MutableStateFlow(1)
        val repo = repository()
        coEvery { prefs.currentSettings() } returns LiveTvSettings(epgPastHours = 48)
        val past = show.copy(startMillis = now - 3_600_000, stopMillis = now - 60_000, archiveProgramId = "id")
        var calls = 0
        coEvery { client.archiveGuide("10", any()) } coAnswers {
            when (++calls) {
                1 -> listOf(past)
                2 -> throw java.io.IOException("Unavailable date")
                else -> emptyList()
            }
        }
        repo.readArchive()
        assertEquals("id", repo.programs.value[row.key]?.single()?.providerProgramId)
        repo.readArchive()
        org.junit.Assert.assertTrue(calls > 2)
    }
}
