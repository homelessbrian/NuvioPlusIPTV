package com.nuvio.tv.livetv.sports

import com.nuvio.tv.livetv.model.BackupOrder
import com.nuvio.tv.livetv.model.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The All / IPTV / Add-ons choice above a game's channels. */
class GameSourceFilterTest {
    private val iptv = listOf(match("a", "playlist"), match("b", "other"))
    private val addons = listOf(match("c", SportsAddonSource.SOURCE_ID))
    private val mixed = listOf(iptv[0], addons[0], iptv[1])

    @Test
    fun hasMixedSourcesIsFalseForEmptyOnlyIptvOrOnlyAddons() {
        assertFalse(emptyList<ChannelMatch>().hasMixedSources())
        assertFalse(iptv.hasMixedSources())
        assertFalse(addons.hasMixedSources())
    }

    @Test
    fun hasMixedSourcesIsTrueWhenBothIptvAndAddonsPresent() {
        assertTrue(mixed.hasMixedSources())
    }

    @Test
    fun filterBySourceSplitsIptvAndAddonsUsingBackupOrder() {
        assertEquals(mixed, mixed.filterBySource(GameSourceFilter.ALL))
        assertEquals(iptv, mixed.filterBySource(GameSourceFilter.IPTV))
        assertEquals(addons, mixed.filterBySource(GameSourceFilter.ADDONS))
        assertTrue(mixed.filterBySource(GameSourceFilter.IPTV).none { BackupOrder.isAddon(it.channel) })
        assertTrue(mixed.filterBySource(GameSourceFilter.ADDONS).all { BackupOrder.isAddon(it.channel) })
    }

    @Test
    fun effectiveSourceFilterFallsBackToAllWhenOneSideDisappears() {
        assertEquals(GameSourceFilter.ALL, iptv.effectiveSourceFilter(GameSourceFilter.ADDONS))
        assertEquals(GameSourceFilter.ALL, addons.effectiveSourceFilter(GameSourceFilter.IPTV))
        assertEquals(GameSourceFilter.ADDONS, mixed.effectiveSourceFilter(GameSourceFilter.ADDONS))
        assertEquals(GameSourceFilter.IPTV, mixed.effectiveSourceFilter(GameSourceFilter.IPTV))
    }

    @Test
    fun choiceIsKeptForTheSameGameAndResetByAnother() {
        GameSourceChoice.set("one", GameSourceFilter.ADDONS, profile = 1)
        // Back from full screen: the page is built again for the same game.
        assertEquals(GameSourceFilter.ADDONS, GameSourceChoice.open("one", profile = 1))
        assertEquals(GameSourceFilter.ADDONS, GameSourceChoice.open("one", profile = 1))
        assertEquals(GameSourceFilter.ALL, GameSourceChoice.open("two", profile = 1))
        assertEquals(GameSourceFilter.ALL, GameSourceChoice.open("one", profile = 1))
    }

    @Test
    fun choiceIsNotSharedWithAnotherProfile() {
        GameSourceChoice.set("one", GameSourceFilter.ADDONS, profile = 1)
        assertEquals(GameSourceFilter.ALL, GameSourceChoice.open("one", profile = 2))
    }

    private fun match(key: String, sourceId: String) = ChannelMatch(
        channel = LiveChannel(
            key = key, sourceId = sourceId, sourceName = sourceId, name = key, tvgId = null, tvgName = null,
            logo = null, groupId = "group", group = "Sports", number = 1, url = "https://stream.example/$key",
        ),
        score = 100, how = MatchReason.Legacy(""), program = null, quality = null, catchup = false,
    )
}
