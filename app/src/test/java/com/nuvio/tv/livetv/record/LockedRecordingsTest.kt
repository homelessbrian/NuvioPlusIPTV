package com.nuvio.tv.livetv.record

import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.parental.ParentalControls
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class LockedRecordingsTest {
    private val settings = LiveTvSettings(parentalPin = "1234")

    private fun channel(key: String, groupId: String, group: String = groupId) = LiveChannel(
        key = key, sourceId = key.substringBefore('|'), sourceName = "", name = key, tvgId = null, tvgName = null,
        logo = null, groupId = groupId, group = group, number = 0, url = ""
    )

    private fun recording(channelKey: String, groupId: String? = null) =
        LiveTvRecording(channelKey, channelKey, channelKey, null, "Show", startedAtMs = 1, stopAtMs = 2, dir = "",
            groupId = groupId, group = groupId)

    private fun shown(
        recordings: List<LiveTvRecording>,
        channels: List<LiveChannel> = emptyList(),
        locked: Set<String> = emptySet(),
        s: LiveTvSettings = settings,
        unlocked: Boolean = false
    ) = openRecordings(recordings, channels, s, locked, unlocked).map { it.channelKey }

    private val channels = listOf(channel("a|news", "g-news"), channel("a|late", "g-late"), channel("a|x", "g-x", "XXX"))

    @Test
    fun `a locked group's recordings wait for the PIN`() {
        assertEquals(listOf("a|news"), shown(listOf(recording("a|news"), recording("a|late")), channels, locked = setOf("g-late")))
        assertEquals(listOf("a|news"), shown(listOf(recording("a|news"), recording("a|x")), channels))
    }

    @Test
    fun `entering the PIN for a group brings its recordings back`() {
        ParentalControls.unlock("g-opened", "1234", settings)
        val opened = listOf(channel("a|opened", "g-opened"))
        assertEquals(listOf("a|opened"), shown(listOf(recording("a|opened")), opened, locked = setOf("g-opened")))
    }

    @Test
    fun `without the channel the saved group decides`() {
        val saved = listOf(recording("a|gone", "g-news"), recording("old|gone", "g-late"))
        assertEquals(listOf("a|gone"), shown(saved, channels, locked = setOf("g-late")))
    }

    @Test
    fun `a recording with no known group waits for the PIN`() {
        val unknown = listOf(recording("a|gone"), recording("old|gone"))
        assertEquals(emptyList<String>(), shown(unknown, channels))
        assertEquals(listOf("a|gone", "old|gone"), shown(unknown, channels, unlocked = true))
    }

    @Test
    fun `without a PIN every recording is listed`() {
        assertEquals(listOf("a|late"), shown(listOf(recording("a|late")), locked = setOf("g-late"), s = LiveTvSettings()))
    }

    @Test
    fun `the saved group survives a restart`() {
        val read = LiveTvRecording.fromJson(JSONObject(recording("a|news", "g-news").toJson().toString()), "")
        assertEquals("g-news", read?.groupId)
        assertEquals("g-news", read?.group)
    }
}
