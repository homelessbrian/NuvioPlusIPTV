package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTvLockedGroupTest {
    @Test fun `a locked group stays locked when all its channels are hidden`() {
        val channels = listOf("a", "b").map {
            LiveChannel(it, "p", "Playlist", it, null, null, null, "p/kept", "Kept", 1, "https://example.invalid/$it")
        }
        val user = LiveUserState(lockedGroups = setOf("p/kept"), hiddenChannels = channels.map { it.key }.toSet())
        assertEquals(setOf("p/kept"), liveTvChannelVisibility(channels, user, LiveTvSettings(parentalPin = "0000")).lockedIds)
    }
}
