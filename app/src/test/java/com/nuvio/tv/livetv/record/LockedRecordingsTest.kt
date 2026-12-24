package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
import org.junit.Assert.assertEquals
import org.junit.Test

class LockedRecordingsTest {
    private val settings = LiveTvSettings(parentalPin = "1234")

    private fun channel(key: String, groupId: String, group: String = groupId) = LiveChannel(
        key = key, sourceId = key.substringBefore('|'), sourceName = "", name = key, tvgId = null, tvgName = null,
        logo = null, groupId = groupId, group = group, number = 0, url = ""
    )

    private fun recording(channelKey: String) =
        LiveTvRecording(channelKey, channelKey, channelKey, null, "Show", startedAtMs = 1, stopAtMs = 2, dir = "")

    private fun shown(
        recordings: List<String>,
        channels: List<LiveChannel>,
        locked: Set<String> = emptySet(),
        playlists: Set<String>? = setOf("a", "b"),
        s: LiveTvSettings = settings
    ) = openRecordings(recordings.map(::recording), channels, playlists, s, locked).map { it.channelKey }

    private val channels = listOf(channel("a|news", "g-news"), channel("a|late", "g-late"), channel("a|x", "g-x", "XXX"))

    @Test
    fun `a locked group's recordings wait for the PIN`() {
        assertEquals(listOf("a|news"), shown(listOf("a|news", "a|late"), channels, locked = setOf("g-late")))
        assertEquals(listOf("a|news"), shown(listOf("a|news", "a|x"), channels))
    }

    @Test
    fun `entering the PIN for a group brings its recordings back`() {
        ParentalControls.unlock("g-opened", "1234", settings)
        val opened = listOf(channel("a|opened", "g-opened"))
        assertEquals(listOf("a|opened"), shown(listOf("a|opened"), opened, locked = setOf("g-opened")))
    }

    @Test
    fun `without a PIN every recording is listed`() {
        assertEquals(listOf("a|late"), shown(listOf("a|late"), emptyList(), locked = setOf("g-late"), s = LiveTvSettings()))
    }

    @Test
    fun `a recording waits until its playlist's channels are read`() {
        assertEquals(emptyList<String>(), shown(listOf("a|news"), emptyList()))
        assertEquals(emptyList<String>(), shown(listOf("b|news"), channels))
        assertEquals(emptyList<String>(), shown(listOf("a|news"), emptyList(), playlists = null))
    }

    @Test
    fun `recordings of channels or playlists since removed stay listed`() {
        assertEquals(listOf("a|gone", "old|news"), shown(listOf("a|gone", "old|news"), channels))
    }
}
