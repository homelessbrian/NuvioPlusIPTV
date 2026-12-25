package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningRowsAllowedTest {
    private val row = LiveChannel(
        key = "p|id|News", sourceId = "p", sourceName = "Playlist", name = "News", tvgId = "id", tvgName = null,
        logo = null, groupId = "p:news", group = "News", number = 1, url = "https://example.invalid/1",
    )
    private val hiddenGroup = LiveUserState(favorites = listOf(row.key), hiddenGroups = setOf(row.groupId))

    private fun allowed(group: String, user: LiveUserState, settings: LiveTvSettings = LiveTvSettings()) =
        openingRowsAllowed(group, listOf(row), user, settings)

    @Test fun favoritesKeepChannelsFromHiddenGroups() {
        assertTrue(allowed(ChannelGroup.FAVORITES, hiddenGroup))
        assertFalse(allowed(ChannelGroup.ALL, hiddenGroup))
        assertFalse(allowed(ChannelGroup.FAVORITES, hiddenGroup.copy(favorites = emptyList())))
    }

    @Test fun hiddenChannelsPlaylistsAndPinStillCount() {
        assertFalse(allowed(ChannelGroup.FAVORITES, hiddenGroup.copy(hiddenChannels = setOf(row.key))))
        assertFalse(allowed(ChannelGroup.FAVORITES, hiddenGroup.copy(hiddenPlaylists = setOf(row.sourceId))))
        assertFalse(allowed(ChannelGroup.FAVORITES, hiddenGroup, LiveTvSettings(parentalPin = "1234")))
    }

    @Test fun copiesOutliveAHiddenOriginalOnlyInYourOwnGroups() {
        val group = ChannelGroup.CUSTOM_PREFIX + "mine"
        val spot = ChannelPlacement.keyFor(row.key, group)
        val user = LiveUserState(
            favorites = listOf(spot), hiddenChannels = setOf(row.key),
            customGroups = listOf(CustomGroup(id = group, name = "Mine", channelKeys = listOf(spot))),
        )
        val copy = listOf(row.copy(key = spot))
        assertTrue(openingRowsAllowed(group, copy, user, LiveTvSettings()))
        assertFalse(openingRowsAllowed(ChannelGroup.FAVORITES, copy, user, LiveTvSettings()))
    }
}
