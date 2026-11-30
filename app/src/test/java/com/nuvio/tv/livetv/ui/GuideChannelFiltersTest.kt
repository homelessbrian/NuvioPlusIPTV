package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.GuideListingCoverage
import com.nuvio.tv.livetv.data.M3uParser
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideChannelLanguages
import com.nuvio.tv.livetv.model.GuideListings
import com.nuvio.tv.livetv.model.LiveChannel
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

    @Test fun `missing coverage is not reported until provider guide has been checked`() {
        assertFalse(GuideFilterCoverage(checking = true).includes("missing", GuideListings.MISSING))
        assertFalse(GuideFilterCoverage().includes("missing", GuideListings.MISSING))
        assertTrue(GuideFilterCoverage().includes("missing", GuideListings.ALL))
        assertTrue(GuideFilterCoverage(emptyMap()).includes("missing", GuideListings.MISSING))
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
