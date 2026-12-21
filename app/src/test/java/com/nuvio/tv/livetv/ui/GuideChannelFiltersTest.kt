package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.GuideListingCoverage
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.data.M3uParser
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideChannelLanguages
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.LiveUserState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideChannelFiltersTest {
    @Test fun `explicit per-feed labels outrank group defaults and broadcast region`() {
        val english = GuideChannelFilters(language = "en", includeUnknown = false)
        val spanish = "US (Paramount 015) | UFC Fight Night en Español (2026-12-05 10:00:10)"
        assertFalse(english.matchesLanguage(spanish, "US: English"))
        assertTrue(GuideChannelFilters(language = "es", includeUnknown = false).matchesLanguage(spanish, "US: English"))
        assertTrue(english.matchesLanguage("US (Paramount 013) | UFC Fight Night: English (2026-12-05 10:00:00)", "USA: Latino"))
        assertTrue(english.matchesLanguage("Channel [English] / [Spanish]", ""))
    }

    @Test fun `unknown language is distinct from country and competition names`() {
        val unknown = GuideChannelFilters(language = GuideChannelLanguages.UNKNOWN)
        assertTrue(unknown.matchesLanguage("BE| VOO SPORT WORLD", "Belgium"))
        assertTrue(unknown.matchesLanguage("US | English Football League: Swansea City vs Cardiff City", "US Sports"))
        assertFalse(unknown.matchesLanguage("Channel 42", "USA | Latino"))
        assertTrue(GuideChannelFilters(language = "en").matchesLanguage("|US| FOX 53 Pittsburgh", ""))
        assertFalse(GuideChannelFilters(language = "en", includeUnknown = false).matchesLanguage("|US| FOX 53 Pittsburgh", ""))
    }

    @Test fun `declared M3U audio languages outrank group and title labels`() {
        val playlist = """
            #EXTM3U
            #EXTINF:-1 language="fr" tvg-language="en" audio-language="es-MX;ell" group-title="English",Channel [English]
            https://example.com/live
            #EXTINF:-1 group-title="Spanish",Second channel
            https://example.com/second
        """.trimIndent()
        val (declared, unlabelled) = M3uParser.parse(playlist.reader().buffered()).entries
        assertEquals("es-MX;ell", declared.guideLanguage)
        assertEquals(setOf("es", "el"), GuideChannelLanguages.forFeed(declared.name, declared.group.orEmpty(), declared.guideLanguage))
        assertEquals(null, unlabelled.guideLanguage)
        assertEquals(setOf("es"), GuideChannelLanguages.forFeed(unlabelled.name, unlabelled.group.orEmpty(), unlabelled.guideLanguage))
    }

    @Test fun `pending and unavailable guide results leave channels usable`() {
        val pending = GuideFilterCoverage()
        val unavailable = GuideFilterCoverage(checking = false)

        for (coverage in listOf(pending, unavailable)) {
            assertTrue(coverage.result.allowsChannel("fox", GuideListings.AVAILABLE))
            assertTrue(coverage.result.allowsChannel("espn", GuideListings.MISSING))
        }
    }

    @Test fun customGroupFilterUsesTheListingsAssignedToEachCopy() {
        val base = LiveChannel(
            "fox", "test", "test", "FOX 53", null, null, null, "locals", "Locals", 1, "https://example.com/live"
        )
        val other = base.copy(key = "nbc", name = "NBC")
        val id = ChannelGroup.CUSTOM_PREFIX + "loc"
        val spot = ChannelPlacement.keyFor(base.key, id)
        val missingId = ChannelGroup.CUSTOM_PREFIX + "missing"
        val emptySpot = ChannelPlacement.keyFor(other.key, missingId)
        val lineup = listOf(base, other)
        val scanner = GuideListingCoverage(lineup)
        scanner.add(listOf(spot, other.key), "Evening news", hasShowDetails = true)
        val coverage = GuideListingsSnapshot(lineup, scanner.result())
        assertFalse(coverage.allowsChannel(base.key, GuideListings.AVAILABLE))
        assertTrue(coverage.allowsChannel(spot, GuideListings.AVAILABLE))
        val user = LiveUserState(customGroups = listOf(
            CustomGroup(id, "My locals", listOf(spot)),
            CustomGroup(missingId, "Missing listings", listOf(emptySpot)),
        ))
        val lists = prepareGuideLists(
            listOf(other), user, LiveTvSettings(), placementSources = lineup,
            placementCoverage = listOf(spot, emptySpot).associateWith { coverage.allowsChannel(it, GuideListings.AVAILABLE) },
        )
        val custom = lists.select(id, "", true, false, emptySet())
        assertEquals(listOf(spot), custom.channels.map { it.key })
        assertEquals(1, custom.groups.single { it.id == id }.count)
        assertEquals(0, custom.groups.firstOrNull { it.id == missingId }?.count ?: 0)
        assertTrue(lists.select(missingId, "", true, false, emptySet()).channels.isEmpty())
        assertEquals(listOf(other.key), lists.select(ChannelGroup.ALL, "", true, false, emptySet()).channels.map { it.key })
    }

    @Test fun `a completed scan applies each provider listings filter`() {
        val coverage = GuideListingsSnapshot(emptyList(), mapOf(
            "fox" to GuideListings.AVAILABLE,
            "espn" to GuideListings.PLACEHOLDER,
        ))

        assertTrue(coverage.allowsChannel("fox", GuideListings.AVAILABLE))
        assertFalse(coverage.allowsChannel("espn", GuideListings.AVAILABLE))
        assertTrue(coverage.allowsChannel("espn", GuideListings.PLACEHOLDER))
        assertTrue(coverage.allowsChannel("unknown", GuideListings.MISSING))
        assertFalse(coverage.allowsChannel("unknown", GuideListings.AVAILABLE))
        assertTrue(coverage.allowsChannel("unknown", GuideListings.ALL))
    }

    @Test fun `rechecking retains coverage for the same playlist snapshot only`() {
        val channel = LiveChannel(
            "fox", "test", "test", "FOX 53", null, null, null, "locals", "Locals", 1, "https://example.com/live"
        )
        val original = listOf(channel)
        val replacement = listOf(channel.copy())
        val previous = GuideListingsSnapshot(original, emptyMap())
        val rechecking = GuideFilterCoverage(previous)

        assertFalse(rechecking.result?.forChannels(original).allowsChannel("fox", GuideListings.AVAILABLE))
        assertTrue(rechecking.result?.forChannels(replacement).allowsChannel("fox", GuideListings.AVAILABLE))
        assertTrue(GuideChannelFilters("en", includeUnknown = true).matchesLanguage(channel.name, channel.group))
        assertFalse(GuideChannelFilters("en", includeUnknown = false).matchesLanguage(channel.name, channel.group))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun coldStartAndGuideRefreshKeepChannelsVisibleWhileCoverageLoads() = runTest {
        val sourceChannels = MutableStateFlow(listOf(LiveChannel(
            "fox", "test", "test", "FOX 53", null, null, null, "locals", "Locals", 1, "https://example.com/live"
        )))
        val sourceStatus = MutableStateFlow(LiveTvStatus(loading = true))
        val generation = MutableStateFlow(0)
        val firstRead = CompletableDeferred<Map<String, GuideListings>?>()
        val refreshRead = CompletableDeferred<Map<String, GuideListings>?>()
        var reads = 0
        val repository = mockk<LiveTvRepository> {
            every { guideChannels } returns sourceChannels
            every { status } returns sourceStatus
            every { guideGeneration } returns generation
            coEvery { providerGuideCoverage(any(), any(), any()) } coAnswers {
                (if (++reads == 1) firstRead else refreshRead).await()
            }
        }
        val prefs = mockk<LiveTvPreferences> {
            every { guideChannelFilters } returns MutableStateFlow(GuideChannelFilters(listings = GuideListings.AVAILABLE))
            every { settings } returns MutableStateFlow(LiveTvSettings(guideFilterListings = GuideListings.AVAILABLE.name))
        }
        val session = GuideFilterSession(repository, prefs, backgroundScope)
        backgroundScope.launch { session.coverage.collect {} }
        runCurrent()
        assertEquals(0, reads)
        assertTrue(session.coverage.value.result.allowsChannel("fox", GuideListings.AVAILABLE))

        sourceStatus.value = LiveTvStatus(loadedOnce = true)
        runCurrent()
        assertEquals(1, reads)
        assertTrue(session.coverage.value.checking)
        assertTrue(session.coverage.value.result.allowsChannel("fox", GuideListings.AVAILABLE))
        firstRead.complete(emptyMap())
        runCurrent()
        assertFalse(session.coverage.value.checking)
        assertFalse(session.coverage.value.result.allowsChannel("fox", GuideListings.AVAILABLE))

        generation.value++
        runCurrent()
        assertEquals(2, reads)
        assertTrue(session.coverage.value.checking)
        assertFalse(session.coverage.value.result.allowsChannel("fox", GuideListings.AVAILABLE))
        refreshRead.complete(null)
        runCurrent()
        assertFalse(session.coverage.value.checking)
        assertTrue(session.coverage.value.result.allowsChannel("fox", GuideListings.AVAILABLE))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun rapidFilterEditsKeepTheirOrderAndDoNotOverwriteOtherChoices() = runTest {
        val saved = MutableStateFlow(GuideChannelFilters())
        val finishFirstWrite = CompletableDeferred<Unit>()
        var writes = 0
        val prefs = mockk<LiveTvPreferences> {
            every { guideChannelFilters } returns saved
            every { settings } returns MutableStateFlow(LiveTvSettings())
            coEvery { editGuideChannelFilters(any()) } coAnswers {
                if (++writes == 1) finishFirstWrite.await()
                saved.value = firstArg<(GuideChannelFilters) -> GuideChannelFilters>()(saved.value)
            }
        }
        val repository = mockk<LiveTvRepository> {
            every { guideChannels } returns MutableStateFlow(emptyList())
            every { guideGeneration } returns MutableStateFlow(0)
            every { status } returns MutableStateFlow(LiveTvStatus())
        }
        val session = GuideFilterSession(repository, prefs, backgroundScope)
        session.update { it.copy(language = "en") }
        session.update { it.copy(language = "es") }
        session.update { it.copy(listings = GuideListings.AVAILABLE) }
        runCurrent()
        assertEquals(1, writes)
        finishFirstWrite.complete(Unit)
        runCurrent()
        assertEquals(3, writes)
        assertEquals(GuideChannelFilters(language = "es", listings = GuideListings.AVAILABLE), session.selection.value)
    }

    @Test fun `event slot filler with a description is not a provider listing`() {
        val channel = LiveChannel(
            "slot", "one", "One", "(ESPN+ 511)", null, null, null, "events", "Events", 1, "https://example.invalid/event"
        )
        val channels = listOf(channel)
        val coverage = GuideListingCoverage(channels)
        val keys = listOf(channel.key)
        for (title in listOf("No scheduled event", " NO EVENTS SCHEDULED. ", "No scheduled events", "No event scheduled")) {
            coverage.add(keys, title, hasShowDetails = true)
            val snapshot = GuideListingsSnapshot(channels, coverage.result())
            assertFalse(snapshot.allowsChannel(channel.key, GuideListings.AVAILABLE))
            assertTrue(snapshot.allowsChannel(channel.key, GuideListings.PLACEHOLDER))
        }
        coverage.add(keys, "Penguins at Flyers", hasShowDetails = false)
        coverage.add(keys, "No scheduled event", hasShowDetails = true)
        assertEquals(GuideListings.AVAILABLE, coverage.result()[channel.key])
    }

    @Test fun `placeholder windows and real provider events stay distinct`() {
        fun channel(key: String, name: String, tvgName: String? = null) = LiveChannel(
            key, "test", "test", name, null, tvgName, null, "events", "Events", 1, "https://example.com/live"
        )

        val source = listOf(
            channel("named", "Channel 42 HD", "Channel 42"), channel("blank", "Event 1"),
            channel("actual", "UFC: Main Card"), channel("mixed", "Sports 7"), channel("missing", "Event 9")
        )
        val scanner = GuideListingCoverage(source)
        scanner.add(listOf("named"), "Channel 42", hasShowDetails = false)
        scanner.add(listOf("blank"), "Schedule unavailable", hasShowDetails = false)
        scanner.add(listOf("actual"), "UFC: Main Card", hasShowDetails = true)
        scanner.add(listOf("mixed"), "Programming", hasShowDetails = false)
        scanner.add(listOf("mixed"), "A real program", hasShowDetails = false)
        assertEquals(mapOf(
            "named" to GuideListings.PLACEHOLDER, "blank" to GuideListings.PLACEHOLDER,
            "actual" to GuideListings.AVAILABLE, "mixed" to GuideListings.AVAILABLE
        ), scanner.result())
    }
}
