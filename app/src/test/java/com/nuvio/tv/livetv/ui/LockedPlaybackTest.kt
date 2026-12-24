package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LockedPlaybackTest {
    private val settings = LiveTvSettings(parentalPin = "1234")

    private fun channel(group: String, key: String = "one") = LiveChannel(
        key = key, sourceId = "source", sourceName = "Source", name = "Channel", tvgId = null,
        tvgName = null, logo = null, groupId = group, group = group, number = 1,
        url = "http://example.invalid/one"
    )

    @Test
    fun `locking the playing channel's group stops it`() {
        assertTrue(lockStopsPlaying(channel("locked-playing"), "locked-playing", settings))
    }

    @Test
    fun `locking the group a playing copy sits in stops it`() {
        val copy = channel("elsewhere", key = ChannelPlacement.keyFor("one", "copy-group"))
        assertTrue(lockStopsPlaying(copy, "copy-group", settings))
    }

    @Test
    fun `locking another group leaves it playing`() {
        assertFalse(lockStopsPlaying(channel("open-group"), "other-group", settings))
    }

    @Test
    fun `a group already opened with the PIN keeps playing`() {
        ParentalControls.unlock("opened-group", "1234", settings)
        assertFalse(lockStopsPlaying(channel("opened-group"), "opened-group", settings))
    }

    @Test
    fun `without a PIN nothing stops`() {
        assertFalse(lockStopsPlaying(channel("any-group"), "any-group", LiveTvSettings()))
    }
}
