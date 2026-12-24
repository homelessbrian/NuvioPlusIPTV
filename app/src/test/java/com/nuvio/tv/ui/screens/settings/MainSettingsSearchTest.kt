package com.nuvio.tv.ui.screens.settings

import com.nuvio.tv.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainSettingsSearchTest {
    @Test
    fun `a title match outranks subtitle and breadcrumb matches`() {
        val actual = SettingsSearchResult(SettingsCategory.LIVE_TV, "Hidden Groups", "Live TV › Setup")
        val related = SettingsSearchResult(SettingsCategory.SPORTS, "Preferred Channels", "Sports", "Filter by hidden groups")
        assertEquals(listOf(actual, related), findSettings(listOf(related, actual), "  Hidden  Groups "))
        assertTrue(findSettings(listOf(related, actual), "  ").isEmpty())
    }

    @Test
    fun `sports, music, side menu and calendar rows use the screens' own translated names`() {
        val categories = listOf(
            SettingsCategory.SPORTS, SettingsCategory.MUSIC, SettingsCategory.SIDE_MENU, SettingsCategory.CALENDAR
        ).associateWith { it.name }
        val rows = settingsSearchCatalogue(categories, false) { id -> "#$id" }.filter { it.destination != null }
        assertEquals(categories.keys, rows.map { it.category }.toSet())
        assertEquals(emptyList<String>(), rows.map { it.title }.filterNot { it.startsWith("#") })
    }

    @Test
    fun `guide clock result retains its live tab and section`() {
        val catalogue = settingsSearchCatalogue(mapOf(SettingsCategory.LIVE_TV to "Live TV"), false) { id ->
            when (id) {
                R.string.iptv_settings_24_hour_clock -> "24-hour clock"
                R.string.iptv_settings_guide -> "Guide"
                else -> "resource $id"
            }
        }
        val result = findSettings(catalogue, "24-hour clock").single()
        assertEquals("Live TV › Guide", result.breadcrumb)
        assertEquals(SettingsSearchDestination(SettingsCategory.LIVE_TV, "layout", LiveTvPage.GUIDE), result.destination)
        assertTrue(catalogue.all { it.category == SettingsCategory.LIVE_TV })
    }
}
