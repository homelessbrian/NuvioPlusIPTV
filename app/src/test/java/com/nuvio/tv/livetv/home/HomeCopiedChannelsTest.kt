package com.nuvio.tv.livetv.home

import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.record.LiveTvRecording
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** A channel copied into one of your own groups is that channel for Home's recording warning. */
class HomeCopiedChannelsTest {
    private fun channel(key: String, source: String = "p") =
        LiveChannel(key, source, "Playlist", key, null, null, null, "g", "Group", 1, "https://example.test/$key")

    private val news = channel("p|news")
    private val films = channel("p|films")
    private val newsCopy = news.copy(key = ChannelPlacement.keyFor(news.key, "custom:mine"))

    private fun recording(channel: LiveChannel) = LiveTvRecording(
        "r", channel.key, channel.name, null, "Show", startedAtMs = 1, stopAtMs = Long.MAX_VALUE, dir = "unused"
    )

    @Test fun `playing a copy of the recorded channel doesn't warn about the connection`() {
        assertNull(recordingElsewhere(listOf(recording(news)), newsCopy, listOf(news, films)))
        assertNull(recordingElsewhere(listOf(recording(newsCopy)), news, listOf(news, films)))
    }

    @Test fun `another channel of the recording's provider still warns`() {
        val running = recording(newsCopy)
        assertSame(running, recordingElsewhere(listOf(running), films, listOf(news, films)))
    }
}
