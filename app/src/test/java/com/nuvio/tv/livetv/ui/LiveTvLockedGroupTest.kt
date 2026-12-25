package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.CustomGroup
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvLockedGroupTest {
    @Test fun `a locked group stays locked when all its channels are hidden`() {
        val channels = listOf("a", "b").map {
            LiveChannel(it, "p", "Playlist", it, null, null, null, "p/kept", "Kept", 1, "https://example.invalid/$it")
        }
        val user = LiveUserState(lockedGroups = setOf("p/kept"), hiddenChannels = channels.map { it.key }.toSet())
        assertEquals(setOf("p/kept"), liveTvChannelVisibility(channels, user, LiveTvSettings(parentalPin = "0000")).lockedIds)
    }

    @Test fun `a group of your own locked for its name keeps a lock when renamed`() {
        val pin = LiveTvSettings(parentalPin = "0000", lockAdultContent = true)
        val user = LiveUserState(customGroups = listOf(CustomGroup("custom:a", "Adults", emptyList()), CustomGroup("custom:b", "News", emptyList())))
        assertTrue(renameNeedsOwnLock("custom:a", "Late Night", pin, user))
        // Still locked for its name, locked by hand already, or never locked.
        assertFalse(renameNeedsOwnLock("custom:a", "Adults 2", pin, user))
        assertFalse(renameNeedsOwnLock("custom:a", "Late Night", pin, user.copy(lockedGroups = setOf("custom:a"))))
        assertFalse(renameNeedsOwnLock("custom:b", "Late Night", pin, user))
        assertFalse(renameNeedsOwnLock("custom:a", "Late Night", pin.copy(lockAdultContent = false), user))
        assertFalse(renameNeedsOwnLock("custom:a", " ", pin, user))
        assertFalse(renameNeedsOwnLock("one::Adults", "Late Night", pin, user))
    }
}
