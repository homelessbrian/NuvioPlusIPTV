package com.nuvio.tv.core.streams

import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddedStreamsTest {
    private val trailer = stream(ytId = "abcdefghijk")
    private val video = stream(url = "https://example.com/episode.mp4")
    private val addon = AddonStreams("AddonA", null, listOf(stream(url = "https://example.com/a.mkv")))
    private val emptyAddon = AddonStreams("AddonB", null, emptyList())

    @Test
    fun `a trailer never hides the add-ons and is listed last`() {
        val embedded = embedded(trailer)
        assertEquals(listOf(addon, embedded), EmbeddedStreams.place(listOf(addon), embedded, finished = false))
    }

    @Test
    fun `a trailer waits for other results or the end of the search`() {
        val embedded = embedded(trailer)
        assertEquals(listOf(emptyAddon), EmbeddedStreams.place(listOf(emptyAddon), embedded, finished = false))
        assertEquals(listOf(embedded), EmbeddedStreams.place(emptyList(), embedded, finished = true))
    }

    @Test
    fun `playable links are listed first right away and only once`() {
        val embedded = embedded(trailer, video)
        val sorted = embedded(video, trailer)
        assertEquals(listOf(sorted), EmbeddedStreams.place(emptyList(), embedded, finished = false))
        assertEquals(listOf(sorted, addon), EmbeddedStreams.place(listOf(sorted, addon), embedded, finished = false))
    }

    @Test
    fun `a trailer never plays by itself for a regular show`() {
        val embedded = embedded(trailer, video)
        assertEquals(listOf(video), EmbeddedStreams.autoPlayCandidates(embedded, "tt0773262:1:1"))
        assertEquals(listOf(video), EmbeddedStreams.autoPlayCandidates(embedded, "tmdb:1405:1:1"))
        assertEquals(listOf(trailer, video), EmbeddedStreams.autoPlayCandidates(embedded, "yt_id:channel:video"))
        assertEquals(emptyList<Stream>(), EmbeddedStreams.autoPlayCandidates(null, "tt0773262:1:1"))
    }

    private fun embedded(vararg streams: Stream) = AddonStreams("Embedded Streams", null, streams.toList())

    private fun stream(url: String? = null, ytId: String? = null) = Stream(
        name = null,
        title = null,
        description = null,
        url = url,
        ytId = ytId,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = null,
        addonName = "Embedded Streams",
        addonLogo = null
    )
}
