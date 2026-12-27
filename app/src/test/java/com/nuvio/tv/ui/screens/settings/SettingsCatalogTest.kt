package com.nuvio.tv.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {

    @Test
    fun `primary profile in advanced debug build sees every category in group order`() {
        val categories = visibleSettingsCategories(
            isPrimaryProfile = true,
            isEssentialMode = false,
            isDebugBuild = true
        )

        assertEquals(
            listOf(
                SettingsCategory.SEARCH,
                SettingsCategory.ACCOUNT,
                SettingsCategory.SHARING,
                SettingsCategory.PROFILES,
                SettingsCategory.APPEARANCE,
                SettingsCategory.LAYOUT,
                SettingsCategory.SIDE_MENU,
                SettingsCategory.CONTENT_DISCOVERY,
                SettingsCategory.PLAYBACK,
                SettingsCategory.REMOTE_BUTTONS,
                SettingsCategory.EXTRAS,
                SettingsCategory.LIVE_TV,
                SettingsCategory.ON_DEMAND,
                SettingsCategory.DOWNLOADS,
                SettingsCategory.SPORTS,
                SettingsCategory.MUSIC,
                SettingsCategory.NUTUBE,
                SettingsCategory.CALENDAR,
                SettingsCategory.VPN,
                SettingsCategory.INTEGRATION,
                SettingsCategory.TRACKING,
                SettingsCategory.ADVANCED,
                SettingsCategory.ABOUT,
                SettingsCategory.DEBUG
            ),
            categories
        )
    }

    @Test
    fun `secondary profile does not see account or profiles`() {
        val categories = visibleSettingsCategories(
            isPrimaryProfile = false,
            isEssentialMode = false,
            isDebugBuild = false
        )

        assertFalse(SettingsCategory.ACCOUNT in categories)
        assertFalse(SettingsCategory.PROFILES in categories)
        assertEquals(listOf(SettingsCategory.SEARCH, SettingsCategory.SHARING), categories.take(2))
    }

    @Test
    fun `debug is hidden in release builds and in essential mode`() {
        assertFalse(SettingsCategory.DEBUG in visibleSettingsCategories(true, isEssentialMode = false, isDebugBuild = false))
        assertFalse(SettingsCategory.DEBUG in visibleSettingsCategories(true, isEssentialMode = true, isDebugBuild = true))
    }

    @Test
    fun `experience never appears in the rail`() {
        allCombinations().forEach { categories ->
            assertFalse(SettingsCategory.EXPERIENCE in categories)
        }
    }

    @Test
    fun `about is the last regular category`() {
        allCombinations().forEach { categories ->
            val withoutDebug = categories - SettingsCategory.DEBUG
            assertEquals(SettingsCategory.ABOUT, withoutDebug.last())
        }
    }

    @Test
    fun `each group is contiguous in every configuration`() {
        allCombinations().forEach { categories ->
            val groupRuns = categories.map { it.group }.fold(mutableListOf<SettingsRailGroup>()) { runs, group ->
                if (runs.lastOrNull() != group) runs.add(group)
                runs
            }
            assertEquals(groupRuns.distinct(), groupRuns)
        }
    }

    @Test
    fun `dividers are placed only where the group changes`() {
        val categories = visibleSettingsCategories(
            isPrimaryProfile = true,
            isEssentialMode = false,
            isDebugBuild = true
        )
        val dividerBefore = categories.indices.filter { categories.startsNewGroup(it) }.map { categories[it] }

        assertEquals(
            listOf(
                SettingsCategory.APPEARANCE,
                SettingsCategory.CONTENT_DISCOVERY,
                SettingsCategory.EXTRAS,
                SettingsCategory.INTEGRATION,
                SettingsCategory.ADVANCED
            ),
            dividerBefore
        )
        assertFalse(categories.startsNewGroup(0))
    }

    @Test
    fun `secondary profile rail starts without a divider`() {
        val categories = visibleSettingsCategories(
            isPrimaryProfile = false,
            isEssentialMode = true,
            isDebugBuild = false
        )
        assertFalse(categories.startsNewGroup(0))
        assertTrue(categories.startsNewGroup(categories.indexOf(SettingsCategory.CONTENT_DISCOVERY)))
    }

    @Test
    fun `watch party shows for every profile only while available`() {
        listOf(true, false).forEach { primary ->
            val available = visibleSettingsCategories(primary, isEssentialMode = false, isDebugBuild = false, isWatchPartyAvailable = true)
            val unavailable = visibleSettingsCategories(primary, isEssentialMode = false, isDebugBuild = false, isWatchPartyAvailable = false)
            assertTrue(SettingsCategory.WATCH_PARTY in available)
            assertFalse(SettingsCategory.WATCH_PARTY in unavailable)
        }
        assertEquals(
            listOf(SettingsCategory.SEARCH, SettingsCategory.ACCOUNT, SettingsCategory.SHARING, SettingsCategory.PROFILES, SettingsCategory.WATCH_PARTY),
            visibleSettingsCategories(true, isEssentialMode = false, isDebugBuild = false, isWatchPartyAvailable = true).take(5)
        )
    }

    @Test
    fun `everything added is behind one menu entry`() {
        val all = visibleSettingsCategories(true, isEssentialMode = false, isDebugBuild = false)
        val menu = all.filterNot { it in EXTRAS_PAGES }
        assertTrue(SettingsCategory.EXTRAS in menu)
        EXTRAS_PAGES.forEach { assertEquals(SettingsCategory.EXTRAS, it.railCategory) }
        assertEquals(11, extrasGroups(all.toSet()).size)
        // Every added page can be reached from the list.
        val reachable = extrasGroups(all.toSet()).flatMap { it.pages }.map { it.category }.toSet()
        assertEquals(EXTRAS_PAGES.intersect(all.toSet()), reachable)
    }

    private fun allCombinations(): List<List<SettingsCategory>> =
        listOf(true, false).flatMap { primary ->
            listOf(true, false).flatMap { essential ->
                listOf(true, false).flatMap { debug ->
                    listOf(true, false).map { watchParty ->
                        visibleSettingsCategories(primary, essential, debug, watchParty)
                    }
                }
            }
        }

    @Test
    fun `every section of the Live TV and Sports pages sits under one heading`() {
        fun sections(file: String) = Regex("item\\(key = \"([a-z_]+)\"\\)")
            .findAll(java.io.File("src/main/java/com/nuvio/tv/ui/screens/settings/$file").readText())
            .map { it.groupValues[1] }.toSet()
        fun headed(category: SettingsCategory) =
            EXTRAS_GROUPS.flatMap { it.pages }.filter { it.category == category && it.content == null }.flatMap { it.sections.orEmpty() }

        // On Demand is its own page; the others are the lines and shortcuts above the sections.
        val live = sections("LiveTvSettingsContent.kt")
            .filterNot { it.startsWith("page_") || it == "sync_shortcut" || it.startsWith("on_demand") || it == "__all__" }
        assertEquals(live.sorted(), headed(SettingsCategory.LIVE_TV).sorted())
        assertEquals(listOf("on_demand", "on_demand_more"), headed(SettingsCategory.ON_DEMAND).filter { it.startsWith("on_demand") })
        val sports = sections("SportsSettingsContent.kt")
            .intersect(setOf("teams", "watching", "reminders", "channels", "replays", "about"))
        assertEquals(sports.sorted(), headed(SettingsCategory.SPORTS).sorted())
    }

    @Test
    fun `a search result opens the category and heading that holds its row`() {
        val groups = extrasGroups(EXTRAS_PAGES)
        fun heading(category: SettingsCategory, section: String?, lastGroup: Int = 0): Set<String>? {
            val destination = section?.let { SettingsSearchDestination(category, it) }
            val (group, index) = extrasPlace(groups, category, destination, lastGroup)!!
            return group.pages[index].sections
        }
        assertEquals(setOf("parental"), heading(SettingsCategory.LIVE_TV, "parental"))
        assertEquals(setOf("connection", "help"), heading(SettingsCategory.LIVE_TV, "connection"))
        assertEquals(setOf("watching"), heading(SettingsCategory.SPORTS, "watching"))
        // Settings moved out of Nuvio's own screens have headings too.
        assertEquals(setOf("webhooks"), heading(SettingsCategory.LIVE_TV, "webhooks"))
        assertEquals(setOf("seek_thumbnails"), heading(SettingsCategory.ON_DEMAND, "seek_thumbnails"))
        assertEquals(setOf("backups"), heading(SettingsCategory.SHARING, "backups"))
        // With nothing to go by, the category last opened.
        assertEquals(setOf("recordings"), heading(SettingsCategory.LIVE_TV, null, com.nuvio.tv.R.string.extras_recordings))
    }

    @Test
    fun `the short sync list leaves out exactly the settings that have their own button`() {
        val known = com.nuvio.tv.settings.sharing.SharingCatalog.byId.keys
        val literal = Regex("\"([^\"]+)\"")
        val found = mutableSetOf<String>()
        fun arguments(text: String, call: String): List<String> = Regex("$call\\(").findAll(text).map { match ->
            var depth = 1
            var end = match.range.last + 1
            while (depth > 0 && end < text.length) {
                if (text[end] == '(') depth++ else if (text[end] == ')') depth--
                end++
            }
            text.substring(match.range.last + 1, end)
        }.toList()
        listOf("src/main/java", "../optional-videos/kotlin").flatMap { java.io.File(it).walk().toList() }
            .filter { it.extension == "kt" && "settings/sharing" !in it.invariantSeparatorsPath && it.name != "SharingOtherSettings.kt" }
            .forEach { file ->
                val text = file.readText()
                arguments(text, "ChoiceRow").forEach { call -> literal.findAll(call).forEach { found += it.groupValues[1] } }
                arguments(text, "ChoicePageLine").forEach { call ->
                    val keys = literal.findAll(call).map { it.groupValues[1] }.filter { it in known }.toList()
                    if ("label =" in call || keys.size == 1) found += keys
                }
                Regex("R\\.string\\.\\w+ to \"(media:music/\\w+)\"").findAll(text).forEach { found += it.groupValues[1] }
                Regex("choice = \"((?:profile|global|shared):[^\"]+)\"").findAll(text).forEach { found += it.groupValues[1].split(" ") }
                Regex("CardDepthSurface\\.\\w+ to \"(profile:[^\"]+)\"").findAll(text).forEach { found += it.groupValues[1] }
                Regex("choice = \"(\\w+)\"").findAll(text).forEach { found += "media:nutube/" + it.groupValues[1] }
            }
        assertEquals(found.intersect(known).sorted(), SETTINGS_WITH_A_BUTTON.sorted())
    }

    @Test
    fun `the short sync list holds only Nuvio settings that a Nuvio account does not sync`() {
        val listed = com.nuvio.tv.settings.sharing.SharingCategory.entries.flatMap { otherSettings(it) }.map { it.id }.toSet()
        assertEquals(emptyList<String>(), listed.filter { it.startsWith("live") || it.startsWith("media:") })
        // Nuvio's account sync carries these.
        listOf("profile:layout_settings/home_catalog_order_keys", "profile:player_settings/skip_silence").forEach {
            assertEquals(it, false, it in listed)
        }
        // It leaves these out, and no screen has a row for them.
        listOf("profile:player_settings/audio_amplification_db",
            // Shared only if asked.
            "profile:debrid_settings/stream_hdr_filter").forEach {
            assertEquals(it, true, it in listed)
        }
    }

    @Test
    fun `an old choice with no button of its own is listed until it is back to the usual one`() {
        val theme = com.nuvio.tv.settings.sharing.SharingCatalog.byId.getValue("profile:theme_settings/selected_theme")
        assertFalse(theme.id in changedElsewhere(com.nuvio.tv.settings.sharing.SharingRules(), 1))
        val off = com.nuvio.tv.settings.sharing.SharingRules().withSync(theme, 1, false)
        val listed = changedElsewhere(off, 1)
        assertTrue(theme.id in listed)
        assertTrue(theme in otherSettings(theme.category, listed))
        assertFalse(theme.id in changedElsewhere(off.withSync(theme, 1, true), 1))
    }

    /** The guide's Display panel changes the same saved settings, so all of them are in Settings too. */
    @Test
    fun `everything the guide's Display panel changes can be changed in Settings`() {
        fun changed(file: String) = Regex("it\\.copy\\(\\s*(\\w+) =").findAll(java.io.File("src/main/java/com/nuvio/tv/$file").readText())
            .map { it.groupValues[1] }.toSet()
        // Channel filters are for what you're looking at now, not settings.
        val filters = setOf("language", "listings", "includeUnknown")
        val panel = changed("livetv/mui/MuiGuideDisplay.kt") - filters
        assertTrue(panel.size > 20)
        assertEquals(emptySet<String>(), panel - changed("ui/screens/settings/LiveTvSettingsContent.kt"))
    }
}
